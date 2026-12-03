"""Ritmo de un trozo de canción: pulsos, compases y volumen a lo largo del tiempo (solo numpy).

Detección de ataques por flujo espectral, tempo por autocorrelación y, con él, la rejilla regular de
pulsos (periodo y fase) que mejor cae sobre los ataques. Se comprueba por ventanas: si el tempo se mueve
(batería en vivo), la rejilla se ajusta solo cerca de la zona que se va a mezclar.
"""
from dataclasses import dataclass

import numpy as np
from numpy.lib.stride_tricks import sliding_window_view

FPS = 100          # tramas por segundo de la envolvente de ataques
_BANDS = 32
_LOW_HZ = 160      # bombo y bajo: marcan el primer tiempo del compás
BPM_RANGE = (60, 190)
MIN_CONTRAST = 1.0  # ataque en la rejilla frente a la media: por debajo, la ventana no tiene ritmo claro
MAX_OFFSET = 0.03   # separación máxima (s) entre la rejilla y los ataques de una ventana


@dataclass
class Grid:
    """Rejilla regular de pulsos: el pulso `k` cae en `start + k * period` segundos."""
    start: float
    period: float
    downbeat: int      # pulso (módulo 4) que abre el compás
    error: float       # cuánto se separan de la rejilla los ataques de cada ventana, en segundos

    def time(self, beat: float) -> float:
        return self.start + beat * self.period

    def beat(self, seconds: float) -> float:
        return (seconds - self.start) / self.period


def onsets(mono: np.ndarray, rate: int):
    """(ataques, ataques graves, espectro por bandas) a FPS tramas por segundo."""
    hop, size = rate // FPS, 4096 if rate > 32000 else 2048
    padded = np.pad(mono.astype(np.float32), (size // 2, size // 2))
    frames = sliding_window_view(padded, size)[::hop]  # las frecuencias usuales (44100, 48000…) dan hop exacto
    edges = np.geomspace(40, min(12000, rate / 2), _BANDS + 1)
    bins = np.unique(np.maximum(1, np.round(edges * size / rate)).astype(int))
    window = np.hanning(size).astype(np.float32)
    bands = np.concatenate([
        np.add.reduceat(np.abs(np.fft.rfft(part * window, axis=1)), bins, axis=1)[:, :-1]
        for part in (frames[i:i + 512] for i in range(0, len(frames), 512))])
    level = np.log1p(bands / (np.percentile(bands, 90) + 1e-9) * 20)
    flux = np.maximum(0.0, np.diff(level, axis=0, prepend=level[:1]))
    low = flux[:, bins[:-1] * rate / size < _LOW_HZ].sum(1)
    return _normalize(flux.sum(1)), _normalize(low), level


def _normalize(env: np.ndarray) -> np.ndarray:
    """Quita la media local (1 s) y deja la envolvente con desviación 1."""
    env = np.maximum(0.0, env - np.convolve(env, np.ones(FPS) / FPS, "same"))
    return env / (env.std() + 1e-9)


def tempo(env: np.ndarray) -> float:
    """Periodo del pulso en segundos, por autocorrelación con preferencia por ~115 BPM."""
    n = len(env)
    spectrum = np.fft.rfft(env - env.mean(), 2 * n)
    ac = np.fft.irfft(np.abs(spectrum) ** 2)[:n] / np.arange(n, 0, -1)
    lags = np.arange(60 * FPS / BPM_RANGE[1], 60 * FPS / BPM_RANGE[0], 0.1)
    at = np.arange(n)
    # Los múltiplos del periodo también deben coincidir: el compás entero afina mucho más que un pulso
    score = sum(np.interp(lags * m, at, ac) * w for m, w in ((1, 1.0), (2, 0.8), (4, 0.8), (8, 0.5)))
    prior = np.exp(-0.5 * (np.log2(60 * FPS / lags / 115) / 0.7) ** 2)
    return float(lags[np.argmax(np.maximum(score, 0) * prior)]) / FPS


def _fold(env: np.ndarray, start: float, end: float, periods: np.ndarray) -> np.ndarray:
    """Ataque medio sobre la rejilla para cada (periodo, fase de 0 a 1 en 64 pasos)."""
    t = np.arange(max(0, int(start * FPS)), min(len(env), int(end * FPS)))
    out = np.empty((len(periods), 64))
    for i, period in enumerate(periods):
        phase = ((t / FPS / period) % 1.0 * 64)
        lo = phase.astype(int)
        frac = phase - lo
        total = np.bincount(lo, env[t] * (1 - frac), 64) + np.bincount((lo + 1) % 64, env[t] * frac, 64)
        count = np.bincount(lo, 1 - frac, 64) + np.bincount((lo + 1) % 64, frac, 64)
        out[i] = total / np.maximum(count, 1e-9)
    return (np.roll(out, 1, 1) + 2 * out + np.roll(out, -1, 1)) / 4


def _peak(row: np.ndarray) -> tuple[float, float]:
    """(fase del máximo, con parábola; contraste: cuánto destaca sobre el resto)."""
    i = int(np.argmax(row))
    a, b, c = row[i - 1], row[i], row[(i + 1) % 64]
    frac = 0.5 * (a - c) / (a - 2 * b + c - 1e-12)
    return (i + frac) / 64 % 1.0, float((b - row.mean()) / (row.mean() + 1e-9))


def _fit(env, start, end, period, spread):
    periods = period * (1 + np.linspace(-spread, spread, 161))
    table = _fold(env, start, end, periods)
    best = int(np.argmax(table.max(1)))
    return float(periods[best]), _peak(table[best])[0]


def find_grid(mono: np.ndarray, rate: int, focus: tuple[float, float]) -> Grid | None:
    """Pulsos del trozo `mono`, pensados para mezclar en la zona `focus` (segundos). None si no son claros."""
    env, low, level = onsets(mono, rate)
    beat = env + 0.8 * low
    total = len(env) / FPS
    if total < 12:
        return None
    period, phase = _fit(beat, 0, total, tempo(beat), 0.012)
    found = _check(beat, 0, total, period, phase)
    if found is None:  # el tempo se mueve: solo cuenta lo que pasa cerca de la mezcla
        middle = (focus[0] + focus[1]) / 2
        start = min(max(0.0, middle - 12), max(0.0, total - 24))
        period, phase = _fit(beat, start, start + 24, period, 0.03)
        found = _check(beat, start, start + 24, period, phase, span=8.0)
        if found is None:
            return None
    else:
        start = 0.0
    end = total if start == 0.0 else start + 24
    origin = phase * period
    # La ventana del análisis ve el ataque antes de que ocurra: ~1/4 de su longitud
    delay = 0.265 * (4096 if rate > 32000 else 2048) / rate
    return Grid(origin + delay, period, _downbeat(origin, period, low, level, start, end), found)


def _check(env, start, end, period, phase, span: float = 12.0) -> float | None:
    """Error de la rejilla ventana a ventana (None si alguna con ritmo claro se sale de ella)."""
    if _peak(_fold(env, start, end, np.array([period]))[0])[1] < MIN_CONTRAST:
        return None
    offsets, strong = [], 0
    n = max(2, int((end - start) // span))
    for i in range(n):
        a = start + (end - start) * i / n
        at, contrast = _peak(_fold(env, a, a + (end - start) / n, np.array([period]))[0])
        if contrast > MIN_CONTRAST:
            strong += 1
            offsets.append(((at - phase + 0.5) % 1.0 - 0.5) * period)
    if strong < max(2, n // 3):
        return None
    offsets = np.abs(offsets)
    return float(np.mean(offsets)) if np.sort(offsets)[int(0.8 * (len(offsets) - 1))] < MAX_OFFSET else None


def _downbeat(origin, period, low, level, start, end) -> int:
    """Primer tiempo del compás: donde pega el bombo y cambia la armonía."""
    ks = np.arange(np.ceil((max(start, 0) - origin) / period), (end - origin) // period).astype(int)
    at = np.round((origin + ks * period) * FPS).astype(int)
    width = max(2, round(period * FPS * 0.8))
    ok = (at >= 2) & (at + width < len(low))
    ks, at = ks[ok], at[ok]
    if len(ks) < 8:
        return 0
    kick = np.array([low[a - 2:a + 3].max() for a in at])
    chord = np.array([level[a:a + width].mean(0) for a in at])
    change = np.concatenate([[0.0], np.abs(np.diff(chord, axis=0)).sum(1)])
    total = kick / (kick.std() + 1e-9) + change / (change.std() + 1e-9)
    return int(np.argmax([total[ks % 4 == phase].mean() for phase in range(4)]))


def loudness(mono: np.ndarray, rate: int) -> np.ndarray:
    """Volumen en dB cada 100 ms (ventana de 400 ms)."""
    seg = rate // 10
    n = len(mono) // seg
    energy = (mono[:n * seg].reshape(n, seg) ** 2).mean(1)
    return 10 * np.log10(np.convolve(energy, np.ones(4) / 4, "same") + 1e-10)
