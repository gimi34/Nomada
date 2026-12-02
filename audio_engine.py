"""Salida de audio: QMediaPlayer decodifica, el ecualizador filtra y QAudioSink reproduce.

QMediaPlayer no tiene salida de audio propia: entrega el audio decodificado (al ritmo real)
por un QAudioBufferOutput. Cada bloque se filtra y se escribe en un QAudioSink que vive en
un hilo aparte, para que la música no se corte aunque la interfaz esté ocupada.
"""
import time

import numpy as np
from PySide6.QtCore import QCoreApplication, QObject, QThread, QTimer, Qt, Signal, Slot
from PySide6.QtMultimedia import QAudioBufferOutput, QAudioDevice, QAudioFormat, QAudioSink, QMediaPlayer

from equalizer import EqualizerFilter
from levels import LevelMeter

CHANNELS = 2
SINK_BUFFER_US = 200_000    # búfer del dispositivo
PRIME_S = 0.15              # audio acumulado antes de arrancar (margen contra cortes)
SEEK_TOLERANCE_US = 1_000_000
MAX_STALE_BLOCKS = 8        # tras buscar, bloques viejos que se descartan como mucho


def _float_format(rate: int) -> QAudioFormat:
    fmt = QAudioFormat()
    fmt.setSampleRate(rate)
    fmt.setChannelCount(CHANNELS)
    fmt.setSampleFormat(QAudioFormat.SampleFormat.Float)
    return fmt


class _AudioWorker(QObject):
    """Vive en el hilo de audio: filtra cada bloque y lo escribe en el QAudioSink."""

    def __init__(self, eq_filter: EqualizerFilter, meter: LevelMeter):
        super().__init__()
        self._filter = eq_filter
        self._meter = meter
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
        self._bytes_per_s = fmt.bytesForDuration(1_000_000)
        self._frame_bytes = fmt.bytesPerFrame()
        self._pending.clear()
        self._intro = self._splice_us = None
        self._sink = QAudioSink(device, fmt, self)
        self._sink.setBufferSize(fmt.bytesForDuration(SINK_BUFFER_US))
        self._sink.setVolume(self._volume)
        self._start()
        if self._timer is None:
            self._timer = QTimer(self, interval=10)
            self._timer.timeout.connect(self._drain)
            self._timer.start()

    def _start(self):
        self._io = self._sink.start()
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
            if self._intro is not None:
                self._splice()
            self._priming = False
            self._drain()
            return
        if self._expect_us is not None:
            if abs(start_us - self._expect_us) > SEEK_TOLERANCE_US and self._stale < MAX_STALE_BLOCKS:
                self._stale += 1  # bloque de antes de buscar que llegó tarde
                return
            self._expect_us = None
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

    def _splice(self):
        """Termina la canción actual: suena el resto de la intro y la siguiente sigue desde su final."""
        rest = self._intro[self._intro_used:]
        self._splice_us = len(self._intro) * 1e6 / self._rate
        self._intro = None
        if len(rest):
            self._write(rest)

    def _write(self, samples):
        out = self._filter.process(samples)
        if self._meter.wants_audio():
            self._meter.feed(out, self._rate, time.monotonic() + self._buffered_s())
        np.clip(out, -1.0, 1.0, out=out)
        data = (out * 32767).astype(np.int16) if self._int16 else out
        self._pending += data.tobytes()
        self._drain()

    def _drain(self):
        if self._sink is None:
            return
        if self._priming and len(self._pending) < PRIME_S * self._bytes_per_s:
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

    @Slot(object)
    def flush(self, expect_us):
        """Descarta lo que aún no sonó (al buscar o cambiar de canción)."""
        self._pending.clear()
        self._filter.reset()
        self._expect_us, self._stale = expect_us, 0
        self._intro = self._splice_us = None
        if self._sink is not None:
            self._sink.stop()
            self._start()
        self.latency = 0.0

    @Slot(object, object, object)
    def arm(self, intro, fade_start_us, end_us):
        self._intro, self._intro_used = intro, 0
        self._fade = (fade_start_us, max(end_us, fade_start_us + 1))
        self._splice_us = None

    @Slot(bool)
    def set_paused(self, paused: bool):
        self._paused = paused
        if self._sink is not None:
            if paused:
                self._sink.suspend()
            else:
                self._sink.resume()

    @Slot(float)
    def set_volume(self, volume: float):
        self._volume = volume
        if self._sink is not None:
            self._sink.setVolume(volume)


class AudioEngine(QObject):
    """Lo que `Player` usa para sonar: dispositivo, volumen, pausa y vaciado del búfer."""

    volumeChanged = Signal()
    deviceChanged = Signal()
    # Hacia el hilo de audio (en cola)
    _open = Signal(object, int)
    _push = Signal(object, object)
    _flush = Signal(object)
    _arm = Signal(object, object, object)
    _paused = Signal(bool)
    _volume_out = Signal(float)
    _close = Signal()

    def __init__(self, media: QMediaPlayer, eq_filter: EqualizerFilter, meter: LevelMeter, parent=None):
        super().__init__(parent)
        self._media = media
        self._device = QAudioDevice()
        self._rate = 0
        self._buffer_output = None
        self._volume = 1.0
        self._muted = False
        self._gains = np.ones(CHANNELS, np.float32)  # ReplayGain × balance, por canal

        self._thread = QThread(self)
        self._thread.setObjectName("audio")
        self._worker = _AudioWorker(eq_filter, meter)
        self._worker.moveToThread(self._thread)
        self._open.connect(self._worker.open)
        self._push.connect(self._worker.push)
        self._flush.connect(self._worker.flush)
        self._arm.connect(self._worker.arm)
        self._paused.connect(self._worker.set_paused)
        self._volume_out.connect(self._worker.set_volume)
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

    def rate(self) -> int:
        return self._rate

    def set_device(self, device: QAudioDevice):
        self._device = device
        rate = device.preferredFormat().sampleRate() if not device.isNull() else 0
        rate = rate or 48000
        if rate != self._rate:
            # Qt convierte el audio decodificado a la frecuencia del dispositivo
            self._rate = rate
            old, self._buffer_output = self._buffer_output, QAudioBufferOutput(_float_format(rate), self)
            self._buffer_output.audioBufferReceived.connect(self._on_buffer, Qt.ConnectionType.DirectConnection)
            self._media.setAudioBufferOutput(self._buffer_output)
            if old is not None:
                old.deleteLater()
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

    def latency_ms(self) -> int:
        """Cuánto va por delante QMediaPlayer de lo que de verdad se oye."""
        return int(self._worker.latency * 1000)

    @Slot()
    def shutdown(self):
        if self._thread.isRunning():
            self._close.emit()
            self._thread.quit()
            self._thread.wait()
