"""Mezcla al ritmo: la siguiente canción entra a tempo, compás sobre compás, como lo haría un DJ.

Minuto y medio antes del final, un proceso hijo decodifica el final de esta canción y el principio de la
siguiente, busca sus pulsos (`rhythm.py`) y deja hecha la transición: las dos se estiran sin cambiar de
tono para que sus pulsos coincidan, el tempo pasa poco a poco de una a otra y el bajo se cambia de golpe en
un compás. Si los tempos no se parecen o no hay ritmo claro, hace un fundido corto que empieza a compás.
El hilo de audio (`AudioEngine.mix`) suena ese trozo en lugar de las canciones.
En Android no hay proceso hijo: decodifica Java y la mezcla se calcula en un hilo (ver `decoding`).
"""
import functools
import multiprocessing
from dataclasses import dataclass

import numpy as np
from PySide6.QtCore import QObject, QRunnable, QThreadPool, QTimer, QUrl, Signal

import decoding
import rhythm
from audio_engine import CHANNELS, AudioEngine, _float_format
from navidrome import source

LEAD_MS = 90_000        # cuánto antes del final se prepara
MIN_DURATION_MS = 60_000
TAIL_S, HEAD_S = 75, 60  # lo que se analiza de cada canción
MAX_STRETCH = 1.2       # diferencia de tempo que se iguala estirando
SEAM_S = 0.03           # empalme entre el audio en vivo y el preparado
_BAR = 4
_BASS_HZ = 180
_DEBOUNCE_MS = 800      # al arrastrar la barra de posición no se lanza un proceso por cada salto
_BODY_DB = 6            # cuánto por debajo de su volumen habitual empieza el final tranquilo de una canción
_BODY_SMOOTH = 20       # medido en tramos de 2 s (las sílabas y los golpes no cuentan)


# --------------------------------------------------------------------- plan
@dataclass
class Plan:
    """Segundos de cada canción; `out[k]` es cuándo suena el pulso `k` en la mezcla."""
    a: np.ndarray      # pulso k de la que sale (desde el principio de su trozo)
    b: np.ndarray      # pulso k de la que entra
    out: np.ndarray
    matched: bool


def _every_two(grid: rhythm.Grid) -> rhythm.Grid:
    """La misma rejilla contando de dos en dos pulsos (74 y 148 BPM llevan el mismo ritmo)."""
    return rhythm.Grid(grid.time(grid.downbeat), grid.period * 2, 0, grid.error)


def _music_end(level: np.ndarray) -> float:
    """Dónde acaba de verdad la música: sin el silencio ni el fundido finales, pero sin comerse un final tranquilo."""
    ref = np.percentile(level, 75)
    loud = np.flatnonzero(level > ref - 18)
    audible = np.flatnonzero(level > ref - 45)
    return max(loud[-1] + 1, audible[-1] + 1 - 150) / 10


def _body_end(level: np.ndarray, end: float) -> float:
    """Hasta dónde suena con el volumen de la canción: después vienen el fundido o el final tranquilo.

    Mezclar ahí no tiene sentido (la que entra lo haría sobre casi nada y sin pulsos que seguir)."""
    music = 10 ** (level[:max(1, int(end * 10))] / 10)  # se promedia la energía: en dB mandarían los huecos entre golpes
    smooth = np.convolve(np.pad(music, _BODY_SMOOTH, "edge"), np.ones(_BODY_SMOOTH) / _BODY_SMOOTH,
                         "same")[_BODY_SMOOTH:-_BODY_SMOOTH]
    smooth = 10 * np.log10(smooth + 1e-10)
    body = len(smooth)
    for _ in range(2):  # la segunda vez, el volumen de referencia ya no cuenta el final tranquilo
        loud = np.flatnonzero(smooth >= np.percentile(smooth[:body], 75) - _BODY_DB)
        body = loud[-1] + 1
    return min(end, body / 10)


def _music_start(level: np.ndarray) -> float:
    ref = np.percentile(level, 75)
    loud = np.flatnonzero(level > ref - 24)
    audible = np.flatnonzero(level > ref - 45)
    return min(loud[0], audible[0] + 60) / 10


def plan(tail: np.ndarray, head: np.ndarray, rate: int) -> Plan | None:
    """Cómo mezclar el final `tail` con el principio `head` (mono). None si no hay con qué."""
    level_a, level_b = rhythm.loudness(tail, rate), rhythm.loudness(head, rate)
    if len(level_a) < 200 or len(level_b) < 200 or level_a.max() < -60 or level_b.max() < -60:
        return None
    end, start = _music_end(level_a), _music_start(level_b)
    # La mezcla cae donde la que sale aún suena entera: a lo sumo su segunda mitad pisa el final tranquilo
    body = _body_end(level_a, end)
    a = rhythm.find_grid(tail, rate, (body - 14, body + 4))
    b = rhythm.find_grid(head, rate, (start, start + 15))
    if a is None:  # sin pulso claro: fundido simple, recortando los silencios
        seconds = min(5.0, end / 3)
        stop = min(end, body + seconds / 2)
        begin = b.time(_next_bar(b, start)) if b else start
        return Plan(stop - seconds + np.array([0, seconds]), begin + np.array([0, seconds]),
                    np.array([0, seconds]), False)

    matched = False
    if b is not None:
        octave = round(np.log2(a.period / b.period))
        if octave == 1:
            b2, a2 = _every_two(b), a
        elif octave == -1:
            b2, a2 = b, _every_two(a)
        else:
            b2, a2 = b, a
        matched = bool(abs(np.log2(a2.period / b2.period)) <= np.log2(MAX_STRETCH))
        if matched:
            a, b = a2, b2
    if matched:
        # Más larga si las dos se prestan: final y principio tranquilos
        calm = (np.median(level_a[max(0, int(end * 10) - 120):int(end * 10)]) < np.percentile(level_a, 75) - 5
                and np.median(level_b[int(start * 10):int(start * 10) + 120]) < np.percentile(level_b, 75) - 5)
        far = max(a.period / b.period, b.period / a.period) > 1.08  # cuanto más cambia el tempo, más despacio
        target = 14.0 if calm else 11.0 if far else 8.0
        n = min((8, 16, 32), key=lambda n: abs(n * (a.period + b.period) / 2 - target))
    else:
        n = min((4, 8), key=lambda n: abs(n * a.period - 4.5))

    last = int(np.floor(a.beat(min(end, body + n * a.period / 2) + 0.1)))
    last -= (last - a.downbeat) % _BAR
    k = np.arange(n + 1)
    beats_a = a.time(last - n + k)
    s = (k[:-1] + 0.5) / n
    if matched:
        beats_b = b.time(_next_bar(b, start) + k)
        s = s * s * (3 - 2 * s)  # el tempo va de una a otra sin tirones
        out = np.concatenate([[0.0], np.cumsum((1 - s) * a.period + s * b.period)])
    else:
        out = k * a.period
        beats_b = (b.time(_next_bar(b, start)) if b else start) + out
    if beats_a[0] < 1 or beats_b[-1] > len(head) / rate - 1:
        return None
    return Plan(beats_a, beats_b, out, matched)


def _next_bar(grid: rhythm.Grid, seconds: float) -> int:
    beat = int(np.ceil(grid.beat(seconds - 0.1)))
    beat += (grid.downbeat - beat) % _BAR
    while grid.time(beat) < 0:
        beat += _BAR
    return beat


# -------------------------------------------------------------------- audio
def stretch(x: np.ndarray, rate: int, out: np.ndarray, src: np.ndarray) -> np.ndarray:
    """WSOLA: el instante `src[k]` de `x` pasa a sonar en `out[k]`, sin cambiar el tono.

    Devuelve además `SEAM_S` de audio sin estirar por detrás, para el empalme."""
    out, src = np.append(out, out[-1] + 1), np.append(src, src[-1] + 1)
    hop, tol = int(rate * 0.025), int(rate * 0.008)
    size = 2 * hop
    length = round((out[-2] + SEAM_S) * rate)
    count = length // hop + 2
    pad = size + tol
    x = np.pad(x, ((pad, pad + rate), (0, 0)))
    mono = x.mean(1)
    energy = np.concatenate([[0.0], np.cumsum(mono.astype(np.float64) ** 2)])
    window = np.hanning(size + 1)[:-1, None].astype(np.float32)
    y = np.zeros((count * hop + size, CHANNELS), np.float32)
    centers = np.round(np.interp(np.arange(count) * hop / rate, out, src) * rate).astype(int) + pad
    drift = 0.3 * (np.arange(-tol, tol + 1) / tol) ** 2
    previous = None
    for i, center in enumerate(centers):
        at = int(center) - hop
        if previous is not None and i * hop < (out[-2] - 0.05) * rate:  # el final cae en su muestra exacta
            # De los trozos cercanos, el que mejor continúa lo que ya sonó (a igualdad, el que menos se mueve)
            target = mono[previous + hop:previous + hop + size]
            match = np.correlate(mono[at - tol:at + tol + size], target, "valid")
            starts = np.arange(at - tol, at + tol + 1)
            norm = np.sqrt(np.maximum(energy[starts + size] - energy[starts], 1e-6)
                           * max(energy[previous + hop + size] - energy[previous + hop], 1e-6))
            at += int(np.argmax(match / norm - drift)) - tol
        y[i * hop:i * hop + size] += x[at:at + size] * window
        previous = at
    return y[hop:hop + length]


def _split(x: np.ndarray, rate: int) -> tuple[np.ndarray, np.ndarray]:
    """(graves, resto), sin desfase entre los dos."""
    n = len(x) + rate
    f = np.fft.rfftfreq(n, 1 / rate)
    low = np.fft.irfft(np.fft.rfft(x, n, axis=0) / (1 + (f / _BASS_HZ) ** 4)[:, None], n, axis=0)[:len(x)]
    low = low.astype(np.float32)
    return low, x - low


def _limit(y: np.ndarray, rate: int) -> np.ndarray:
    """Baja con suavidad donde la suma de las dos canciones saturaría."""
    block = rate // 100
    n = -(-len(y) // block)
    peaks = np.abs(np.pad(y, ((0, n * block - len(y)), (0, 0)))).reshape(n, -1).max(1)
    if peaks.max() <= 1.0:
        return y
    gain = np.pad(np.minimum(1.0, 1.0 / np.maximum(peaks, 1e-9)), 10, constant_values=1.0)
    gain = np.lib.stride_tricks.sliding_window_view(gain, 11).min(1)      # con 50 ms de margen a cada lado...
    gain = np.convolve(gain, np.hanning(9)[1:-1] / np.hanning(9)[1:-1].sum(), "same")[5:5 + n]  # ...y sin escalones
    centers = (np.arange(n) + 0.5) * block
    return y * np.interp(np.arange(len(y)), centers, gain)[:, None].astype(np.float32)


def render(p: Plan, tail: np.ndarray, head: np.ndarray, rate: int) -> np.ndarray:
    """La transición completa, más `SEAM_S` de la canción que entra."""
    first = max(0, int((p.a[0] - 1) * rate))
    a = stretch(tail[first:], rate, p.out, p.a - first / rate)
    b = stretch(head[:int((p.b[-1] + 2) * rate)], rate, p.out, p.b)
    total, n = p.out[-1], len(p.out) - 1
    t = np.arange(len(a), dtype=np.float64) / rate
    u = t / total

    def ramp(x):
        x = np.clip(x, 0, 1)[:, None] * (np.pi / 2)
        return np.cos(x).astype(np.float32), np.sin(x).astype(np.float32)

    # Sin tempo común, la que sale se retira antes para que no choquen los dos ritmos
    out_high, _ = ramp((u - 0.15) / 0.85 if p.matched else u / 0.8)
    _, in_high = ramp(u / 0.85)
    beat = total / n if n > 1 else 0.5
    # Dos bajos a la vez emborronan: se cambian en un pulso, sobre el compás central
    out_low, in_low = ramp((t - p.out[n // 2] + beat / 2) / beat if n > 1 else u)
    low_a, high_a = _split(a, rate)
    low_b, high_b = _split(b, rate)
    body = low_a * out_low + high_a * out_high + low_b * in_low + high_b * in_high
    # El limitador no toca el empalme: ahí tiene que sonar igual que el audio en vivo
    return _limit(body, rate)


# ------------------------------------------------------------- proceso hijo
def _decode(path: str, rate: int, head_s: float = 0, tail_s: float = 0):
    """(audio del principio o del final, segundos totales decodificados)."""
    from PySide6.QtCore import QEventLoop
    from PySide6.QtMultimedia import QAudioDecoder
    decoder = QAudioDecoder()
    decoder.setAudioFormat(_float_format(rate))
    # `path` puede ser la URL del stream (canciones de Navidrome): el proceso hijo no conoce el servidor
    decoder.setSource(QUrl(path) if "://" in path else QUrl.fromLocalFile(path))
    chunks, state = [], {"frames": 0, "kept": 0, "done": False, "ok": True}
    loop = QEventLoop()

    def finish(ok=True):
        state["done"], state["ok"] = True, state["ok"] and ok
        loop.quit()

    def on_buffer():
        while decoder.bufferAvailable():
            buffer = decoder.read()
            if not buffer.isValid() or state["done"]:
                continue
            chunk = np.frombuffer(buffer.constData(), np.float32).reshape(-1, CHANNELS).copy()
            chunks.append(chunk)
            state["frames"] += len(chunk)
            state["kept"] += len(chunk)
            while tail_s and state["kept"] - len(chunks[0]) >= tail_s * rate:
                state["kept"] -= len(chunks.pop(0))
            if head_s and state["frames"] >= head_s * rate:
                finish()

    decoder.bufferReady.connect(on_buffer)
    decoder.finished.connect(finish)
    decoder.error.connect(lambda *_: finish(False))
    decoder.start()
    if not state["done"]:
        loop.exec()
    decoder.stop()
    if not state["ok"] or not chunks:
        return None, 0.0
    return np.concatenate(chunks), state["frames"] / rate


def _decode_stream(path: str, rate: int, head_s: float = 0, tail_s: float = 0, cancelled=lambda: False):
    """Como `_decode`, con el audio que decodifica la plataforma (Android), llevado a `rate`."""
    try:
        stream = decoding.open_stream(path)
    except (decoding.DecodeError, OSError):
        return None, 0.0
    chunks, frames, kept = [], 0, 0
    try:
        for block in stream:
            if cancelled():
                return None, 0.0
            chunks.append(block)
            frames += len(block)
            kept += len(block)
            while tail_s and kept - len(chunks[0]) >= tail_s * stream.rate:
                kept -= len(chunks.pop(0))
            if head_s and frames >= head_s * stream.rate:
                break
    except decoding.DecodeError:
        return None, 0.0
    finally:
        stream.close()
    if not chunks:
        return None, 0.0
    return decoding.resample(np.concatenate(chunks), stream.rate, rate), frames / stream.rate


def build(path_a: str, path_b: str, rate: int, gains_a, gains_b, decode=_decode):
    """(segundo de A donde empieza, segundo de B donde acaba, ¿a tempo?, mezcla) o None.
    Bloquea: va en el proceso hijo (o, con `decode=_decode_stream`, en un hilo)."""
    tail, duration = decode(path_a, rate, tail_s=TAIL_S)
    head, _ = decode(path_b, rate, head_s=HEAD_S)
    if tail is None or head is None:
        return None
    p = plan(tail.mean(1), head.mean(1), rate)
    if p is None:
        return None
    offset = duration - len(tail) / rate
    start = offset + p.a[0]
    # El hilo de audio distingue las dos canciones por su posición: no pueden estar cerca
    if start < 3 * p.out[-1] or start < p.b[-1] + 10:
        return None
    mix = render(p, tail * np.array(gains_a, np.float32), head * np.array(gains_b, np.float32), rate)
    return float(start), float(p.b[-1]), p.matched, mix.astype(np.float32)


def _child(conn, *args):
    from PySide6.QtCore import QCoreApplication
    app = QCoreApplication([])  # noqa: F841 (el decodificador necesita una aplicación Qt)
    try:
        result = build(*args)
    except Exception as e:
        print(f"[mezcla] {e!r}")
        result = None
    if result is None:
        conn.send(None)
    else:
        conn.send(result[:3])
        conn.send_bytes(result[3].tobytes())
    conn.poll(30)  # el padre cierra cuando ya lo leyó todo


class _Job(QRunnable):
    """Hilo que lanza el proceso hijo y espera la mezcla (10 MB: tampoco se leen en la interfaz).
    En Android la calcula él mismo, con el audio que decodifica Java."""

    def __init__(self, token: int, args: tuple, done):
        super().__init__()
        self._token, self._args, self._done = token, args, done
        self._proc = None
        self._cancelled = False

    def cancel(self):
        self._cancelled = True
        if self._proc is not None:
            self._proc.terminate()

    def run(self):
        if decoding.available():
            self._run_here()
            return
        ctx = multiprocessing.get_context("spawn")
        conn, theirs = ctx.Pipe()
        proc = ctx.Process(target=_child, args=(theirs, *self._args), daemon=True)
        result = None
        try:
            proc.start()
            theirs.close()  # si el hijo muere, recv() lanza EOFError en vez de esperar siempre
            self._proc = proc
            if self._cancelled:
                return
            header = conn.recv()
            if header is not None:
                mix = np.frombuffer(conn.recv_bytes(), np.float32).reshape(-1, CHANNELS)
                result = (*header, mix)
        except (EOFError, OSError):
            pass
        finally:
            conn.close()
            if proc.pid is not None:
                proc.terminate()
                proc.join(2)
            if not self._cancelled:
                self._done.emit(self._token, result)

    def _run_here(self):
        result = None
        try:
            decode = functools.partial(_decode_stream, cancelled=lambda: self._cancelled)
            result = build(*self._args, decode=decode)
        except Exception as e:
            print(f"[mezcla] {e!r}")
        if not self._cancelled:
            self._done.emit(self._token, result)


class AutoMix(QObject):
    """Prepara la mezcla con la siguiente canción y avisa cuando toca pasar a ella."""
    switched = Signal()
    _done = Signal(int, object)

    def __init__(self, engine: AudioEngine, position, parent=None):
        super().__init__(parent)
        self._engine, self._position = engine, position
        self._pool = QThreadPool(self)
        self._job = None
        self._args = None
        self._token = 0
        self.index = -1    # canción preparada como siguiente (-1 = ninguna)
        self.path = ""
        self.start_ms = 0  # desde dónde seguirá la siguiente (0 = no hay mezcla: paso normal)
        self._delay = QTimer(self, singleShot=True, interval=_DEBOUNCE_MS)
        self._delay.timeout.connect(self._launch)
        self._done.connect(self._on_done)
        engine.mixSwitched.connect(self._on_switched)

    def prepare(self, index: int, path_a: str, path_b: str, gains_a, gains_b):
        self.cancel()
        self.index, self.path = index, path_b
        self._args = (source(path_a), source(path_b), self._engine.rate(), gains_a, gains_b)
        self._delay.start()

    def _launch(self):
        self._job = _Job(self._token, self._args, self._done)
        self._pool.start(self._job)

    def cancel(self):
        self._token += 1
        self._delay.stop()
        if self._job is not None:
            self._job.cancel()
            self._job = None
        if self.index >= 0:
            self._engine.cancel_mix()
        self.index, self.path, self.start_ms = -1, "", 0

    def started(self) -> bool:
        """¿Ya se oye la siguiente?"""
        return self.index >= 0 and self._engine.mix_started()

    def shutdown(self):
        self.cancel()
        self._pool.waitForDone(3000)

    def _on_done(self, token: int, result):
        if token != self._token or self.index < 0:
            return
        self._job = None
        if result is None or self._args[2] != self._engine.rate():
            return
        start, join, _, mix = result
        if self._position() < start * 1000 - 300:  # si llega tarde, la canción termina sin mezcla
            self._engine.mix(mix, start, join, SEAM_S)

    def _on_switched(self, start_ms: int):
        if self.index >= 0:
            self.start_ms = start_ms
            self.switched.emit()
