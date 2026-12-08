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

print("ok")
