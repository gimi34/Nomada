"""Decodificar fuera de Qt, cuando la plataforma lo hace por su cuenta.

En el escritorio, `loudness` y `automix` decodifican con QAudioDecoder en un proceso hijo: su `start()`
retiene el GIL hasta 100 ms por canción y en un hilo cortaría el audio. En Android no hay procesos hijo
(el Python del APK no trae `multiprocessing`): `android_platform` pone aquí un `backend` que decodifica
en Java (MediaCodec, sin el GIL), y el análisis con numpy, que suelta el GIL a menudo, va en un hilo.
"""
import functools
import math

import numpy as np

TP_TAPS = 16  # coeficientes por fase del filtro de sobremuestreo del True Peak
CHANNELS = 2  # como audio_engine.CHANNELS (sin importarlo: no hace falta Qt Multimedia para esto)

# callable(ruta o URL) -> Stream. Lanza DecodeError si el archivo no se puede decodificar, y OSError si
# el decodificador no está disponible (todavía no arrancó): así no se da por malo un archivo que está bien.
backend = None


class DecodeError(Exception):
    """El archivo no se pudo decodificar (o se cortó a medias)."""


class Stream:
    """Lo que devuelve `backend`: `rate` y `channels` del original; al recorrerlo da bloques float32
    N×CHANNELS (el mono, duplicado; con más de dos canales, los dos primeros). `close()` lo corta."""
    rate: int
    channels: int

    def __iter__(self):
        raise NotImplementedError

    def close(self):
        pass


def available() -> bool:
    return backend is not None


def open_stream(path: str) -> Stream:
    return backend(path)


def stereo(block: np.ndarray) -> np.ndarray:
    """N×canales -> N×2, como lo entrega QAudioDecoder pidiéndole estéreo."""
    channels = block.shape[1]
    if channels == CHANNELS:
        return block
    if channels == 1:
        return np.repeat(block, CHANNELS, axis=1)
    return block[:, :CHANNELS]


def fast_len(n: int) -> int:
    """El menor tamaño >= n sin más factores que 2, 3 y 5: la FFT de numpy va mucho más rápida."""
    best = 1 << max(0, (n - 1).bit_length())
    p5 = 1
    while p5 < best:
        p35 = p5
        while p35 < best:
            p = p35
            while p < n:
                p *= 2
            best = min(best, p)
            p35 *= 3
        p5 *= 5
    return best


@functools.cache
def oversampler(rate: int) -> np.ndarray | None:
    """Filtro de interpolación del True Peak a `rate` (BS.1770-4: hasta 192 kHz o más): matriz
    (coeficientes × puntos intermedios) que, multiplicada por una ventana de la señal, da los puntos que
    hay entre dos muestras. Solo los intermedios: la sinc es de longitud impar, centrada en una muestra,
    y su fase 0 sería la propia muestra (ya está en el pico de muestra). None a 192 kHz o más.

    Sinc con ventana de Kaiser. A 48 kHz (×4) nunca lee de más, y de menos como mucho ~0,3 dB: un tono de
    16 kHz tiene 12 puntos por ciclo y su pico puede caer entre dos (lo propio de ×4, dentro de la norma)."""
    factor = 4 if rate < 96000 else 2 if rate < 192000 else 1
    if factor == 1:
        return None
    m = np.arange(-factor * TP_TAPS // 2, factor * TP_TAPS // 2 + 1)
    h = np.sinc(m / factor) * np.kaiser(len(m), 6.0)
    phases = np.array([h[p::factor][:TP_TAPS] for p in range(1, factor)])
    phases /= phases.sum(axis=1, keepdims=True)  # cada fase deja pasar la continua tal cual
    return np.ascontiguousarray(phases[:, ::-1].T, dtype=np.float32)


def resample(x: np.ndarray, src: int, dst: int) -> np.ndarray:
    """Cambia la frecuencia de muestreo de `x` (N×canales, float32) por FFT: sin aliasing ni pérdida de agudos.

    Pensado para trozos de un minuto o dos (la mezcla al ritmo); los bordes pueden sonar algo distintos
    durante unos milisegundos, y ahí no se mezcla nada."""
    if src == dst or len(x) == 0:
        return x
    n = len(x)
    m = round(n * dst / src)
    # Con ceros detrás hasta un tamaño rápido (el silencio se recorta al final) y que dé un número exacto
    # de muestras a la nueva frecuencia: redondearlo desplazaría el final una fracción de muestra
    g = math.gcd(src, dst)
    q, r = src // g, dst // g        # 44100 -> 48000: 147 -> 160
    blocks = fast_len(-(-n // q))
    size, out_size = blocks * q, blocks * r
    y = np.empty((m, x.shape[1]), np.float32)
    for c in range(x.shape[1]):  # canal por canal: la mitad de memoria a la vez
        spectrum = np.fft.rfft(x[:, c], size)
        bins = out_size // 2 + 1
        if len(spectrum) >= bins:
            spectrum = spectrum[:bins]
        else:
            spectrum = np.pad(spectrum, (0, bins - len(spectrum)))
        y[:, c] = np.fft.irfft(spectrum, out_size)[:m] * (out_size / size)
    return y
