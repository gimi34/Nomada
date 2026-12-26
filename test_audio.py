"""Autoprueba de ReplayGain, del crossfade, de la mezcla al ritmo y del cambio de velocidad. Uso: .venv/Scripts/python.exe test_audio.py"""
from types import SimpleNamespace

import numpy as np

from audio_engine import _AudioWorker
from equalizer import EqualizerFilter
from levels import LevelMeter
from metadata import replaygain
from tempo import Tempo

# ---------------------------------------------------------------- ReplayGain
vorbis = SimpleNamespace(tags={"REPLAYGAIN_TRACK_GAIN": ["-7.50 dB"], "replaygain_track_peak": ["0.5"]})
assert replaygain(vorbis) == -7.5
loud_peak = SimpleNamespace(tags={"replaygain_track_gain": ["+9 dB"], "replaygain_track_peak": ["0.5"]})
assert abs(replaygain(loud_peak) - 6.0206) < 1e-3  # el pico la limita para no saturar
mp4 = SimpleNamespace(tags={"----:com.apple.iTunes:replaygain_track_gain": [b"-3.2 dB"]})
assert replaygain(mp4) == -3.2
opus = SimpleNamespace(tags={"R128_TRACK_GAIN": ["-1280"]})  # -5 dB respecto a -23 LUFS
assert replaygain(opus) == 0.0
assert replaygain(SimpleNamespace(tags={"title": ["x"]})) is None
assert replaygain(SimpleNamespace(tags=None)) is None

# Ventana «Información»: sonoridad y pico salen de las etiquetas; la ganancia aplicada, limitada por el pico
from metadata import Track, audio_info_dict  # noqa: E402

_song = Track("x.flac", "T", "A", "Al", "", "", 0, 0, 180000, False)
_info = audio_info_dict(_song, "FLAC", "", 44100, 16, 2, 900000, "", 0, 9.0, "x.flac", "", 0.5)
_rows = {r["label"]: r["value"] for r in _info["rows"]}
assert abs(_info["gain"] - 6.0206) < 1e-3
assert _rows["Sonoridad"] == "-27,0 LUFS", _rows
assert _rows["Pico"] == "-6,0 dBFS", _rows
assert _info["sampleRate"] == 44100 and _info["bits"] == 16
_rows = {r["label"] for r in audio_info_dict(_song, "MP3", "", 44100, 0, 2, 320000, "", 0, None, "x", "")["rows"]}
assert not _rows & {"Sonoridad", "Pico", "ReplayGain"}

# ------------------------------------------------------------------ crossfade
RATE, BLOCK = 1000, 100  # 1 frame = 1 ms para que las cuentas sean fáciles
w = _AudioWorker(EqualizerFilter(), LevelMeter())
w._rate, w._sink = RATE, True
out = []
w._write = lambda s: out.append(np.array(s))
w._drain = lambda: None

a = np.ones((BLOCK, 2), np.float32)  # canción actual: 1 s de unos
intro = np.full((300, 2), 2.0, np.float32)  # intro de la siguiente: 0,3 s de doses
w.arm(intro, 700_000, 1_000_000)
for k in range(10):
    w.push(a, k * BLOCK * 1000)
w.push(None, 0)
# la siguiente llega desde 0 (antes de buscar) y luego desde 0,3 s: lo anterior a 0,3 s se descarta
for start_ms in (0, 100, 200, 300, 400):
    w.push(np.full((BLOCK, 2), 3.0, np.float32), start_ms * 1000)

y = np.concatenate(out)[:, 0]
assert len(y) == 1000 + 200, len(y)          # A entera + B desde 0,3 s (sin repetir la intro)
assert np.allclose(y[:700], 1)                # antes del fundido, solo A
r = np.arange(300) / 300 * np.pi / 2
assert np.allclose(y[700:1000], np.cos(r) + 2 * np.sin(r), atol=1e-5)  # potencia constante
assert np.allclose(y[1000:], 3)               # luego B sigue sin hueco

# ------------------------------------------------- mezcla al ritmo: empalmes
# Señales continuas (rampas): cualquier frame perdido o repetido se nota. B sigue en el valor 10 000.
MIX, SEAM = 4000, 20
two = lambda x: np.repeat(np.asarray(x, np.float32)[:, None], 2, 1)
mix = two(np.arange(MIX + SEAM))                   # vale su propio índice
for late in (-100, 0, 250):                        # la que entra empieza antes, justo o después de lo pedido
    w = _AudioWorker(EqualizerFilter(), LevelMeter())
    w._rate, w._sink = RATE, True
    out, asked = [], []
    w._write = lambda s: out.append(np.array(s))
    w._drain = lambda: None
    w._buffered_s = lambda: 0.0
    w.mixSwitched.connect(asked.append)
    assert not w.mix_started()
    w.arm_mix(mix, 50_050_000, 12_000_000, SEAM)   # de 50,05 s de A a 12 s de B
    t = 49_900
    while not asked:                               # A vale lo que valdría el índice: el empalme no se nota
        w.push(two(np.arange(t, t + BLOCK) - 50_050.0), t * 1000)
        t += BLOCK
    assert w.mix_started() and abs(asked[0] - (12_000 - MIX // 2 + 400)) <= BLOCK, asked
    w.push(two(np.full(BLOCK, -1.0)), t * 1000)    # bloque rezagado de A: no suena
    w.push(None, 0)                                # y su fin tampoco corta la mezcla
    w.cancel_mix()                                 # ya sonando: no se puede quitar
    t = asked[0] + late
    while t < 13_000:
        w.push(two(np.arange(t, t + BLOCK) - 12_000.0 + MIX), t * 1000)
        t += BLOCK
    y = np.concatenate(out)[:, 0]
    assert np.allclose(np.diff(y), 1, atol=0.01) and y[0] == -150, late
    assert w._mix is None
w.arm_mix(mix, 50_050_000, 12_000_000, SEAM)
w.cancel_mix()
assert w._mix is None

# ------------------------------------------------- mezcla al ritmo: a tempo
import automix  # noqa: E402
import rhythm  # noqa: E402


def drums(bpm, seconds, offset, rate=48000):
    """Bombo en el primer tiempo del compás y golpe agudo en los demás."""
    y = np.random.default_rng(0).normal(0, 0.002, seconds * rate).astype(np.float32)
    n, k = 6000, 0
    tt = np.arange(n) / rate
    while (i := round((offset + k * 60 / bpm) * rate)) + n < len(y):
        y[i:i + n] += 0.6 * np.exp(-tt * 40) * np.sin(2 * np.pi * (60 if k % 4 == 0 else 900) * tt)
        k += 1
    return y


tail, head = drums(120, 75, 0.2), drums(132, 60, 0.7)
grid = rhythm.find_grid(tail, 48000, (57, 75))
assert abs(60 / grid.period - 120) < 0.05
assert abs((grid.time(grid.downbeat) - 0.2 + 1) % 2 - 1) < 0.01  # fase y primer tiempo del compás
p = automix.plan(tail, head, 48000)
assert p.matched and abs(p.b[0] - 0.7) < 0.01, p                # entra por su primer compás
a, b = (automix.stretch(two(x), 48000, p.out, at)[:, 0] for x, at in ((tail, p.a), (head, p.b)))
for k in range(1, len(p.out) - 1):  # cada pulso de las dos cae en su sitio (y por tanto, juntos)
    i = round((p.out[k] - 0.1) * 48000)
    hits = [np.argmax(np.abs(x[i:i + 9600]) > 0.1) / 48 - 100 for x in (a, b)]
    assert max(map(abs, hits)) < 15 and abs(hits[0] - hits[1]) < 15, (k, hits)
y = automix.render(p, two(tail), two(head), 48000)
assert np.abs(y).max() <= 1 and len(y) == len(a)
i, n = round(p.a[0] * 48000), 480
assert np.allclose(y[:n, 0], tail[i:i + n], atol=0.02)           # empieza igual que la que sale
i, n = round(p.b[-1] * 48000), int(automix.SEAM_S * 48000)
assert np.allclose(y[-n:, 0], head[i:i + n], atol=0.02)          # y acaba igual que la que entra
assert automix.plan(tail, drums(160, 60, 0.7), 48000).matched is False  # tempos lejanos: fundido corto
half = automix.plan(drums(75, 75, 0.2), drums(148, 60, 0.7), 48000)     # 75 y 148 BPM llevan el mismo ritmo
assert half.matched
noise = np.random.default_rng(1).normal(0, 0.1, 75 * 48000).astype(np.float32)
assert rhythm.find_grid(noise, 48000, (57, 75)) is None
assert automix.plan(np.zeros(75 * 48000, np.float32), head, 48000) is None
# Final tranquilo (20 s a -12 dB) y silencio: la mezcla va antes, donde aún suena entera, y no sobre el final
t = np.arange(len(tail)) / 48000
quiet = tail * np.select([t < 50, t < 70], [1.0, 10 ** (-12 / 20)], 0.0).astype(np.float32)
p = automix.plan(quiet, head, 48000)
assert p.matched and p.a[0] < 50 and p.a[-1] < 55, p  # sin el ancla al cuerpo iba de 62 a 70 s

# ------------------------------------------------- volumen analizado (BS.1770)
import decoding  # noqa: E402
from loudness import RATE, LoudnessMeter, k_filter, track_gain  # noqa: E402

# Coeficientes publicados en BS.1770 para 48 kHz
shelf, highpass = k_filter(48000)
assert np.allclose(shelf, (1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585))
assert np.allclose(highpass, (1, -2, 1, -1.99004745483398, 0.99007225036621))


def measure(left, right=None, step=4096):
    m = LoudnessMeter()
    right = left if right is None else right
    for i in range(0, len(left), step):  # en trozos, como llega del decodificador
        m.feed(np.stack([left[i:i + step], right[i:i + step]], 1).astype(np.float32))
    return m


t = np.arange(20 * RATE) / RATE
sine = 10 ** (-23 / 20) * np.sin(2 * np.pi * 997 * t)
assert abs(measure(sine).loudness() + 23) < 0.05  # EBU Tech 3341: 1 kHz a -23 dBFS en estéreo = -23 LUFS
assert abs(measure(sine, step=777).loudness() + 23) < 0.05  # no depende del tamaño de los trozos
assert abs(measure(sine, np.zeros_like(sine)).loudness() + 26.01) < 0.05  # un solo canal: 3 dB menos
assert abs(measure(sine).loudness(mono=True) + 26.01) < 0.05  # mono duplicado al decodificar
quiet = np.concatenate([sine[:10 * RATE], sine[:10 * RATE] * 10 ** (-40 / 20)])  # la parte casi muda no cuenta
assert abs(measure(quiet).loudness() + 23) < 0.1
assert measure(np.zeros(RATE * 5)).loudness() is None   # silencio
assert measure(sine[:RATE // 5]).loudness() is None     # menos de 400 ms
assert track_gain(-23.0, 0.1) == 5.0                    # a -18 LUFS
assert track_gain(-30.0, 0.5) == 6.02                   # el pico la limita para no saturar

# True Peak (BS.1770-4): el pico entre muestras. Un tono a fs/4 desfasado 45° tiene las muestras a 0,707
# y el pico real a 1,0: el pico de muestra lee 3 dB de menos
n2 = np.arange(2 * RATE)
quarter = np.sin(2 * np.pi * (RATE / 4) * t[:2 * RATE] + np.pi / 4)
quarter *= np.sin(np.pi / 2 * np.minimum(1, np.minimum(n2, n2[::-1]) / (RATE / 20))) ** 2  # sin cortes bruscos
m = measure(quarter * 0.5)
assert abs(20 * np.log10(m.peak) - 20 * np.log10(0.5 * 0.7071)) < 0.01
assert abs(20 * np.log10(m.true_peak()) - 20 * np.log10(0.5)) < 0.05, 20 * np.log10(m.true_peak())
assert m.true_peak() == m.true_peak()  # se puede pedir otra vez sin cambiar
# Nunca lee de más, y de menos como mucho ~0,3 dB (lo propio de ×4: a 16 kHz hay 12 puntos por ciclo). Con entrada y salida suaves: un tono que empieza de
# golpe sí sobrepasa entre muestras (Gibbs), y eso también es True Peak
fade = np.minimum(1, np.minimum(np.arange(RATE), np.arange(RATE)[::-1]) / (RATE / 20))
for f in (997, 5000, 16000, 19000):
    for step in (4096, 777):
        tone = np.sin(2 * np.pi * f * t[:RATE] + 0.3) * np.sin(np.pi / 2 * fade) ** 2
        db = 20 * np.log10(measure(tone, step=step).true_peak())
        assert -0.31 < db < 0.02, (f, step, db)
# Por trozos da lo mismo que calcular todas las ventanas de una vez, con silencio antes y después
from numpy.lib.stride_tricks import sliding_window_view  # noqa: E402

kernel = decoding.oversampler(RATE)


def brute(x):
    padded = np.concatenate([np.zeros(15), x, np.zeros(15)]).astype(np.float32)
    return max(np.abs(sliding_window_view(padded, 16) @ kernel).max(), np.abs(x.astype(np.float32)).max())


noise = np.random.default_rng(1).standard_normal(RATE * 3) * 0.2
assert abs(measure(noise, step=1000).true_peak() - brute(noise)) < 1e-5
# El pico entre las dos últimas muestras (solo lo ven las ventanas que siguen en el silencio de después)
# cuenta aunque el último trozo acabe justo con ellas: dos muestras iguales dan ~1,27 veces entre medias
tail = np.zeros(RATE * 2)
tail[-2:] = 0.35
assert measure(tail, step=RATE).true_peak() > 0.35 * 1.2
assert abs(measure(tail, step=RATE).true_peak() - brute(tail)) < 1e-5
assert decoding.oversampler(96000).shape == (16, 1) and decoding.oversampler(192000) is None

# ------------------------------- Android: decodifica la plataforma (decoding.py)
import threading  # noqa: E402

import decoding  # noqa: E402
import loudness  # noqa: E402

assert loudness._layout(48000) == (4800, 48000, 1152, 49152)  # el escritorio mide exactamente igual que antes
assert [decoding.fast_len(n) for n in (1, 7, 49152, 49153, 45159)] == [1, 8, 49152, 50000, 46080]
t = np.arange(20 * 44100) / 44100
sine44 = 10 ** (-23 / 20) * np.sin(2 * np.pi * 997 * t)
m = LoudnessMeter(44100)  # a la frecuencia del archivo, sin convertirla
for i in range(0, len(t), 4096):
    m.feed(np.stack([sine44[i:i + 4096]] * 2, 1).astype(np.float32))
assert abs(m.loudness() + 23) < 0.05

# Cambio de frecuencia por FFT: misma duración, mismo tono, sin perder nivel
x = np.stack([np.sin(2 * np.pi * 1000 * t[:44100 * 3]), np.zeros(44100 * 3)], 1).astype(np.float32)
y = decoding.resample(x, 44100, 48000)
assert y.dtype == np.float32 and len(y) == 48000 * 3
ref = np.sin(2 * np.pi * 1000 * np.arange(48000 * 3) / 48000)
assert np.abs(y[4800:-4800, 0] - ref[4800:-4800]).max() < 1e-3 and np.abs(y[:, 1]).max() < 1e-6
assert len(decoding.resample(y, 48000, 44100)) == 44100 * 3
assert decoding.resample(x, 44100, 44100) is x
assert np.array_equal(decoding.stereo(np.ones((3, 1), np.float32)), np.ones((3, 2)))  # mono duplicado
assert decoding.stereo(np.arange(18, dtype=np.float32).reshape(3, 6)).shape == (3, 2)  # 5.1: izquierdo y derecho


class FakeStream(decoding.Stream):
    """Lo que daría Java: bloques de un archivo de mentira (o un fallo a medias)."""
    closed = []

    def __init__(self, path):
        if path == "no-decoder":
            raise ConnectionRefusedError
        if path == "roto":
            raise decoding.DecodeError("roto")
        self._path = path
        self.rate, self.channels, self._audio = FILES[path]

    def __iter__(self):
        for i in range(0, len(self._audio), 3000):
            if self._path == "a-medias" and i > 30000:
                raise decoding.DecodeError("se cortó")
            yield decoding.stereo(self._audio[i:i + 3000])

    def close(self):
        FakeStream.closed.append(1)


FILES = {"seno": (44100, 1, sine44[:, None].astype(np.float32)),
         "a-medias": (44100, 2, np.stack([sine44] * 2, 1).astype(np.float32))}
decoding.backend = FakeStream
gain, lufs, true_peak = loudness.analyze_stream(FakeStream("seno"))
assert abs(gain - 8.0) < 0.1 and abs(lufs + 26) < 0.1      # mono a -23 dBFS: -26 LUFS → +8 dB
assert abs(true_peak + 23) < 0.1                           # el seno llega a -23 dBFS
assert loudness.analyze_stream(FakeStream("a-medias")) is None       # se cortó: no se da ninguna ganancia
stop = threading.Event()
stop.set()
assert loudness.analyze_stream(FakeStream("seno"), stop) is False     # se pidió parar
assert len(FakeStream.closed) == 3                                    # siempre se cierra
job = loudness._ScanJob([], {}, None, None, threading.Event())
assert abs(job._analyze("seno")[0] - 8.0) < 0.1 and job._proc is None   # sin proceso hijo
assert job._analyze("roto") is None                                   # archivo malo: no se reintenta
assert job._analyze("no-decoder") is False                            # sin decodificador: para, sin marcarla

# Mezcla al ritmo con el audio de la plataforma: a la frecuencia del motor y con la duración real
FILES["tail"] = (44100, 2, two(drums(120, 90, 0.2, rate=44100)))
FILES["head"] = (44100, 2, two(drums(132, 70, 0.7, rate=44100)))
tail48, total = automix._decode_stream("tail", 48000, tail_s=automix.TAIL_S)
assert total == 90 and abs(len(tail48) / 48000 - automix.TAIL_S) < 0.1   # solo el final, ya a 48 kHz
head48, _ = automix._decode_stream("head", 48000, head_s=automix.HEAD_S)
assert abs(len(head48) / 48000 - automix.HEAD_S) < 0.1
assert automix._decode_stream("head", 48000, head_s=10, cancelled=lambda: True) == (None, 0.0)
assert automix._decode_stream("roto", 48000, head_s=10) == (None, 0.0)
start, join, matched, mix = automix.build("tail", "head", 48000, (1, 1), (1, 1), decode=automix._decode_stream)
assert matched and 60 < start < 90 and mix.dtype == np.float32 and mix.shape[1] == 2
done = []
automix._Job(7, ("tail", "head", 48000, (1, 1), (1, 1)),
             SimpleNamespace(emit=lambda *a: done.append(a))).run()      # en el mismo hilo, sin proceso hijo
assert done and done[0][0] == 7 and done[0][1][0] == start
decoding.backend = None
# ------------------------------------------------------- analizador de espectro
import spectrum  # noqa: E402

spec = spectrum.Spectrum()
spec.addViewer(); spec.addViewer(); spec.removeViewer()
assert spec.active                                                       # queda uno mirando
spec.removeViewer(); spec.removeViewer()
assert not spec.active and spec._viewers == 0                            # de más no baja de cero
spec.addViewer()
t = np.arange(48000) / 48000
tone = np.repeat((np.sin(2 * np.pi * 1000 * t) * 0.1).astype(np.float32)[:, None], 2, 1)  # -20 dBFS
for i in range(0, 48000, 4608):  # en bloques como los de Qt: la ventana cruza de uno a otro
    spec.feed(tone[i:i + 4608], 48000, 10.0 + i / 48000)
whens = [w for w, _ in spec._pending]
assert np.allclose(np.diff(whens), spectrum.HOP / 48000)                # una medida cada salto, sin huecos
assert abs(whens[0] - (10.0 + spectrum.FFT_SIZE / 2 / 48000)) < 1e-9     # en el centro de su ventana
levels = np.array([lv for _, lv in list(spec._pending)[2:]])
band = int(np.argmax(levels.mean(axis=0)))
assert band == int(np.argmin(abs(spectrum.CENTERS - 1000))), band       # la banda más cercana a 1 kHz
db = levels[:, band].mean() * spectrum.RANGE_DB + spectrum.TOP_DB - spectrum.RANGE_DB - spec._tilt[band]
assert abs(db - (-20.0)) < 1.5, db                                       # 0 dB = seno a escala completa
far = (spectrum.CENTERS < 250) | (spectrum.CENTERS > 4000)
assert levels[:, far].max() == 0                                         # lejos del tono, nada

# ------------------------------------------------------------------ velocidad
R = 48000
sine = np.repeat((0.5 * np.sin(2 * np.pi * 220 * np.arange(3 * R) / R)).astype(np.float32)[:, None], 2, 1)
for speed in (0.75, 1.5, 2.0):
    tp = Tempo()
    tp.speed = speed
    y = np.concatenate([tp.process(sine[i:i + 1024], R) for i in range(0, len(sine), 1024)])
    assert abs(len(sine) / len(y) - speed) < 0.05 * speed, (speed, len(y))            # dura 1/velocidad
    f = np.argmax(np.abs(np.fft.rfft(y[:, 0] * np.hanning(len(y))))) * R / len(y)
    assert abs(f - 220) < 2, (speed, f)                                                # el tono no cambia
    assert np.abs(np.diff(y[2000:-2000, 0])).max() < 0.02, speed                       # sin chasquidos
tp.reset()
assert len(tp.process(sine[:100], R)) == 0  # tras buscar empieza de cero: aún no hay una ventana entera

# --------------------------------------------- salida de audio que deja de sonar
import audio_engine  # noqa: E402
from PySide6.QtMultimedia import QtAudio  # noqa: E402


class _FakeSink:
    """QAudioSink de mentira: `accepted` solo avanza si se le escribe y está viva."""
    def __init__(self):
        self.accepted, self.state_, self.error_ = 0, QtAudio.State.ActiveState, QtAudio.Error.NoError

    def state(self): return self.state_
    def error(self): return self.error_
    def processedUSecs(self): return self.accepted


clock = [100.0]
audio_engine.time.monotonic = lambda: clock[0]
watcher = _AudioWorker(EqualizerFilter())
lost = []
watcher.sinkLost.connect(lost.append)
watcher._sink, watcher._priming, watcher._paused = _FakeSink(), False, False
watcher._progress = (-1, clock[0])
watcher._pending = bytearray(b"x" * 64)    # hay audio esperando…
for _ in range(10):                         # …y la salida lo acepta: viva
    watcher._sink.accepted += 10_000
    clock[0] += 0.5
    watcher._watch()
assert lost == []
watcher._pending.clear()                    # sin audio que entregar no es culpa de la salida
clock[0] += 5
watcher._watch()
assert lost == []
watcher._pending += b"x" * 64               # colgada: hay audio y no lo acepta
watcher._watch()
clock[0] += audio_engine.STALL_S + 0.1
watcher._watch()
assert len(lost) == 1 and watcher._lost and not watcher._pending
watcher._watch()
assert len(lost) == 1                       # un solo aviso hasta que se reabra
watcher._lost, watcher._progress = False, (-1, clock[0])
watcher._sink.state_, watcher._sink.error_ = QtAudio.State.StoppedState, QtAudio.Error.IOError
watcher._watch()
assert len(lost) == 2 and "IOError" in lost[1]  # Windows invalidó la salida: aviso al momento
watcher._lost, watcher._paused = False, True
watcher._sink.state_ = QtAudio.State.SuspendedState
watcher._sink.error_ = QtAudio.Error.NoError
clock[0] += 60
watcher._watch()
assert len(lost) == 2                       # en pausa nunca
watcher._sink = None                        # sin salida real: que __del__ no intente cerrarla

# ------------------------------------------------------- limitador True Peak
from limiter import LIMITS as LIMITER, LimiterFilter  # noqa: E402
from stage import clean  # noqa: E402

LR = 48000


def limit(x, step=4608, ceiling=-1.0, threshold=0.0, release=200.0):
    f = LimiterFilter()
    f.configure(True, ceiling, threshold, release)
    out = [f.process(x[i:i + step]) for i in range(0, len(x), step)] + [f.drain()]
    return np.concatenate(out), f


def true_peak_db(x):
    m = LoudnessMeter()
    m.feed(x)
    return 20 * np.log10(m.true_peak())


rng = np.random.default_rng(3)
ticks = np.arange(LR * 3) / LR
music = np.stack([np.sin(2 * np.pi * 110 * ticks) + 0.5 * np.sin(2 * np.pi * 11000 * ticks + 1),
                  0.7 * np.sin(2 * np.pi * 220 * ticks)], 1) * (0.55 + 0.45 * np.sin(2 * np.pi * 1.5 * ticks))[:, None]
music = (music + rng.standard_normal(music.shape) * 0.05).astype(np.float32)
music[LR] = 3.0                                             # un golpe suelto
quiet_part = music * (0.8 / 10 ** (true_peak_db(music) / 20))
y, f = limit(quiet_part)
assert np.array_equal(y, quiet_part) and f.take_reduction() == 0  # lo que no llega sale idéntico, sin perder nada
assert true_peak_db(music) > 6
y, f = limit(music)
assert len(y) == len(music) and -1.5 < true_peak_db(y) < -0.95, true_peak_db(y)  # techo, también entre muestras
assert f.take_reduction() > 6 and f.take_reduction() == 0  # el indicador: lo mayor desde la última consulta
for step in (100, 777, 20000):                              # no depende de cómo lleguen los bloques
    assert np.allclose(limit(music, step)[0], y, atol=1e-5), step
g = y[:, 0] / music[:, 0], y[:, 1] / music[:, 1]
ok = (np.abs(music) > 0.05).all(axis=1)
assert np.allclose(g[0][ok], g[1][ok], atol=1e-4)           # la misma ganancia en los dos canales
gain_db = 20 * np.log10(g[0][ok])
assert np.abs(np.diff(gain_db)).max() < 1.0                 # sin saltos: la ganancia va en rampa
# Muestras a -3 dB con el pico real a 0 dB: hay que limitarlo aunque ninguna muestra pase del techo
between = np.repeat((np.sin(2 * np.pi * 12000 * ticks[:LR] + np.pi / 4)).astype(np.float32)[:, None], 2, 1)
assert np.abs(between).max() < 0.71 and abs(np.abs(limit(between)[0][LR // 2:LR // 2 + 99]).max() / 0.7071 - 0.891) < 0.01
# Recuperación: `release` ms por cada 10 dB
fall = np.interp(np.arange(LR), [LR // 4, LR // 4 + 480], [9, -20])  # 10 dB por encima del techo, y cae
step_down = np.repeat((10 ** (fall / 20)).astype(np.float32)[:, None], 2, 1)
rec = 20 * np.log10(limit(step_down, release=400.0)[0][:, 0] / step_down[:, 0])
assert abs(rec[LR // 4 + LR // 5] + 5) < 0.3 and abs(rec[LR // 4 + LR // 2]) < 0.01  # a los 200 ms, la mitad
# Umbral por debajo del techo: curva suave que se acerca al techo sin tocarlo
low = np.full((LR, 2), 10 ** (-3 / 20), np.float32)
level = 20 * np.log10(limit(low, ceiling=-1.0, threshold=-6.0)[0][LR // 2, 0])
assert abs(level - (-6 + 5 * (1 - np.exp(-3 / 5)))) < 0.01
# Al apagarlo se recupera poco a poco y vuelve al paso directo, sin perder ni repetir muestras
f = LimiterFilter()
block = music[:4608]
assert f.process(block) is block                            # apagado: ni copia ni retardo
f.configure(True, -1.0, 0.0, 100.0)
parts = [f.process(music[i:i + 4608]) for i in range(0, LR, 4608)]
f.configure(False, -1.0, 0.0, 100.0)
parts += [f.process(music[i:i + 4608]) for i in range(len(parts) * 4608, len(music), 4608)]
assert f._held is None and len(np.concatenate(parts)) == len(music)
assert np.array_equal(np.concatenate(parts)[-LR // 2:], music[-LR // 2:])
assert LimiterFilter().drain() is None
for rate in (8000, 44100, 96000, 192000):                   # a cualquier frecuencia, sin perder muestras
    f = LimiterFilter()
    f.set_rate(rate)
    f.configure(True, -1.0, 0.0, 200.0)
    z = np.concatenate([f.process(music[:5000]), f.process(music[5000:5003]), f.drain()])
    assert len(z) == 5003 and np.abs(z).max() < 0.9
assert clean(LIMITER["ceiling"], "x") == clean(LIMITER["ceiling"], float("nan")) == -0.3
assert clean(LIMITER["release"], 9999) == 1000

# En la cadena: último, y al acabar la canción suena lo que tenía en espera
f = LimiterFilter()
f.configure(True, -1.0, 0.0, 200.0)
w = _AudioWorker(EqualizerFilter(), limiter=f)
w._sink, w._drain = True, lambda: None
for i in range(0, len(music), 4608):
    w.push(music[i:i + 4608].copy(), i * 1e6 / LR)
w.push(None, 0)
sent = np.frombuffer(bytes(w._pending), np.float32).reshape(-1, 2)
assert np.array_equal(sent, y)
w._sink = None

# --------------------------------------------------- ecualizador paramétrico
import parametric  # noqa: E402
from equalizer import FREQUENCIES, design_kernel  # noqa: E402


def band(kind, freq, gain=0.0, q=0.71, enabled=True):
    return parametric.clean_band({"type": kind, "freq": freq, "gain": gain, "q": q, "enabled": enabled})


def at(bands, *freqs, rate=48000):
    return parametric.response_db(np.array(freqs, float), bands, rate)


assert np.allclose(at([band("PK", 1000, 6, 2)], 1000, 20, 20000), [6, 0, 0], atol=0.05)
assert np.allclose(at([band("LS", 105, 5.5, 0.7)], 1, 105, 10000), [5.5, 2.75, 0], atol=0.02)
assert np.allclose(at([band("HS", 8000, -4)], 20, 8000, 23990), [0, -2, -4], atol=0.02)
assert np.allclose(at([band("HP", 100, q=0.7071)], 100, 50, 5000), [-3.01, -12.3, 0], atol=0.05)
assert np.allclose(at([band("LP", 1000, q=0.7071)], 1000, 20), [-3.01, 0], atol=0.05)
assert at([band("NO", 1000, q=2)], 1000)[0] < -100 and abs(at([band("BP", 1000, q=2)], 1000)[0]) < 1e-6
assert not at([band("PK", 1000, 6, enabled=False)], 1000)[0]
assert np.isfinite(at([band("LP", 20000), band("HS", 20000, 5)], 10000, 20000, rate=8000)).all()  # más allá de Nyquist


def recursive(x, b):
    """El filtro de verdad, muestra a muestra: la referencia."""
    (b0, b1, b2), (a0, a1, a2) = parametric._coefficients(b["type"], b["freq"], b["gain"], b["q"], 48000)
    x1 = x2 = y1 = y2 = 0.0
    y = []
    for v in x:
        o = (b0 * v + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0
        x2, x1, y2, y1 = x1, v, y1, o
        y.append(o)
    return np.array(y)


# El filtro que suena es idéntico a pasar por los filtros uno tras otro, fase incluida
autoeq = [band("LS", 105, 5.5, 0.7), band("PK", 3200, -4.1, 2.8), band("HS", 10000, 2.0, 0.7)]
x = np.random.default_rng(5).standard_normal(20000) * 0.1
ref = x
for b in autoeq:
    ref = recursive(ref, b)
eq = EqualizerFilter()
eq.set_parametric(True, -6.0, autoeq)
eq.process(np.zeros((10, 2), np.float32))  # el primer bloque funde desde el paso directo
stereo = np.repeat(x.astype(np.float32)[:, None], 2, 1)
got = np.concatenate([eq.process(stereo[i:i + 4608]) for i in range(0, len(x), 4608)])
assert np.abs(got[:, 0] - ref * 10 ** (-6 / 20)).max() < 2e-5, np.abs(got[:, 0] - ref * 10 ** (-6 / 20)).max()
# Con el gráfico a la vez se suman; apagado cada uno, no cuenta
graphic = [3.0] * len(FREQUENCIES)
eq.configure(True, 0.0, graphic)
f = np.array([1000.0])
assert abs(eq.curve_db(f)[0] - (3 - 6 + at(autoeq, 1000)[0])) < 1e-9
eq.set_parametric(False, -6.0, autoeq)
assert eq.curve_db(f)[0] == 3 and np.array_equal(eq._kernel[1], design_kernel(graphic, 0.0, 48000))
eq.configure(False, 0.0, graphic)
assert eq._kernel[1] is None and EqualizerFilter().process(stereo) is stereo
# Un filtro estrecho en graves necesita más longitud; cambiar entre longitudes no rompe la cola
eq.set_parametric(True, 0.0, [band("PK", 30, 10, 10)])
assert len(eq._kernel[1]) == 32768 and len(design_kernel(graphic, 0.0, 48000, autoeq)) == 8192
spectrum_db = 20 * np.log10(np.abs(np.fft.rfft(eq._kernel[1], 1 << 18)))
assert abs(spectrum_db.max() - 10) < 0.3
for params in ((True, 0.0, autoeq), (True, 0.0, [band("PK", 30, 10, 10)]), (False, 0.0, [])):
    eq.set_parametric(*params)
    for size in (4608, 100, 4608):
        z = eq.process(stereo[:size])
        assert len(z) == size and np.isfinite(z).all() and np.abs(z).max() < 5

# Archivos: AutoEQ, REW y Equalizer APO
text = """Preamp: -6.2 dB
Filter 1: ON LSC Fc 105 Hz Gain 5.5 dB Q 0.70
Filter 2: ON PK Fc 1,234.5 Hz Gain -2,3 dB Q 1.41
Filter 3: OFF HSC Fc 10000 Hz Gain 2.0 dB Q 0.70
Filter  4: ON  None
Filter 5: ON LS 6dB Fc 50 Hz Gain 3 dB
Filter 6: ON AP Fc 900 Hz Q 0.7
Filter 7: ON HPQ Fc 20 Hz Q 0.707
"""
preamp, got, skipped = parametric.parse(text)
assert preamp == -6.2 and skipped == 2 and [b["type"] for b in got] == ["LS", "PK", "HS", "HP"]
assert (got[1]["freq"], got[1]["gain"], got[1]["q"]) == (1234.5, -2.3, 1.41) and not got[2]["enabled"]
assert parametric.parse(parametric.to_text(preamp, got)) == (preamp, got, 0)  # ida y vuelta
every = [band(k, 440.123, 3.3, 2.5) for k in parametric.TYPES]
again = parametric.parse(parametric.to_text(0.0, every))[1]
assert [(b["type"], b["freq"], b["q"]) for b in again] == [(k, 440.123, 2.5) for k in parametric.TYPES]
for bad in ("", "GraphicEQ: 20 0; 30 1", "Channel: L\nFilter 1: ON PK Fc 100 Hz Gain 1 dB Q 1"):
    try:
        parametric.parse(bad)
        raise SystemExit("debía fallar: " + bad)
    except ValueError:
        pass
assert len(parametric.clean_bands([{"type": "PK"}] * 50)) == parametric.MAX_BANDS and parametric.clean_bands("{") == []

# Perfiles de audífonos incluidos (AutoEQ): todos se leen enteros y la búsqueda pone delante lo esperado
import autoeq  # noqa: E402

assert autoeq.count() > 8000
for i in range(autoeq.count()):
    name, source, preamp, bands = autoeq.profile(i)
    assert name and source and preamp in (0.0, parametric.clean_preamp(preamp)) and 1 <= len(bands) <= parametric.MAX_BANDS, name
    line = autoeq._load()[i][1]
    assert autoeq.to_line(*line[:3], line[3] == "1", preamp, bands) == "\t".join(line), name  # nada recortado por los límites
assert autoeq.profile(-1) is None and autoeq.profile(autoeq.count()) is None
for text in ("hd600", "Sennheiser HD 600", "hd-600", "600 sennheiser hd"):
    first = autoeq.search(text)[0][0]
    assert first["name"] == "Sennheiser HD 600" and first["recommended"], (text, first)
found, total = autoeq.search("a")
assert len(found) == autoeq.MAX_RESULTS < total
assert autoeq.search("  ") == ([], 0) and autoeq.search("esto no existe") == ([], 0)

# ---------------------------------------------------------------- crossfeed
from crossfeed import CrossfeedFilter  # noqa: E402


def cross(x, step=4608, level=-6.0, cutoff=700.0, rate=48000):
    f = CrossfeedFilter()
    f.set_rate(rate)
    f.configure(True, level, cutoff)
    f.process(np.zeros((10, 2), np.float32))  # el primer bloque funde desde el paso directo
    return np.concatenate([f.process(x[i:i + step]) for i in range(0, len(x), step)])


# Lo centrado queda idéntico y la suma de los canales no cambia nunca
centre = np.repeat(music[:, :1], 2, 1)
assert np.array_equal(cross(centre), centre)
y = cross(music)
assert np.allclose(y.sum(axis=1), music.sum(axis=1), atol=1e-6)
for step in (100, 777, 20000):  # no depende de cómo lleguen los bloques
    assert np.allclose(cross(music, step), y, atol=1e-6), step
# Un sonido solo a la izquierda: en los graves, el otro oído lo oye `level` dB más bajo; en los agudos, casi nada
impulse = np.zeros((48000, 2), np.float32)
impulse[0, 0] = 1
for rate in (44100, 48000, 192000):
    for level, cutoff in ((-6.0, 700.0), (-9.5, 650.0), (-3.0, 300.0)):
        h = np.fft.rfft(cross(impulse, level=level, cutoff=cutoff, rate=rate), axis=0)
        ratio = 20 * np.log10(np.abs(h[:, 1] / h[:, 0]))
        hz = np.fft.rfftfreq(48000, 1 / rate)
        assert abs(ratio[0] - level) < 0.01, (rate, level, ratio[0])
        assert ratio[np.searchsorted(hz, 10000)] < level - 12
        late = -np.angle(h[:, 1] / h[:, 0])[1:20] / (2 * np.pi * hz[1:20])  # y llega más tarde
        assert (late > 1e-4).all() and (late < 1.2e-3).all(), late
# Al encender, apagar o mover un control no hay saltos; apagado del todo, ni copia
flat = np.stack([np.full(LR, 0.5), np.full(LR, -0.5)], 1).astype(np.float32)
f = CrossfeedFilter()
assert f.process(flat) is flat
out = []
for params in ((True, -6.0, 700.0), (True, -3.0, 2000.0), (False, -3.0, 2000.0)):
    f.configure(*params)
    out += [f.process(flat[:4608]), f.process(flat[:4608])]
assert np.abs(np.diff(np.concatenate(out), axis=0)).max() < 1e-3
block = flat[:4608]
assert f.process(block) is block

print("ok")
