"""Salida de audio: QMediaPlayer decodifica, el ecualizador filtra y QAudioSink reproduce.

QMediaPlayer no tiene salida de audio propia: entrega el audio decodificado (al ritmo real)
por un QAudioBufferOutput. Cada bloque se filtra y se escribe en un QAudioSink que vive en
un hilo aparte, para que la música no se corte aunque la interfaz esté ocupada.
"""
import time

import numpy as np
from PySide6.QtCore import QCoreApplication, QObject, QThread, QTimer, Qt, Signal, Slot
from PySide6.QtMultimedia import QAudioBufferOutput, QAudioDevice, QAudioFormat, QAudioSink, QMediaPlayer, QtAudio

from crossfeed import CrossfeedFilter
from equalizer import EqualizerFilter
from limiter import LimiterFilter
from tempo import Tempo

CHANNELS = 2
SINK_BUFFER_US = 200_000    # búfer del dispositivo
PRIME_S = 0.15              # audio acumulado antes de arrancar (margen contra cortes)
SEEK_TOLERANCE_US = 1_000_000
MAX_STALE_BLOCKS = 8        # tras buscar, bloques viejos que se descartan como mucho
MIX_BRIDGE_S = 0.4          # audio que debe haber en el búfer mientras carga la canción que entra (hasta ~200 ms)
STALL_S = 1.5               # sonando, tanto tiempo sin que la salida acepte audio = la salida murió
_DEAD = (QtAudio.Error.OpenError, QtAudio.Error.IOError, QtAudio.Error.FatalError)


def _float_format(rate: int) -> QAudioFormat:
    fmt = QAudioFormat()
    fmt.setSampleRate(rate)
    fmt.setChannelCount(CHANNELS)
    fmt.setSampleFormat(QAudioFormat.SampleFormat.Float)
    return fmt


class _Mix:
    """Transición ya hecha entre dos canciones (`automix.py`). Los bloques que entrega QMediaPlayer marcan el
    ritmo (primero los de la que sale, luego los de la que entra), pero lo que suena es `audio`."""

    def __init__(self, audio: np.ndarray, start_us: float, join_us: float, seam: int):
        self.audio = audio
        self.start_us = start_us         # instante de la que sale en que empieza
        self.join_us = join_us           # instante de la que entra en que acaba
        self.seam = seam                 # frames de empalme al principio y (de más) al final
        self.length = len(audio) - seam
        self.used = 0
        self.started = self.switched = False
        self.resume_us = 0.0             # desde dónde se pidió la que entra
        self.at = None                   # frame de la mezcla que le toca a su próximo bloque

    def outgoing(self, samples, start_us, rate):
        """Bloque de la canción que sale -> lo que debe sonar."""
        k = round((self.start_us - start_us) * rate / 1e6)
        if self.started:
            k = 0
        elif k >= len(samples):
            return samples
        elif k < 0:  # el bloque donde empezaba no llegó
            self.used, k = -k, 0
        self.started = True
        piece = self.audio[self.used:self.used + len(samples) - k]
        fade = np.clip((self.used + np.arange(len(piece))) / self.seam, 0, 1)[:, None].astype(np.float32)
        piece = piece * fade + samples[k:k + len(piece)] * (1 - fade)
        self.used += len(piece)
        return np.concatenate([samples[:k], piece])

    def switch(self, rate, buffered_s) -> np.ndarray:
        """A mitad de la mezcla: pasa a marcar el ritmo la que entra. Devuelve audio para cubrir su carga
        (solo lo que falte: si no, la latencia crecería en cada canción)."""
        self.switched = True
        missing = int(max(0.0, MIX_BRIDGE_S - buffered_s) * rate)
        piece = self.audio[self.used:min(self.length, self.used + missing)]
        self.used += len(piece)
        self.resume_us = self.join_us - (self.length - self.used) * 1e6 / rate
        return piece

    def incoming(self, samples, start_us, rate):
        """Bloque de la canción que entra -> lo que debe sonar (None: aún es de la que sale)."""
        if self.at is None:
            if abs(start_us - self.resume_us) > SEEK_TOLERANCE_US:
                return None
            self.at = self.length - round((self.join_us - start_us) * rate / 1e6)
        begin, end = self.at, self.at + len(samples)
        self.at = end
        out = [self.audio[self.used:min(max(end, self.used), self.length)]]
        live_from = max(begin, self.used, self.length)
        if end > live_from:
            live = samples[live_from - begin:]
            tail = self.audio[live_from:live_from + len(live)]
            fade = (np.arange(len(tail)) + live_from - self.length)[:, None].astype(np.float32) / self.seam
            out += [tail * (1 - fade) + live[:len(tail)] * fade, live[len(tail):]]
        self.used = max(self.used, end)
        return np.concatenate(out)

    def finished(self) -> bool:
        return self.used >= self.length + self.seam


class _AudioWorker(QObject):
    """Vive en el hilo de audio: filtra cada bloque y lo escribe en el QAudioSink."""

    mixSwitched = Signal(int)  # ms desde donde debe seguir la canción que entra
    # La salida dejó de sonar (p. ej. los audífonos Bluetooth se desconectaron un instante: Windows invalida
    # la salida abierta aunque el dispositivo «sea el mismo»). El reproductor la vuelve a abrir.
    sinkLost = Signal(str)

    def __init__(self, eq_filter: EqualizerFilter, *taps, crossfeed: CrossfeedFilter | None = None,
                 limiter: LimiterFilter | None = None):
        super().__init__()
        self._filter = eq_filter
        # Recién creados están apagados: paso directo
        self._crossfeed = crossfeed or CrossfeedFilter()
        self._limiter = limiter or LimiterFilter()
        self._taps = taps  # analizadores (`LevelMeter`, `Spectrum`): wants_audio() y feed()
        self._sink = None
        self._io = None
        self._timer = None
        self._rate = 48000
        self._int16 = False
        self._bytes_per_s = 1
        self._frame_bytes = 1
        self._pending = bytearray()
        self._volume = 1.0
        self._paused = False
        self._priming = True
        self._expect_us = None  # tras buscar: inicio esperado del primer bloque nuevo
        self._stale = 0
        # Crossfade: principio ya decodificado de la siguiente canción, que se mezcla con el final de esta
        self._intro = None
        self._intro_used = 0
        self._fade = (0, 1)     # (inicio, fin) del fundido, en µs de la canción actual
        self._splice_us = None  # la siguiente canción sigue sonando desde aquí (fin de la intro)
        self._last_us = 0
        self._mix = None        # mezcla al ritmo (`_Mix`), en vez del crossfade
        self._tempo = Tempo()   # otra velocidad sin cambiar el tono (perfiles de tipo Podcast)
        self._lost = False      # ya se avisó de que la salida murió (hasta que se vuelva a abrir)
        self._progress = (-1, 0.0)  # (audio aceptado por la salida en µs, cuándo cambió por última vez)
        self.latency = 0.0  # segundos entre lo que entrega QMediaPlayer y lo que se oye

    # ---------------------------------------------------------------- sink
    @Slot(object, int)
    def open(self, device: QAudioDevice, rate: int):
        self._close_sink()
        fmt = _float_format(rate)
        self._int16 = not device.isNull() and not device.isFormatSupported(fmt)
        if self._int16:
            fmt.setSampleFormat(QAudioFormat.SampleFormat.Int16)
        self._rate = rate
        self._filter.set_rate(rate)
        self._crossfeed.set_rate(rate)
        self._limiter.set_rate(rate)
        self._bytes_per_s = fmt.bytesForDuration(1_000_000)
        self._frame_bytes = fmt.bytesPerFrame()
        self._pending.clear()
        self._intro = self._splice_us = self._mix = None
        self._tempo.reset()
        self._sink = QAudioSink(device, fmt, self)
        self._sink.setBufferSize(fmt.bytesForDuration(SINK_BUFFER_US))
        self._sink.setVolume(self._volume)
        self._start()
        if self._timer is None:
            self._timer = QTimer(self, interval=10)
            self._timer.timeout.connect(self._drain)

    def _tick(self, on: bool):
        """El temporizador solo corre mientras hay audio que entregar: en pausa, en reposo o esperando
        el primer bloque se para (despertaba 100 veces/s para nada: ~3 % de CPU con la app quieta)."""
        if self._timer is not None and on != self._timer.isActive():
            if on:
                self._timer.start()
            else:
                self._timer.stop()

    def _start(self):
        self._io = self._sink.start()
        self._lost = False
        self._progress = (-1, time.monotonic())
        if self._paused:
            self._sink.suspend()
        self._priming = True

    def _close_sink(self):
        if self._sink is not None:
            self._sink.stop()
            self._sink.deleteLater()
        self._sink = self._io = None

    @Slot()
    def close(self):
        if self._timer is not None:
            self._timer.stop()
        self._close_sink()

    # --------------------------------------------------------------- audio
    def _buffered_s(self) -> float:
        in_sink = self._sink.bufferSize() - self._sink.bytesFree() if self._sink else 0
        return (len(self._pending) + max(0, in_sink)) / self._bytes_per_s

    @Slot(object, object)
    def push(self, samples, start_us):
        if self._sink is None:
            return
        if samples is None:  # fin de la canción: que suene lo que queda aunque sea poco
            if self._mix is not None:
                if self._mix.switched:
                    return  # fin de la que sale: la mezcla sigue con los bloques de la que entra
                self._mix = None
            if self._intro is not None:
                self._splice()
            rest = self._limiter.drain()
            if rest is not None:
                self._output(rest)
            self._priming = False
            self._drain()
            return
        if self._expect_us is not None:
            if abs(start_us - self._expect_us) > SEEK_TOLERANCE_US and self._stale < MAX_STALE_BLOCKS:
                self._stale += 1  # bloque de antes de buscar que llegó tarde
                return
            self._expect_us = None
        if self._mix is not None:
            samples = self._run_mix(samples, start_us)
            if samples is not None and len(samples):
                self._write(samples)
            return
        if self._intro is not None:
            if start_us < self._last_us - SEEK_TOLERANCE_US:  # el tiempo volvió atrás: ya es la siguiente
                self._splice()
            else:
                samples = self._mix_intro(samples, start_us)
        self._last_us = start_us
        if self._splice_us is not None:
            skip = round((self._splice_us - start_us) * self._rate / 1e6)
            if skip >= len(samples):
                return  # parte que ya sonó dentro de la intro
            samples = samples[max(0, skip):]
            self._splice_us = None
        self._write(samples)

    def _mix_intro(self, samples, start_us):
        """Fundido de potencia constante entre el final de esta canción y la intro de la siguiente."""
        start, end = self._fade
        t = start_us + np.arange(len(samples)) * (1e6 / self._rate)
        k = int(np.searchsorted(t, start))
        if k == len(samples):
            return samples
        r = np.clip((t[k:] - start) / (end - start), 0.0, 1.0)[:, None] * (np.pi / 2)
        piece = self._intro[self._intro_used:self._intro_used + len(r)]
        self._intro_used += len(piece)
        out = samples.copy()
        out[k:] *= np.cos(r)
        out[k:k + len(piece)] += piece * np.sin(r[:len(piece)])
        return out

    def _run_mix(self, samples, start_us):
        mix = self._mix
        if mix.switched:
            samples = mix.incoming(samples, start_us, self._rate)
            if mix.finished():
                self._mix = None
            return samples
        samples = mix.outgoing(samples, start_us, self._rate)
        if mix.used >= mix.length // 2:
            samples = np.concatenate([samples, mix.switch(self._rate, self._buffered_s())])
            self.mixSwitched.emit(round(mix.resume_us / 1000))
        return samples

    def _splice(self):
        """Termina la canción actual: suena el resto de la intro y la siguiente sigue desde su final."""
        rest = self._intro[self._intro_used:]
        self._splice_us = len(self._intro) * 1e6 / self._rate
        self._intro = None
        if len(rest):
            self._write(rest)

    def _write(self, samples):
        if self._tempo.speed != 1.0:
            samples = self._tempo.process(samples, self._rate)
            if not len(samples):
                return
        self._output(self._limiter.process(self._crossfeed.process(self._filter.process(samples))))

    def _output(self, out):
        if not len(out):
            return
        sounds_at = None
        for tap in self._taps:
            if tap.wants_audio():
                if sounds_at is None:
                    sounds_at = time.monotonic() + self._buffered_s()
                tap.feed(out, self._rate, sounds_at)
        np.clip(out, -1.0, 1.0, out=out)
        data = (out * 32767).astype(np.int16) if self._int16 else out
        self._pending += data.tobytes()
        self._drain()

    def _drain(self):
        if self._sink is None:
            return
        if self._priming and len(self._pending) < PRIME_S * self._bytes_per_s:
            self._tick(False)  # el próximo bloque (_write) vuelve a llamar aquí
            return
        self._priming = False
        n = min(len(self._pending), self._sink.bytesFree())
        n -= n % self._frame_bytes
        if n > 0:
            written = self._io.write(bytes(self._pending[:n]))
            if written > 0:
                del self._pending[:written]
        if not self._pending and not self._paused and self._sink.bytesFree() >= self._sink.bufferSize():
            self._priming = True  # se quedó sin audio: volver a acumular antes de seguir
        self.latency = self._buffered_s()
        self._watch()
        self._tick(not self._paused and not self._priming and not self._lost)

    def _watch(self):
        """¿Sigue viva la salida? Se consulta (la señal stateChanged no llega a Python en PySide 6.12)."""
        if self._lost or self._sink is None:
            return
        state, error = self._sink.state(), self._sink.error()
        dead = state == QtAudio.State.StoppedState and error in _DEAD
        now, accepted = time.monotonic(), self._sink.processedUSecs()
        # Colgada = hay audio esperando y no lo acepta. Si lo que falta es audio que entre (al reanudar,
        # al cargar), la salida no tiene la culpa.
        if self._paused or self._priming or not self._pending or accepted != self._progress[0]:
            self._progress = (accepted, now)
        elif now - self._progress[1] > STALL_S:
            dead = True  # sin error a la vista, pero no acepta nada: la salida está colgada
        if dead:
            self._lost = True
            self._pending.clear()  # al reabrir se sigue con el audio que llegue: no acumular
            self.sinkLost.emit(f"{state.name}, {error.name}")

    @Slot(object)
    def flush(self, expect_us):
        """Descarta lo que aún no sonó (al buscar o cambiar de canción)."""
        self._pending.clear()
        self._filter.reset()
        self._crossfeed.reset()
        self._limiter.reset()
        self._expect_us, self._stale = expect_us, 0
        self._intro = self._splice_us = self._mix = None
        self._tempo.reset()
        if self._sink is not None:
            self._sink.stop()
            self._start()
        self.latency = 0.0

    @Slot(object, object, object)
    def arm(self, intro, fade_start_us, end_us):
        self._intro, self._intro_used = intro, 0
        self._fade = (fade_start_us, max(end_us, fade_start_us + 1))
        self._splice_us = self._mix = None

    @Slot(object, object, object, int)
    def arm_mix(self, audio, start_us, join_us, seam):
        self._mix = _Mix(audio, start_us, join_us, seam)
        self._intro = self._splice_us = None

    @Slot()
    def cancel_mix(self):
        if self._mix is not None and not self._mix.switched:
            self._mix = None

    def mix_started(self) -> bool:
        mix = self._mix
        return mix is not None and mix.started

    @Slot(bool)
    def set_paused(self, paused: bool):
        self._paused = paused
        self._progress = (-1, time.monotonic())  # el tiempo en pausa no cuenta como cuelgue
        if self._sink is not None:
            if paused:
                self._sink.suspend()
                self._tick(False)
            else:
                self._sink.resume()
                self._drain()

    @Slot(float)
    def set_speed(self, speed: float):
        if speed != self._tempo.speed:
            self._tempo.speed = speed
            self._tempo.reset()

    @Slot(float)
    def set_volume(self, volume: float):
        self._volume = volume
        if self._sink is not None:
            self._sink.setVolume(volume)


class AudioEngine(QObject):
    """Lo que `Player` usa para sonar: dispositivo, volumen, pausa y vaciado del búfer."""

    volumeChanged = Signal()
    deviceChanged = Signal()
    mixSwitched = Signal(int)  # la mezcla al ritmo va por la mitad: toca cargar la siguiente en ese ms
    sinkLost = Signal(str)     # la salida murió (ver _AudioWorker.sinkLost): hay que volver a abrirla
    # Hacia el hilo de audio (en cola)
    _open = Signal(object, int)
    _push = Signal(object, object)
    _flush = Signal(object)
    _arm = Signal(object, object, object)
    _arm_mix = Signal(object, object, object, int)
    _cancel_mix = Signal()
    _paused = Signal(bool)
    _volume_out = Signal(float)
    _speed = Signal(float)
    _close = Signal()

    def __init__(self, media: QMediaPlayer, eq_filter: EqualizerFilter, taps: tuple = (), parent=None,
                 crossfeed: CrossfeedFilter | None = None, limiter: LimiterFilter | None = None):
        super().__init__(parent)
        self._media = media
        self._device = QAudioDevice()
        self._rate = 0
        self._buffer_outputs: dict[int, QAudioBufferOutput] = {}  # frecuencia -> salida (ver set_device)
        self._volume = 1.0
        self._muted = False
        self._gains = np.ones(CHANNELS, np.float32)  # ReplayGain × balance, por canal

        self._thread = QThread(self)
        self._thread.setObjectName("audio")
        self._worker = _AudioWorker(eq_filter, *taps, crossfeed=crossfeed, limiter=limiter)
        self._worker.moveToThread(self._thread)
        self._open.connect(self._worker.open)
        self._push.connect(self._worker.push)
        self._flush.connect(self._worker.flush)
        self._arm.connect(self._worker.arm)
        self._arm_mix.connect(self._worker.arm_mix)
        self._cancel_mix.connect(self._worker.cancel_mix)
        self._worker.mixSwitched.connect(self.mixSwitched)
        self._worker.sinkLost.connect(self.sinkLost)
        self._paused.connect(self._worker.set_paused)
        self._volume_out.connect(self._worker.set_volume)
        self._speed.connect(self._worker.set_speed)
        self._close.connect(self._worker.close, Qt.ConnectionType.BlockingQueuedConnection)
        self._thread.start(QThread.Priority.TimeCriticalPriority)

        media.playbackStateChanged.connect(self._on_state)
        app = QCoreApplication.instance()
        if app is not None:
            app.aboutToQuit.connect(self.shutdown)

    # ----------------------------------------------------------- dispositivo
    def device(self) -> QAudioDevice:
        return self._device

    def is_open(self) -> bool:
        return self._rate > 0

    def is_int16(self) -> bool:
        """El dispositivo no admite 32 bit float: las muestras salen en 16 bit."""
        return self._worker._int16

    def rate(self) -> int:
        return self._rate

    def set_device(self, device: QAudioDevice):
        self._device = device
        rate = device.preferredFormat().sampleRate() if not device.isNull() else 0
        rate = rate or 48000
        if rate != self._rate:
            # Qt convierte el audio decodificado a la frecuencia del dispositivo. Una salida por frecuencia,
            # que nunca se borra: al destruir la anterior, QMediaPlayer (Qt 6.12) suelta también la nueva
            # y deja de entregar audio (no se oía nada tras pasar, p. ej., de 48 a 96 kHz).
            self._rate = rate
            output = self._buffer_outputs.get(rate)
            if output is None:
                output = self._buffer_outputs[rate] = QAudioBufferOutput(_float_format(rate), self)
                output.audioBufferReceived.connect(self._on_buffer, Qt.ConnectionType.DirectConnection)
            self._media.setAudioBufferOutput(output)
        self._open.emit(device, rate)
        self.deviceChanged.emit()

    def _on_buffer(self, buffer):
        # Hilo interno de QMediaPlayer: copiar y mandar al hilo de audio
        if not buffer.isValid() or buffer.frameCount() == 0:
            self._push.emit(None, 0)
            return
        samples = np.frombuffer(buffer.constData(), np.float32).reshape(-1, CHANNELS) * self._gains
        self._push.emit(samples, buffer.startTime())

    # ------------------------------------------------------------- volumen
    def volume(self) -> float:
        return self._volume

    def muted(self) -> bool:
        return self._muted

    def set_volume(self, volume: float):
        if volume != self._volume:
            self._volume = volume
            self._send_volume()

    def set_muted(self, muted: bool):
        if muted != self._muted:
            self._muted = muted
            self._send_volume()

    def set_gains(self, left: float, right: float):
        """Ganancia lineal de cada canal, desde el siguiente bloque que entregue QMediaPlayer."""
        self._gains = np.array([left, right], np.float32)

    def set_speed(self, speed: float):
        """Velocidad de reproducción sin cambiar el tono: QMediaPlayer entrega más (o menos) audio
        por segundo y el hilo de audio lo ajusta al tiempo real."""
        if speed != self._media.playbackRate():
            self._media.setPlaybackRate(speed)
            self._speed.emit(speed)

    def _send_volume(self):
        self._volume_out.emit(0.0 if self._muted else self._volume)
        self.volumeChanged.emit()

    # ------------------------------------------------------------ reproducción
    def _on_state(self, state):
        # En pausa se congela lo que ya estaba en el búfer; al parar se deja terminar
        self._paused.emit(state == QMediaPlayer.PlaybackState.PausedState)

    def flush(self, position_ms: int = -1):
        """Descarta lo pendiente. `position_ms`: dónde empieza el audio nuevo (-1 si no hay)."""
        self._flush.emit(position_ms * 1000 if position_ms >= 0 else None)

    def crossfade(self, intro: np.ndarray, fade_start_ms: int, end_ms: int):
        """Mezcla `intro` (principio de la siguiente, ya con su ganancia) entre esos dos instantes."""
        self._arm.emit(intro, fade_start_ms * 1000, end_ms * 1000)

    def mix(self, audio: np.ndarray, start_s: float, join_s: float, seam_s: float):
        """Suena `audio` desde `start_s` de la canción actual; la siguiente sigue desde `join_s`."""
        self._arm_mix.emit(audio, start_s * 1e6, join_s * 1e6, round(seam_s * self._rate))

    def cancel_mix(self):
        """Quita la mezcla si aún no se pidió la siguiente canción."""
        self._cancel_mix.emit()

    def mix_started(self) -> bool:
        return self._worker.mix_started()

    def latency_ms(self) -> int:
        """Cuánto va por delante QMediaPlayer de lo que de verdad se oye."""
        return int(self._worker.latency * 1000)

    @Slot()
    def shutdown(self):
        if self._thread.isRunning():
            self._close.emit()
            self._thread.quit()
            self._thread.wait()
