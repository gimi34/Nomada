"""Cambio de velocidad sin cambiar el tono (WSOLA), bloque a bloque, para los perfiles de tipo Podcast.

Con otra velocidad, QMediaPlayer entrega el audio tal cual, pero más deprisa (a 2x, dos segundos de
audio por segundo). Aquí se comprime (o se alarga) en el tiempo: ventanas de 40 ms con solape del 50 %,
cada una tomada `speed` veces más adelante en la entrada que en la salida y desplazada (hasta ±10 ms)
a donde mejor encaja con la anterior, para que la voz no suene entrecortada ni metálica.
"""
import numpy as np

WINDOW_S = 0.04
SEEK_S = 0.010
DECIMATE = 4  # el mejor encaje se busca con 1 de cada 4 muestras (sobra para la voz y es 16 veces más barato)


class Tempo:
    def __init__(self):
        self.speed = 1.0
        self._rate = 0
        self.reset()

    def reset(self):
        """Olvida lo pendiente (al buscar, cambiar de canción o de velocidad)."""
        self._buf = np.zeros((0, 2), np.float32)
        self._pos = 0.0    # dónde se toma la siguiente ventana en `_buf`, antes de desplazarla
        self._prev = None  # inicio en `_buf` de la ventana anterior (None: aún no hay)
        self._tail = None  # segunda mitad de la anterior, ya con su ventana: se suma a la siguiente

    def _setup(self, rate: int):
        self._rate = rate
        n = int(WINDOW_S * rate) // 2 * 2
        self._n, self._hop = n, n // 2
        self._seek = int(SEEK_S * rate)
        # Hann periódica: dos medias ventanas solapadas suman exactamente 1
        self._win = (0.5 - 0.5 * np.cos(2 * np.pi * np.arange(n) / n)).astype(np.float32)[:, None]

    def _best(self, ref: np.ndarray, region: np.ndarray) -> int:
        """Desplazamiento dentro de `region` donde mejor encaja `ref` (correlación normalizada)."""
        r = ref.sum(axis=1)[::DECIMATE]
        g = region.sum(axis=1)[::DECIMATE]
        corr = np.correlate(g, r, "valid")
        energy = np.cumsum(np.concatenate([[0.0], g.astype(np.float64) ** 2]))
        e = energy[len(r):len(r) + len(corr)] - energy[:len(corr)]
        return int(np.argmax(corr / np.sqrt(e + 1e-9))) * DECIMATE

    def process(self, samples: np.ndarray, rate: int) -> np.ndarray:
        """Bloque de entrada (frames × 2) -> lo que debe sonar a la velocidad actual (puede estar vacío)."""
        if rate != self._rate:
            self._setup(rate)
            self.reset()
        self._buf = np.concatenate([self._buf, samples.astype(np.float32, copy=False)])
        n, hop, seek = self._n, self._hop, self._seek
        out = []
        while True:
            p = int(round(self._pos))
            if self._prev is None:
                if p + n > len(self._buf):
                    break
                start = p
                out.append(self._buf[start:start + hop])  # la primera mitad, tal cual
            else:
                lo, hi = max(0, p - seek), p + seek
                if max(hi, self._prev + hop) + n > len(self._buf):
                    break
                ref = self._buf[self._prev + hop:self._prev + hop + n]  # cómo seguiría la anterior
                start = lo + self._best(ref, self._buf[lo:hi + n])
                out.append(self._tail + self._buf[start:start + hop] * self._win[:hop])
            self._tail = self._buf[start + hop:start + n] * self._win[hop:]
            self._prev = start
            self._pos += hop * self.speed
        # Descartar lo que ya no se va a leer
        drop = max(0, min(int(self._pos) - seek, self._prev if self._prev is not None else int(self._pos)))
        if drop:
            self._buf = self._buf[drop:]
            self._pos -= drop
            if self._prev is not None:
                self._prev -= drop
        return np.concatenate(out) if out else np.zeros((0, 2), np.float32)
