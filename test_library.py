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
from episodes import Episodes  # noqa: E402
from library import Library, top_folders  # noqa: E402
from metadata import Track  # noqa: E402
from profiles import NORMAL, PODCAST, active_id, migrate as migrate_profiles, profile_settings  # noqa: E402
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

# ------------------------------------------------------------------ perfiles
old = QSettings()  # ajustes de una versión sin perfiles
old.setValue("playlist", '["C:/musica/a.mp3"]')
old.setValue("eq/gains", "[1.0]")
old.setValue("theme", "forest")
old.setValue("volume", 0.5)
migrate_profiles()
assert active_id() == NORMAL
normal = profile_settings()
assert normal.value("playlist", type=str) == '["C:/musica/a.mp3"]', normal.value("playlist")
assert normal.value("eq/gains", type=str) == "[1.0]" and normal.value("theme", type=str) == "forest"
assert not normal.contains("volume")  # el volumen es común: no se copia
assert old.value("theme", type=str) == "forest"  # lo antiguo se queda (para versiones anteriores)
podcast = profile_settings(PODCAST)
assert podcast.value("type", type=str) == "podcast" and not podcast.contains("playlist")  # empieza vacío
normal.setValue("theme", "arctic")
migrate_profiles()  # ya migrado: no vuelve a copiar
assert profile_settings().value("theme", type=str) == "arctic"
# Cada perfil lee sus propias carpetas
podcast.setValue("folders", '["D:/podcasts"]')
old.setValue("profiles/active", PODCAST)
assert Library(lambda: []).folders == ["D:/podcasts"]
old.setValue("profiles/active", NORMAL)
assert Library(lambda: []).folders == []  # Normal no tenía carpetas guardadas
# Un escaneo que termina después de cambiar de perfil no añade nada
lib, got = Library(lambda: []), []
lib.found.connect(got.extend)
lib._on_done(lib._generation, ["nueva.mp3"], [], [])
lib.reload()
lib._on_done(lib._generation - 1, ["del-otro-perfil.mp3"], [], [])
assert got == ["nueva.mp3"], got

# Gestión: crear, duplicar, renombrar, restaurar, eliminar, exportar e importar
import json  # noqa: E402

from profiles import Profiles, apply_default, clean_settings, profile_ids  # noqa: E402


class _Stub:
    """Lo que Profiles usa de AppSettings, del reproductor y de su ecualizador."""

    def __init__(self):
        self.calls = []
        self.folders = ["C:/actual"]
        self.library, self.equalizer = self, self

    def __getattr__(self, name):  # save, reload, reload_profile, reload_playback…
        return lambda *a: self.calls.append(name)


stub = _Stub()
pm = Profiles(stub, stub)
with tempfile.TemporaryDirectory() as tmp:
    assert pm.createProfile("  ", "music", {}, "") == ""                     # sin nombre
    assert pm.createProfile("Otro", "radio", {}, "") == ""                   # tipo desconocido
    assert pm.createProfile("Otro", "music", {}, os.path.join(tmp, "x")) == ""  # carpeta que no existe
    assert pm.createProfile("normal", "music", {}, "") == ""                 # nombre repetido
    audio = pm.createProfile("  Audio   libros ", "podcast", {"speed": "1.5", "theme": "rojo-raro", "x": 1}, tmp)
    assert audio.startswith("p-") and profile_ids()[-1] == audio
    s = profile_settings(audio)
    assert s.value("name") == "Audio libros" and s.value("type") == "podcast"
    assert s.value("speed") == "1.5" and not s.contains("theme") and not s.contains("x")  # solo valores válidos
    assert json.loads(s.value("folders")) == [os.path.abspath(tmp)]
    assert json.loads(profile_settings(pm.createProfile("Aquí", "music", {}, "")).value("folders")) == ["C:/actual"]
    assert pm.freeName("Normal", "copia") == "Normal (copia)" and pm.freeName("Nuevo", "copia") == "Nuevo"
    # Duplicar = crear con los ajustes de otro; la biblioteca no se copia
    profile_settings(NORMAL).setValue("eq/gains", json.dumps([2.0] * 24))
    copy = pm.createProfile(pm.freeName("Normal", "copia"), "music", pm.settingsOf(NORMAL), "")
    assert profile_settings(copy).value("theme") == "arctic" and not profile_settings(copy).contains("playlist")
    assert json.loads(profile_settings(copy).value("eq/gains")) == [2.0] * 24
    assert pm.freeName("Normal", "copia") == "Normal (copia 2)"
    # Renombrar: también los de fábrica, nunca a un nombre ocupado
    assert pm.rename(PODCAST, "Charlas") and not pm.rename(PODCAST, "AUDIO LIBROS") and not pm.rename(PODCAST, " ")
    assert pm.rename(PODCAST, "charlas")  # el mismo perfil puede cambiar mayúsculas
    # Restaurar: ajustes a los de su tipo; conserva la biblioteca; los de fábrica recuperan su nombre
    profile_settings(PODCAST).setValue("folders", '["D:/podcasts"]')
    profile_settings(PODCAST).setValue("speed", "2")
    assert pm.restore(PODCAST)
    p = profile_settings(PODCAST)
    assert p.value("name") == "Podcast" and not p.contains("speed") and p.value("folders") == '["D:/podcasts"]'
    stub.calls.clear()
    assert pm.restore(NORMAL) and "reload_playback" in stub.calls  # el activo se aplica al momento
    assert not profile_settings(NORMAL).contains("theme")
    # Exportar e importar: sin rutas ni lista
    out = os.path.join(tmp, "perfil.json")
    assert pm.exportProfile(audio, out)
    data = json.load(open(out, encoding="utf-8"))
    assert data["name"] == "Audio libros" and data["type"] == "podcast" and data["settings"] == {"speed": "1.5"}
    assert "folders" not in json.dumps(data)
    got = pm.readProfileFile(out)
    assert got == {"name": "Audio libros", "type": "podcast", "settings": {"speed": "1.5"}}, got
    for content, error in (("{", "JSON"), ('{"format": "otro"}', "no es un perfil"),
                           ('{"format": "nomada-perfil", "version": 99, "type": "music"}', "más nueva"),
                           ('{"format": "nomada-perfil", "version": 1, "type": "x"}', "tipo")):
        with open(out, "w", encoding="utf-8") as f:
            f.write(content)
        assert error in pm.readProfileFile(out)["error"], content
    assert "error" in pm.readProfileFile(os.path.join(tmp, "no-existe.json"))
    assert clean_settings({"balance": 9, "repeat": "1", "eq/enabled": "true", "eq/gains": [99] * 24,
                           "eq/preamp": float("nan"), "lyricsSize": "enorme"}) == {
        "balance": 1.0, "repeat": 1, "eq/enabled": True, "eq/gains": json.dumps([12.0] * 24)}
    # Predeterminado al abrir
    pm.defaultProfile = audio
    assert pm.defaultProfile == audio
    apply_default()
    assert active_id() == audio
    # Eliminar: no los de fábrica; el activo pasa a Normal; deja de ser el predeterminado
    assert not pm.remove(NORMAL) and not pm.remove(PODCAST)
    stub.calls.clear()
    pm.remove(audio)  # switchTo(NORMAL) usa el reproductor de prueba
    assert active_id() == NORMAL and "reload_profile" in stub.calls
    assert audio not in profile_ids() and not profile_settings(audio).contains("name") and pm.defaultProfile == ""
    for pid in profile_ids():
        if pid not in (NORMAL, PODCAST):
            pm.remove(pid)
    assert profile_ids() == [NORMAL, PODCAST]
    old.setValue("profiles/default", "")


# ----------------------------------------------------------------- episodios
with tempfile.TemporaryDirectory() as tmp:
    ep = Episodes(tmp)
    ep.update("a.mp3", 30 * 60_000, 60 * 60_000)  # a la mitad
    assert ep.progress("a.mp3") == 0.5 and ep.resume_at("a.mp3") == 30 * 60_000 and not ep.listened("a.mp3")
    ep.update("b.mp3", 5_000, 60 * 60_000)        # apenas empezado: desde el principio
    assert ep.resume_at("b.mp3") == 0
    ep.update("a.mp3", 58 * 60_000, 60 * 60_000)  # pasado el 95 %: escuchado
    assert ep.listened("a.mp3") and ep.progress("a.mp3") == 0 and ep.resume_at("a.mp3") == 0
    ep.setListened("a.mp3", False)                # desmarcado: vuelve a empezar
    assert not ep.listened("a.mp3") and ep.resume_at("a.mp3") == 0
    ep.finished("c.mp3", 1000)
    assert ep.listened("c.mp3")
    ep.save()
    again = Episodes(tmp)                         # se guarda en disco
    assert again.listened("c.mp3") and again.progress("b.mp3") > 0 and not again.listened("x.mp3")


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
    # Sin artista (o «Artista desconocido» de versiones anteriores): no aparece como artista
    for artist in ("", "Artista desconocido"):
        st._track = Track(artist + ".mp3", "Nota de voz", artist, "", "", "", 0, 0, 60_000, False)
        st._listened, st._started_at = 40.0, 0
        st.finish()
    s = st.summary(0)
    assert {a["name"] for a in s["topArtists"]} == {"A", "B", "C"}, s["topArtists"]
    assert all(x["artist"] != "Artista desconocido" for x in s["topSongs"])
    QSettings().setValue("listeningStats", False)
    st._track, st._listened = song, 100.0
    st.finish()
    assert st.summary(0)["plays"] == 4  # desactivadas: no se guarda
    st.close()

# ------------------------------------------------------------------ álbumes
from albums import UNSORTED_KEY, AlbumModel  # noqa: E402
from metadata import read_track  # noqa: E402
from playlist import PlaylistModel  # noqa: E402


class _Covers:
    def url_for(self, _track):
        return ""


with tempfile.TemporaryDirectory() as tmp:
    sin_etiquetas = os.path.join(tmp, "grabacion 03.mp3")
    open(sin_etiquetas, "wb").close()
    bare = read_track(sin_etiquetas)
    assert bare.title == "grabacion 03" and bare.artist == ""  # el nombre del archivo; sin artista inventado
music = PlaylistModel(_Covers())
albums = AlbumModel(music, _Covers())
music.append([
    Track("C:/m/d/1.flac", "Uno", "A", "Disco", "", "2020", 1, 1, 1000, False),
    Track("C:/m/d/2.flac", "Dos", "B", "Disco", "", "2020", 2, 1, 1000, False),
    Track("C:/m/v/z.mp3", "Zeta", "", "", "", "", 0, 0, 1000, False),        # sin etiqueta de álbum
    Track("C:/m/v/a.mp3", "alfa", "X", "", "", "", 7, 0, 1000, False),       # ídem
    Track("C:/m/s/s.mp3", "Solo", "", "Sin nadie", "", "", 1, 1, 1000, False),
])
keys = [albums.info(albums.index(r).data(0x0100)).get("key") for r in range(albums.rowCount())]
assert keys[-1] == UNSORTED_KEY and len(keys) == 3, keys  # dos álbumes y «Sin clasificar» al final
assert not any(k.startswith("dir|") for k in keys)          # ya no hay álbumes por carpeta
assert albums.info(keys[0])["artist"] in ("Varios artistas", "") and albums.info(UNSORTED_KEY)["count"] == 2
assert albums.info([k for k in keys if k.startswith("sin nadie")][0])["artist"] == ""  # sin «Varios artistas»
assert [t["title"] for t in albums.tracks(UNSORTED_KEY)] == ["alfa", "Zeta"]  # por título
assert all(t["trackNo"] == 0 for t in albums.tracks(UNSORTED_KEY))
assert albums.indices(UNSORTED_KEY) == [3, 2]
albums.showUnsorted = False
assert albums.count == 2 and albums.indices(UNSORTED_KEY) == []

# ---------------------------------------------------------------- temporadas
from seasons import Seasons, episode_in, season_in  # noqa: E402

for name, season, episode in (
        ("DLC: La conquista del Perú | Toy Aburrido | EP.27 T3", 3, 27),
        ("Historias de Piratas: Awilda | EP.23", None, 23),
        ("La Conquista Pt.15 “La caída” | EP.20 T3", 3, 20),  # «Pt.15» no es ni temporada ni episodio
        ("Mi podcast S02E05 - invitado", 2, 5),
        ("Temporada 4 - Capítulo 12", 4, 12),
        ("Season 01 Episode 003", 1, 3),
        ("Los 3 cerditos #7", None, 7),                     # la «s» de «Los» no es una temporada
        ("TS Eliot T 2", None, None),                       # «T 2» suelto no basta
        ("Entrevista", None, None)):
    assert season_in(name) == season and episode_in(name) == episode, (name, season_in(name), episode_in(name))

pods = PlaylistModel(_Covers())
seasons_model = AlbumModel(pods, _Covers())
with tempfile.TemporaryDirectory() as tmp:
    marks = Seasons(tmp)
    root = "C:/pod"
    seasons_model.use_seasons(marks, lambda: [root])
    seasons_model.set_podcast(True)
    seasons_model.seasonsBy = "name"  # por lo que dice el nombre (lo de por defecto es por carpeta: más abajo)
    ep = lambda path: Track(path, os.path.splitext(os.path.basename(path))[0], "Autor", "", "", "", 0, 0, 1000, False)
    pods.append([ep(p) for p in (
        "C:/pod/DLC Perú EP.27 T3.mp3",
        "C:/pod/Conquista EP.20 T3.mp3",
        "C:/pod/Piratas EP.23.mp3",                 # sin temporada en el nombre
        "C:/pod/Temporada 1/Inicio EP.1.mp3",       # la subcarpeta manda sobre el nombre
        "C:/pod/Temporada 1/Otro T5 EP.2.mp3",
        "C:/pod/Especiales/Navidad.mp3")])          # subcarpeta sin número: su nombre
    keys = [seasons_model.data(seasons_model.index(r), 0x0100) for r in range(seasons_model.rowCount())]
    titles = [seasons_model.info(k)["title"] for k in keys]
    assert titles == ["Temporada 1", "Temporada 3", "Especiales", "Sin temporada"], titles
    assert [t["trackNo"] for t in seasons_model.tracks("season|3")] == [20, 27]  # por número de episodio
    assert seasons_model.realCount == 3
    # Asignar a mano: manda sobre todo y no toca el archivo
    marks.assign(["C:/pod/Piratas EP.23.mp3"], 3)
    assert [t["trackNo"] for t in seasons_model.tracks("season|3")] == [20, 23, 27]
    assert seasons_model.indices(UNSORTED_KEY) == []
    assert Seasons(tmp).assigned("C:/pod/Piratas EP.23.mp3") == 3  # se guardó
    assert marks.detected("C:/pod/DLC Perú EP.27 T3.mp3") == 3
    marks.assign(["C:/pod/Piratas EP.23.mp3"], 0)  # quitar: vuelve a «Sin temporada»
    assert seasons_model.info(UNSORTED_KEY)["count"] == 1
    # Suelto en una carpeta de la biblioteca cuyo nombre dice la temporada: la usa si el archivo no la dice
    from seasons import season_of  # noqa: E402
    roots = ["C:/musica/Toy Aburrido _ Temporada 3", "C:/musica/suelto"]
    assert season_of("C:/musica/Toy Aburrido _ Temporada 3/Piratas EP.23.mp3", roots)[1] == "Temporada 3"
    assert season_of("C:/musica/Toy Aburrido _ Temporada 3/Otro T4.mp3", roots)[1] == "Temporada 4"
    assert season_of("C:/musica/suelto/Entrevista Ep. 26.mp3", roots) is None
    # Por carpeta (lo de por defecto): cada carpeta, con su nombre; «/» y «\» de la misma carpeta son una
    seasons_model.seasonsBy = "folder"
    pods.append([ep(r"C:\pod\Suelto EP.9.mp3")])
    titles = {seasons_model.info(k)["title"]: seasons_model.info(k)["count"]
              for k in (seasons_model.data(seasons_model.index(r), 0x0100) for r in range(seasons_model.rowCount()))}
    assert titles == {"pod": 4, "Temporada 1": 2, "Especiales": 1}, titles
    assert seasons_model.indices(UNSORTED_KEY) == []
    marks.assign(["C:/pod/Piratas EP.23.mp3"], 7)  # lo asignado a mano también manda aquí
    assert seasons_model.info("season|7")["count"] == 1 and seasons_model.info("dir|" + os.path.normcase(os.path.normpath("C:/pod")))["count"] == 3
    marks.assign(["C:/pod/Piratas EP.23.mp3"], 0)
    seasons_model.set_podcast(False)  # en un perfil de música, otra vez por etiqueta de álbum
    assert seasons_model.info(UNSORTED_KEY)["title"] == "Sin clasificar"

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
