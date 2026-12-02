"""Autoprueba de biblioteca, cola, estadísticas (con su reparto por artista) y color de portada.
Uso: .venv/Scripts/python.exe test_library.py   (no toca los ajustes ni la biblioteca reales)"""
import os
import tempfile

from PySide6.QtCore import QCoreApplication, QSettings
from PySide6.QtGui import QColor, QImage

QCoreApplication.setOrganizationName("NomadaTest")
QCoreApplication.setApplicationName("Nomada")
app = QCoreApplication([])
QSettings().clear()

from dynamic_color import accent_from_image  # noqa: E402
from library import top_folders  # noqa: E402
from metadata import Track  # noqa: E402
from stats import ListeningStats, split_artists  # noqa: E402
from up_next import UpNext  # noqa: E402

# ------------------------------------------------------------------ artistas
assert split_artists("Alvaro Diaz, Mora") == ["Alvaro Diaz", "Mora"]
assert split_artists("Joey Valence & Brae") == ["Joey Valence & Brae"]  # "&" no separa
assert split_artists("Ysy A feat. Duki") == ["Ysy A", "Duki"]

# ------------------------------------------------------------------ carpetas
root = os.path.abspath("C:/musica")
assert top_folders([f"{root}/a.mp3", f"{root}/sub/b.mp3", "D:/otra/c.flac"]) == [root, os.path.abspath("D:/otra")]
assert top_folders([f"{root}2/x.mp3", f"{root}/y.mp3"]) == [root, root + "2"]  # "musica2" no está dentro de "musica"


# ---------------------------------------------------------------------- cola
class _FakeModel:
    def __len__(self):
        return 10


up = UpNext(_FakeModel())
up.set_rows([2, 5, 8])
up.removed([5])            # se quitó la fila 5 de la lista
assert up.rows() == [2, 7], up.rows()
up.removed([0, 1])
assert up.rows() == [0, 5], up.rows()
up.playNext(9)
assert up.peek() == 9

# ------------------------------------------------------------- estadísticas
song = Track("x.flac", "Canción", "A, B", "Disco", "A", "2024", 1, 1, 200_000, False)
short = Track("y.flac", "Corta", "C", "", "C", "", 1, 1, 40_000, False)
with tempfile.TemporaryDirectory() as tmp:
    st = ListeningStats(os.path.join(tmp, "s.sqlite"))
    for track, listened in ((song, 29.0), (song, 31.0), (short, 20.0), (short, 19.0)):
        st._track, st._listened, st._started_at = track, listened, 0
        st.finish()
    s = st.summary(0)
    # cuenta con 30 s, o con la mitad si la canción es más corta: 31 s y 20 s sí; 29 s y 19 s no
    assert s["plays"] == 2, s["plays"]
    assert {a["name"] for a in s["topArtists"]} == {"A", "B", "C"}  # la colaboración suma a los dos
    QSettings().setValue("listeningStats", False)
    st._track, st._listened = song, 100.0
    st.finish()
    assert st.summary(0)["plays"] == 2  # desactivadas: no se guarda
    st.close()

# ----------------------------------------------------- playlists y favoritas
from favorites import Favorites  # noqa: E402
from playlists import FAVORITES_KEY, Playlists  # noqa: E402


from PySide6.QtCore import QObject, Signal  # noqa: E402


class _Model(QObject):
    """Lo mínimo de PlaylistModel que usa Playlists."""
    countChanged = Signal()

    def __init__(self, paths):
        super().__init__()
        self._paths = paths

    def paths(self):
        return list(self._paths)

    def at(self, i):
        return Track(self._paths[i], self._paths[i], "Artista", "", "", "", 0, 0, 1000, False)

    def cover_url(self, track):
        return ""


lib = _Model(["a.mp3", "b.mp3", "c.mp3"])
fav = Favorites()
fav.toggle("a.mp3")
fav.toggle("c.mp3")
assert fav.paths() == ["c.mp3", "a.mp3"]  # la última marcada, primero
with tempfile.TemporaryDirectory() as tmp:
    pls = Playlists(lib, fav, tmp)
    assert pls.indices(FAVORITES_KEY) == [2, 0]
    key = pls.create("  Viaje ")
    for p in ("b.mp3", "a.mp3", "b.mp3", "fuera.mp3"):  # repetida y una que no está en la biblioteca
        pls.addTrack(key, p)
    assert pls.indices(key) == [1, 0], pls.indices(key)
    pls.moveTrack(key, "a.mp3", -1)
    assert pls.indices(key) == [0, 1]
    # Imagen propia: se recorta a cuadrado y se copia a la carpeta de datos
    src = os.path.join(tmp, "foto.png")
    big = QImage(1200, 800, QImage.Format.Format_RGB32)
    big.fill(QColor("#336699"))
    big.save(src)
    assert pls.setImage(key, src)
    info = pls.info(key)
    saved = QImage(info["image"].replace("file:///", ""))
    assert (saved.width(), saved.height()) == (600, 600) and info["name"] == "Viaje", info
    assert not pls.setImage(key, os.path.join(tmp, "no-existe.png"))
    from PySide6.QtCore import QUrl  # noqa: E402
    assert pls.setImage(key, QUrl.fromLocalFile(src).toString())  # como la entrega el selector de archivos
    info = pls.info(key)
    # Se guarda y se vuelve a leer igual
    again = Playlists(lib, fav, tmp)
    assert again.indices(key) == [0, 1] and again.info(key)["image"] == info["image"]
    old_image = info["image"].replace("file:///", "")
    pls.remove(key)
    assert pls.info(key) == {} and not os.path.exists(old_image)  # la imagen copiada también se borra
    assert [i["key"] for i in pls.items] == [FAVORITES_KEY]

# ------------------------------------------------------------ caché de etiquetas
from tag_cache import TagCache  # noqa: E402

with tempfile.TemporaryDirectory() as tmp:
    song_path = os.path.join(tmp, "Mi canción.flac")
    open(song_path, "wb").write(b"no es audio")
    c = TagCache(tmp)
    t1 = c.read(song_path)
    assert c.read(os.path.join(tmp, "no-existe.flac")) is None and c.read(tmp) is None  # ni falta ni carpeta
    c.save()
    c2 = TagCache(tmp)
    c2._old[song_path][2] = "de la caché"  # para distinguir si la usa o vuelve a leer el archivo
    assert c2.read(song_path).title == "de la caché"
    st = os.stat(song_path)
    os.utime(song_path, ns=(st.st_atime_ns, st.st_mtime_ns + 10**9))  # archivo editado: se vuelve a leer
    assert c2.read(song_path) == t1 and t1.title == "Mi canción"
    c2.save()
    os.remove(song_path)
    c3 = TagCache(tmp)
    assert c3.read(song_path) is None
    c3.save()
    assert TagCache(tmp)._old == {}  # la borrada sale de la caché

    # Volumen analizado: se guarda junto a las etiquetas y vale mientras el archivo no cambie
    open(song_path, "wb").write(b"otra vez")
    c = TagCache(tmp)
    c.read(song_path)
    st = os.stat(song_path)
    c.set_gain(song_path, st.st_mtime_ns, st.st_size, -6.5)
    c.save()
    c = TagCache(tmp)
    c.read(song_path)
    assert c.gain(song_path) == -6.5
    os.utime(song_path, ns=(st.st_atime_ns, st.st_mtime_ns + 10**9))
    c = TagCache(tmp)
    c.read(song_path)
    assert c.gain(song_path) is None  # archivo editado: hay que volver a analizarlo

# ------------------------------------------------------------ color portada
img = QImage(32, 32, QImage.Format.Format_RGB32)
img.fill(QColor("#1040c0"))
color = QColor(accent_from_image(img))
assert abs(color.hslHue() - QColor("#1040c0").hslHue()) <= 3 and color.lightness() > 140, color.name()
img.fill(QColor("#808080"))
assert accent_from_image(img) == ""  # gris: se usa el acento por defecto

QSettings().clear()
print("ok")
