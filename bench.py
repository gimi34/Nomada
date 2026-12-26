"""Mide las rutas calientes de Nómada con tu biblioteca real (lee la lista guardada).

Uso:  .venv/Scripts/python.exe bench.py
Compara los números con los presupuestos de CLAUDE.md antes y después de un cambio.
"""
import json
import os
import statistics
import sys
import tempfile
import time

from PySide6.QtGui import QGuiApplication
import numpy as np

QGuiApplication.setOrganizationName("Nomada")
QGuiApplication.setApplicationName("Nomada")
app = QGuiApplication(sys.argv)

from albums import AlbumModel  # noqa: E402
from covers import CoverProvider  # noqa: E402
from equalizer import EqualizerFilter, preset_gains  # noqa: E402
from limiter import LimiterFilter  # noqa: E402
from levels import LevelMeter  # noqa: E402
from spectrum import Spectrum  # noqa: E402
from metadata import read_track  # noqa: E402
from profiles import profile_settings  # noqa: E402
from playlist import PlaylistModel  # noqa: E402
from search import SearchFilterModel  # noqa: E402
from tag_cache import TagCache  # noqa: E402


def timed(fn, repeat=5):
    """Mediana en milisegundos de `repeat` ejecuciones."""
    samples = []
    for _ in range(repeat):
        t = time.perf_counter()
        fn()
        samples.append((time.perf_counter() - t) * 1000)
    return statistics.median(samples)


paths = [p for p in json.loads(profile_settings().value("playlist", "[]", type=str)) if os.path.isfile(p)]
if not paths:
    sys.exit("No hay canciones en la lista guardada del perfil activo: abre Nómada y agrega música primero.")
covers = CoverProvider()

tracks = [read_track(p) for p in paths]  # calienta la caché de disco
results = {"canciones": len(paths)}
results["leer etiquetas sin caché"] = timed(lambda: [read_track(p) for p in paths], 3)
with tempfile.TemporaryDirectory() as tmp:
    TagCache(tmp).save()  # carpeta vacía
    first = TagCache(tmp)
    [first.read(p) for p in paths]
    first.save()
    def cached():
        c = TagCache(tmp)
        [c.read(p) for p in paths]
    results["leer etiquetas con caché (arranque)"] = timed(cached, 5)

model = PlaylistModel(covers)
model.append(tracks)
albums = AlbumModel(model, covers)
results["reconstruir álbumes"] = timed(albums.rebuild)

# Lo que cuesta cada fila nueva al desplazar Canciones (hilo del proveedor, compite por el GIL con la interfaz)
from PySide6.QtCore import QSize  # noqa: E402
row_covers = [covers.url_for(t).removeprefix("image://cover/") for t in tracks if t.has_cover][::max(1, len(tracks) // 60)][:60]
results["carátula de una fila (105 px)"] = timed(
    lambda: [covers.requestImage(k, None, QSize(105, 105)) for k in row_covers], 3) / max(1, len(row_covers))

songs = SearchFilterModel(model)
def type_query():
    for i in range(1, 6):  # simula teclear "alvar" letra por letra
        songs.filterText = "alvaro"[:i]
        songs.rowCount()  # Qt filtra al pedir las filas, como hace la vista
    songs.filterText = ""
    songs.rowCount()
results["buscador, por tecla"] = timed(type_query) / 6

# Bloque típico de Qt: 4608 frames estéreo, ~96 ms a 48 kHz
block = (np.random.default_rng(0).standard_normal((4608, 2)) * 0.1).astype(np.float32)
meter = LevelMeter()
results["medidor, por bloque de audio (~96 ms)"] = timed(lambda: meter.feed(block, 48000, 0.0), 20)

spectrum = Spectrum()
results["espectro, por bloque de audio (~96 ms)"] = timed(lambda: spectrum.feed(block, 48000, 0.0), 50)
spectrum._active = True
spectrum.feed(block, 48000, 0.0)
results["espectro, por fotograma (_tick)"] = timed(lambda: (spectrum._tick(), spectrum.levels, spectrum.peaks), 50)

eq = EqualizerFilter()
eq.configure(True, -4.0, preset_gains("Rock"))
eq.process(block.copy())  # primer bloque: fundido desde el paso directo
results["ecualizador, por bloque de audio (~96 ms)"] = timed(lambda: eq.process(block.copy()), 50)

limiter = LimiterFilter()
limiter.configure(True, -0.3, 0.0, 200.0)
results["limitador, por bloque de audio (~96 ms)"] = timed(lambda: limiter.process(block * 8), 50)

for name, value in results.items():
    print(f"{name:40} {value:9.1f}" + ("" if name == "canciones" else " ms"))
