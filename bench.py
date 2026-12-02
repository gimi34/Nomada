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

from PySide6.QtCore import QSettings
from PySide6.QtGui import QGuiApplication
import numpy as np

QGuiApplication.setOrganizationName("Nomada")
QGuiApplication.setApplicationName("Nomada")
app = QGuiApplication(sys.argv)

from albums import AlbumModel  # noqa: E402
from covers import CoverProvider  # noqa: E402
from equalizer import EqualizerFilter, preset_gains  # noqa: E402
from levels import LevelMeter  # noqa: E402
from metadata import read_track  # noqa: E402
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


paths = [p for p in json.loads(QSettings().value("playlist", "[]", type=str)) if os.path.isfile(p)]
if not paths:
    sys.exit("No hay canciones en la lista guardada: abre Nómada y agrega música primero.")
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

eq = EqualizerFilter()
eq.configure(True, -4.0, preset_gains("Rock"))
eq.process(block.copy())  # primer bloque: fundido desde el paso directo
results["ecualizador, por bloque de audio (~96 ms)"] = timed(lambda: eq.process(block.copy()), 50)

for name, value in results.items():
    print(f"{name:40} {value:9.1f}" + ("" if name == "canciones" else " ms"))
