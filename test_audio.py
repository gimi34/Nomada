"""Autoprueba de ReplayGain y del empalme del crossfade. Uso: .venv/Scripts/python.exe test_audio.py"""
from types import SimpleNamespace

import numpy as np

from audio_engine import _AudioWorker
from equalizer import EqualizerFilter
from levels import LevelMeter
from metadata import replaygain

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
print("ok")
