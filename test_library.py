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

from dynamic_color import palette_from_image  # noqa: E402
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
    """Lo que Profiles usa de AppSettings, del reproductor, de su ecualizador y de sus estadísticas."""

    def __init__(self):
        self.calls = []
        self.folders = ["C:/actual"]
        self.library = self.equalizer = self.parametric = self.crossfeed = self.limiter = self.stats = self.playlists = self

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
    # Aviso de cambio lento: muchas canciones del perfil sin caché de etiquetas
    stub.uncached = lambda paths: len(paths)
    profile_settings(copy).setValue("playlist", json.dumps([f"C:/m/{i}.mp3" for i in range(149)]))
    assert not pm.slowSwitch(copy) and not pm.slowSwitch("no-existe")
    profile_settings(copy).setValue("playlist", json.dumps([f"C:/m/{i}.mp3" for i in range(150)]))
    assert pm.slowSwitch(copy)
    profile_settings(copy).remove("playlist")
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
                           "eq/preamp": float("nan"), "lyricsSize": "enorme",
                           "limiter/enabled": "true", "limiter/ceiling": 5, "limiter/release": "x", "crossfeed/level": -99, "crossfeed/enabled": 0,
                           "peq/preamp": 99, "peq/bands": [{"type": "PK", "freq": 5, "gain": "x"}, {"type": "raro"}, 3]}) == {
        "peq/preamp": 12.0, "peq/bands": json.dumps(
            [{"type": "PK", "enabled": True, "freq": 20.0, "gain": 0.0, "q": 0.71}]),
        "limiter/enabled": True, "limiter/ceiling": 0.0, "crossfeed/level": -15.0, "crossfeed/enabled": False,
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
    assert active_id() == NORMAL and "reload_profile" in stub.calls and "remove_profile" in stub.calls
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
    QSettings().setValue("listeningStats", True)

    # Cada perfil tiene las suyas
    QSettings().setValue("profiles/active", PODCAST)
    assert st.summary(0)["plays"] == 0 and st.count == 0
    st.set_track(song, True)
    st._listened = 100.0
    QSettings().setValue("profiles/active", NORMAL)  # cambia de perfil con la canción sonando
    st.set_track(None, False)                       # …y cuenta para el perfil en que empezó
    assert st.count == 4 and st.summary(0)["plays"] == 4
    QSettings().setValue("profiles/active", PODCAST)
    assert st.count == 1 and st.summary(0)["topSongs"][0]["title"] == "Canción"
    assert sum(d["minutes"] for d in st.summary(7)["chart"]) == 2
    st.clear()  # solo las del perfil activo
    assert st.count == 0
    QSettings().setValue("profiles/active", NORMAL)
    assert st.count == 4
    st.remove_profile(NORMAL)
    assert st.count == 0
    st.close()

    # Una base de antes de los perfiles: lo que había pasa a Normal
    import sqlite3
    legacy = os.path.join(tmp, "viejo.sqlite")
    db = sqlite3.connect(legacy)
    db.execute("CREATE TABLE plays (path TEXT, title TEXT, artist TEXT, album TEXT, "
               "played_at INTEGER, listened_ms INTEGER)")
    db.execute("CREATE INDEX plays_at ON plays (played_at)")
    db.execute("INSERT INTO plays VALUES ('x.flac', 'Canción', 'A', 'Disco', 0, 60000)")
    db.commit()
    db.close()
    st = ListeningStats(legacy)
    assert st.count == 1
    QSettings().setValue("profiles/active", PODCAST)
    assert st.count == 0
    QSettings().setValue("profiles/active", NORMAL)
    st.close()
    st = ListeningStats(legacy)  # abrirla otra vez no vuelve a migrar
    assert st.count == 1
    st.close()

    # Historial y resumen mensual / anual
    from datetime import datetime  # noqa: E402
    st = ListeningStats(os.path.join(tmp, "resumen.sqlite"))
    at = lambda *d: int(datetime(*d).timestamp())  # noqa: E731
    noche = Track("n.flac", "Noche", "A, B", "Disco", "A", "", 1, 1, 200_000, False)
    tarde = Track("t.flac", "Tarde", "C", "", "C", "", 1, 1, 200_000, False)
    for track, when, ms in ((noche, at(2025, 3, 10, 21), 180_000), (noche, at(2025, 3, 11, 22), 180_000),
                            (tarde, at(2025, 3, 11, 15), 60_000), (noche, at(2025, 3, 20, 23), 180_000),
                            (tarde, at(2025, 2, 27, 10), 120_000)):
        st.record(track, when, ms, NORMAL)
    periods = st.recapPeriods()
    assert [p["key"] for p in periods] == ["2025", "2025-03", "2025-02"], periods
    assert periods[1]["label"] == "marzo de 2025"
    r = st.recap("2025-03")
    assert (r["plays"], r["ms"], r["songs"], r["artists"]) == (4, 600_000, 2, 3), r
    assert r["topSongs"][0]["title"] == "Noche" and r["topSongs"][0]["row"] == -1  # sin biblioteca: -1
    assert r["topArtists"][0]["name"] in ("A", "B") and r["topAlbum"]["title"] == "Disco"
    assert r["streak"] == 2 and r["activeDays"] == 3 and r["moment"] == "por la noche", r
    assert r["bestDay"] == "martes 11 de marzo de 2025" and r["bestDayMs"] == 240_000, r["bestDay"]
    assert r["previousMs"] == 120_000 and r["newSongs"] == 1  # «Tarde» ya sonó en febrero
    assert len(r["chart"]) == 31 and r["chart"][9]["minutes"] == 3
    y = st.recap("2025")
    assert y["plays"] == 5 and len(y["chart"]) == 12 and y["chart"][2]["minutes"] == 10
    assert st.recap("2024-01")["plays"] == 0 and st.recap("nada") == {}
    st.lookup = lambda: {"n.flac": (4, "image://cover/n")}
    h = st.history(10)
    assert [e["title"] for e in h] == ["Noche", "Noche", "Tarde", "Noche", "Tarde"]  # la más reciente primero
    assert h[0]["day"] == "jueves 20 de marzo de 2025" and h[0]["time"] == "23:00"
    assert (h[0]["row"], h[0]["cover"], h[2]["row"]) == (4, "image://cover/n", -1)
    assert len(st.history(2)) == 2
    counts = st.play_counts()
    assert counts["n.flac"] == (3, at(2025, 3, 20, 23)) and counts["t.flac"][0] == 2
    st.close()

    # Escuchas de antes de que cada perfil tuviera las suyas: quedaron en Normal; se reparan una vez
    QSettings().remove("stats/legacyProfilesFixed")
    db_path = os.path.join(tmp, "mezcla.sqlite")
    st = ListeningStats(db_path)
    ep = Track("ep.mp3", "Episodio", "", "", "", "", 0, 0, 600_000, False)
    low = Track("low.mp3", "Otra", "", "", "", "", 0, 0, 200_000, False)
    both = Track("ambas.mp3", "En dos", "", "", "", "", 0, 0, 200_000, False)
    for track, when in ((ep, 100), (low, 200), (both, 300), (noche, 400), (low, 600)):
        st.record(track, when, 60_000, NORMAL)
    st.record(low, 500, 60_000, "p-low")  # desde aquí ya se guardaba bien: la de las 600 se queda
    libraries = {NORMAL: {"n.flac"}, PODCAST: {"ep.mp3", "ambas.mp3"}, "p-low": {"low.mp3", "ambas.mp3"}}
    assert st.fix_legacy_profiles(libraries) == 2
    QSettings().setValue("profiles/active", PODCAST)
    assert [e["title"] for e in st.history(10)] == ["Episodio"]
    QSettings().setValue("profiles/active", "p-low")
    assert [e["title"] for e in st.history(10)] == ["Otra", "Otra"]
    QSettings().setValue("profiles/active", NORMAL)
    assert [e["title"] for e in st.history(10)] == ["Otra", "Noche", "En dos"]
    assert os.path.exists(db_path + ".bak")
    st.record(ep, 50, 60_000, NORMAL)
    assert st.fix_legacy_profiles(libraries) == 0  # solo una vez
    st.close()
    QSettings().remove("stats/legacyProfilesFixed")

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
    assert [i["key"] for i in pls.items if not i["smart"]] == [FAVORITES_KEY]

    # Cada perfil tiene las suyas; las de antes de los perfiles son de Normal
    with open(os.path.join(tmp, "playlists.json"), "w", encoding="utf-8") as f:
        json.dump([{"id": "vieja", "name": "Vieja", "image": "", "paths": ["a.mp3"]}], f)
    pls = Playlists(lib, fav, tmp)
    assert [p["name"] for p in pls.userPlaylists] == ["Vieja"]
    QSettings().setValue("profiles/active", PODCAST)
    pls.profile_changed()
    assert pls.userPlaylists == [] and pls.info("playlist:vieja") == {} and pls.indices("playlist:vieja") == []
    pls.addTrack("playlist:vieja", "b.mp3")  # la de otro perfil no se toca desde aquí
    charlas = pls.create("Charlas")
    assert [p["name"] for p in pls.userPlaylists] == ["Charlas"]
    assert [i["key"] for i in pls.items] == [FAVORITES_KEY, charlas]  # Favoritas, en todos
    QSettings().setValue("profiles/active", NORMAL)
    again = Playlists(lib, fav, tmp)  # se guardó el perfil de cada una
    assert [p["name"] for p in again.userPlaylists] == ["Vieja"] and again.indices("playlist:vieja") == [0]
    again.remove_profile(PODCAST)
    QSettings().setValue("profiles/active", PODCAST)
    assert Playlists(lib, fav, tmp).userPlaylists == []
    QSettings().setValue("profiles/active", NORMAL)

# Inteligentes, varias de una vez y M3U (archivos de verdad: importar comprueba que existen)
import time  # noqa: E402
from playlists import SMART_PREFIX  # noqa: E402


class _Stats(QObject):
    changed = Signal()

    def __init__(self, counts):
        super().__init__()
        self.counts = counts

    def play_counts(self):
        return dict(self.counts)


with tempfile.TemporaryDirectory() as tmp:
    songs = []
    for i, name in enumerate(("uno.mp3", "dos.mp3", "tres.mp3", "cuatro.mp3")):
        path = os.path.join(tmp, "música", name)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as f:
            f.write(b"x")
        songs.append(path)
    uno, dos, tres, cuatro = songs
    old = time.time() - 90 * 86400
    stats = _Stats({uno: (5, old), dos: (9, time.time()), tres: (1, old)})
    lib = _Model(list(songs))
    playing = [""]
    added = []
    pls = Playlists(lib, Favorites(), tmp, stats=stats, playing_key=lambda: playing[0],
                    add_paths=lambda paths: (added.extend(paths), lib._paths.extend(paths)))
    top, never, forgotten = SMART_PREFIX + "top", SMART_PREFIX + "never", SMART_PREFIX + "forgotten"
    assert pls.indices(top) == [1, 0, 2]          # dos (9), uno (5), tres (1)
    assert pls.indices(never) == [3]               # cuatro
    assert pls.indices(forgotten) == [0]           # uno: 5 veces y hace 90 días (tres solo 1 vez)
    assert pls.info(top)["smart"] and pls.info(top)["name"] == "Más escuchadas"
    assert sorted(pls.indices(SMART_PREFIX + "recent")) == [0, 1, 2, 3]
    shown = [i["key"] for i in pls.items if i["smart"]]
    assert shown == [top, SMART_PREFIX + "recent", never, forgotten], shown
    # Mientras suena, no cambia; al rehacerla (abrirla o reproducirla) sí
    playing[0] = never
    stats.counts[cuatro] = (1, time.time())
    stats.changed.emit()
    assert pls.indices(never) == [3]
    pls.refreshSmart(never)
    assert pls.indices(never) == []
    assert never not in [i["key"] for i in pls.items]  # vacía: no sale en la cuadrícula
    playing[0] = ""
    assert pls.indices(top) == [1, 0, 3, 2]  # la que no suena se rehace sola (empate: la más reciente)
    QSettings().setValue("profiles/active", PODCAST)
    pls.profile_changed()
    assert pls.indices(top) == [] and not any(i["smart"] for i in pls.items)  # en Podcast no hay
    QSettings().setValue("profiles/active", NORMAL)
    pls.profile_changed()

    mix = pls.create("Mezcla")
    pls.addTracks(mix, [tres, uno, tres, ""])
    assert pls.indices(mix) == [2, 0]
    # Exportar: rutas relativas a la carpeta del archivo; se añade la extensión si falta
    target = os.path.join(tmp, "listas", "mezcla")
    os.makedirs(os.path.dirname(target))
    assert pls.exportM3u(mix, target) == 2
    with open(target + ".m3u8", encoding="utf-8") as f:
        lines = f.read().splitlines()
    assert lines[0] == "#EXTM3U" and lines[1] == "#EXTINF:1,Artista - " + tres, lines
    assert lines[2] == os.path.join("..", "música", "tres.mp3"), lines[2]
    assert pls.exportM3u(mix, os.path.join(tmp, "no", "existe", "x.m3u")) == -1
    # Importar: relativas, absolutas, file:// y las que no existen; las que no estaban en la lista se añaden
    nueva = os.path.join(tmp, "música", "nueva.mp3")
    with open(nueva, "wb") as f:
        f.write(b"x")
    m3u = os.path.join(tmp, "listas", "Fiesta.m3u")
    with open(m3u, "w", encoding="cp1252") as f:  # .m3u antiguo, en la codificación de Windows
        f.write("#EXTM3U\n#EXTINF:10,Algo\n..\\música\\dos.mp3\n" + nueva + "\n"
                + "http://radio.example/stream\n" + os.path.join(tmp, "borrada.mp3") + "\n"
                + "../música/dos.mp3\n")
    result = pls.importM3u(m3u)
    assert result["name"] == "Fiesta" and result["added"] == 2 and result["missing"] == 2, result
    assert added == [nueva]
    assert pls.indices(result["key"]) == [1, 4]
    from PySide6.QtCore import QUrl  # noqa: E402
    again = pls.importM3u(QUrl.fromLocalFile(target + ".m3u8").toString())  # como lo entrega el diálogo
    assert pls.indices(again["key"]) == [2, 0] and again["missing"] == 0
    assert "error" in pls.importM3u(os.path.join(tmp, "no-existe.m3u"))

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

    # Las canciones de otro perfil no se leen en esta sesión, pero `retain` las deja en la caché
    st = os.stat(song_path)
    c.set_gain(song_path, st.st_mtime_ns, st.st_size, -3.0)
    c.save()
    c = TagCache(tmp)
    c.retain([song_path, os.path.join(tmp, "no-estaba.flac")])
    c.save()
    c = TagCache(tmp)
    assert song_path in c._old and len(c._old) == 1
    assert c.missing([song_path, os.path.join(tmp, "nueva.flac")]) == 1
    c._old[song_path][2] = "de la caché"
    assert c.read(song_path).title == "de la caché" and c.gain(song_path) == -3.0

    # Sonoridad y True Peak: los análisis de antes (solo la ganancia) siguen valiendo, pero están incompletos
    from tag_cache import is_complete
    c._gains[song_path] = [st.st_mtime_ns, st.st_size, -3.0]  # como lo guardaba la versión anterior
    assert c.gain(song_path) == -3.0 and c.loudness(song_path) == (None, None)
    assert not is_complete(c.gains()[song_path])
    c.set_gain(song_path, st.st_mtime_ns, st.st_size, -3.0, -15.0, -0.4)
    c.save()
    c = TagCache(tmp)
    c.read(song_path)
    assert c.gain(song_path) == -3.0 and c.loudness(song_path) == (-15.0, -0.4)
    assert is_complete(c.gains()[song_path])

# ------------------------------------------------------------ color portada
img = QImage(32, 32, QImage.Format.Format_RGB32)
img.fill(QColor("#1040c0"))
accent, base = (QColor(c) for c in palette_from_image(img))
assert abs(accent.hslHue() - QColor("#1040c0").hslHue()) <= 3 and accent.lightness() > 140, accent.name()
assert abs(base.hslHue() - QColor("#1040c0").hslHue()) <= 3 and base.hslSaturationF() > 0.4, base.name()
img.fill(QColor("#808080"))
accent, base = (QColor(c) for c in palette_from_image(img))
assert accent.hslSaturation() == 0 and base.hslSaturation() == 0  # gris: tema gris, no naranja
# Blanco y negro con un título rojo: fondo gris, acento rojo
img.fill(QColor("#151515"))
for x in range(32):
    for y in range(2):
        img.setPixelColor(x, y, QColor("#e02020"))
accent, base = (QColor(c) for c in palette_from_image(img))
assert accent.hslHue() in range(0, 6) or accent.hslHue() > 354, accent.name()
assert base.hslSaturation() == 0, base.name()
# Fondo azul grande con un detalle amarillo: el fondo sigue al azul
img.fill(QColor("#1d3d6b"))
for x in range(6):
    for y in range(6):
        img.setPixelColor(x, y, QColor("#ffe000"))
accent, base = (QColor(c) for c in palette_from_image(img))
assert 200 <= base.hslHue() <= 225 and 200 <= accent.hslHue() <= 225, (accent.name(), base.name())
# Portada café apagada: el acento no se vuelve naranja chillón
img.fill(QColor("#6b5844"))
accent = QColor(palette_from_image(img)[0])
assert accent.hslSaturationF() < 0.4, accent.name()

# Las etapas de audio vistas desde QML: se leen, se cambian y avisan (con la señal en la clase base se caía)
from PySide6.QtCore import QUrl  # noqa: E402
from PySide6.QtQml import QQmlComponent, QQmlEngine  # noqa: E402
from crossfeed import Crossfeed  # noqa: E402
from limiter import Limiter  # noqa: E402

engine = QQmlEngine()
for stage, name, value in ((Crossfeed(), "level", -9.5), (Limiter(), "ceiling", -1.0)):
    engine.rootContext().setContextProperty("stage", stage)
    component = QQmlComponent(engine)
    component.setData(f"import QtQml\nQtObject {{ property bool on: stage.enabled; property real v: stage.{name}\n"
                      f"function edit() {{ stage.enabled = true; stage.{name} = {value} }} }}".encode(), QUrl())
    item = component.create()
    assert item is not None, component.errorString()
    assert item.property("on") is False and item.property("v") == stage.LIMITS[name][0]
    item.edit()
    assert item.property("on") is True and item.property("v") == value, name
    assert type(stage)()._values[name] == value and type(stage)().enabled  # quedó guardado
    stage.reset(name)
    assert item.property("v") == stage.LIMITS[name][0]

# Corrección de audífonos: se aplica, queda como preset, y repetirla no lo duplica
import autoeq  # noqa: E402
from equalizer import Equalizer  # noqa: E402
from parametric import ParametricEq  # noqa: E402

eq = Equalizer()
peq = ParametricEq(eq)
hit = peq.searchHeadphones("hd600")["items"][0]
name = peq.applyHeadphones(hit["id"])
assert name == f"Sennheiser HD 600 ({hit['source']})" == peq.preset and peq.enabled and peq.count == 10
assert peq.applyHeadphones(hit["id"]) == name and peq.presets == [name]
peq.setBand(0, "gain", 1.0)
assert peq.savePreset(name) and peq.applyHeadphones(hit["id"]) == name + " (2)"  # la cambiada por el usuario no se pisa
assert peq.applyHeadphones(10**6) == "" and len(peq.presets) == 2
longest = max(range(autoeq.count()), key=lambda i: len(autoeq._load()[i][1][0]))
assert peq.applyHeadphones(longest) == peq.preset  # el nombre más largo no se recorta a medias

QSettings().clear()
print("ok")
