"""Estadísticas de escucha: se guardan solo en este equipo (SQLite en la carpeta de datos de la app).

Una escucha cuenta si la canción sonó al menos 30 s o la mitad de su duración (lo que sea menor).
Con el ajuste `listeningStats` desactivado no se guarda nada.
Cada perfil tiene las suyas: cada escucha guarda el perfil en el que sonó y todo se consulta por el activo.
"""
import os
import re
import sqlite3
import time
from collections import defaultdict
from datetime import date, datetime, timedelta

from PySide6.QtCore import QObject, QSettings, QStandardPaths, Property, Signal, Slot

from metadata import Track
from profiles import NORMAL, active_id
from settings import FLAGS

MIN_LISTEN_MS = 30_000
TOP = 10

# "Alvaro Diaz, Mora" son dos artistas. "&" no separa: rompería nombres como "Joey Valence & Brae".
_SEPARATORS = re.compile(r"\s*[,;]\s*|\s+(?:feat\.?|ft\.)\s+", re.IGNORECASE)


def split_artists(text: str) -> list[str]:
    return [a for a in _SEPARATORS.split(text) if a]


# Lo que las versiones anteriores guardaban cuando la canción no tenía artista
_LEGACY_UNKNOWN = "Artista desconocido"


def _artist(text: str | None) -> str:
    """El artista guardado, o "" si no lo había (también en escuchas de versiones anteriores)."""
    return "" if not text or text == _LEGACY_UNKNOWN else text


MONTHS = "enero febrero marzo abril mayo junio julio agosto septiembre octubre noviembre diciembre".split()
WEEKDAYS = "lunes martes miércoles jueves viernes sábado domingo".split()


def _day_label(day: date, today: date, long: bool = False) -> str:
    """«Hoy», «Ayer» o «lunes 7 de diciembre» (con el año si no es el actual)."""
    if not long:
        if day == today:
            return "Hoy"
        if day == today - timedelta(days=1):
            return "Ayer"
    text = f"{WEEKDAYS[day.weekday()]} {day.day} de {MONTHS[day.month - 1]}"
    return text if day.year == today.year else f"{text} de {day.year}"


def _period_label(key: str) -> str:
    if len(key) == 4:
        return key
    year, month = key.split("-")
    return f"{MONTHS[int(month) - 1]} de {year}"


def _period_bounds(key: str):
    """(inicio, fin, inicio del periodo anterior) de "2026" o "2026-12"; None si la clave no vale."""
    try:
        if len(key) == 4:
            year = int(key)
            return datetime(year, 1, 1), datetime(year + 1, 1, 1), datetime(year - 1, 1, 1)
        year, month = (int(x) for x in key.split("-"))
        start = datetime(year, month, 1)
    except ValueError:
        return None
    end = datetime(year + month // 12, month % 12 + 1, 1)
    prev = datetime(year - (month == 1), (month - 2) % 12 + 1, 1)
    return start, end, prev


def _moment(hour: int) -> str:
    return ("de madrugada" if hour < 6 else "por la mañana" if hour < 12
            else "por la tarde" if hour < 19 else "por la noche")


class ListeningStats(QObject):
    """Expuesto a QML como `player.stats`."""

    changed = Signal()  # se guardó o se borró algo

    def __init__(self, db_path: str | None = None, parent=None):
        super().__init__(parent)
        if db_path is None:
            folder = QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppDataLocation)
            os.makedirs(folder, exist_ok=True)
            db_path = os.path.join(folder, "estadisticas.sqlite")
        self._path = db_path
        self._db = sqlite3.connect(db_path)
        self._db.execute("""CREATE TABLE IF NOT EXISTS plays (
            path TEXT, title TEXT, artist TEXT, album TEXT,
            played_at INTEGER,   -- segundos desde 1970 (cuándo empezó a sonar)
            listened_ms INTEGER)""")
        # Antes de los perfiles todo se escuchaba en lo que ahora es Normal
        if "profile" not in [c[1] for c in self._db.execute("PRAGMA table_info(plays)")]:
            self._db.execute(f"ALTER TABLE plays ADD COLUMN profile TEXT NOT NULL DEFAULT '{NORMAL}'")
        self._db.execute("DROP INDEX IF EXISTS plays_at")
        self._db.execute("CREATE INDEX IF NOT EXISTS plays_profile_at ON plays (profile, played_at)")
        self._db.commit()
        self._track: Track | None = None
        self._profile = ""         # perfil en el que empezó a sonar la canción actual
        self._started_at = 0
        self._listened = 0.0       # segundos acumulados de la canción actual
        self._since: float | None = None  # desde cuándo suena sin pausa (time.monotonic)
        self.lookup = None  # Player: función que devuelve {ruta: (fila, carátula)} de la biblioteca

    def fix_legacy_profiles(self, libraries: dict[str, set[str]]) -> int:
        """Una sola vez: las escuchas de antes de que cada perfil tuviera las suyas quedaron todas en
        Normal (la columna `profile` se creó con ese valor), aunque sonaran en otro perfil, y se veían
        mezcladas en su historial y sus estadísticas.

        Pasa al perfil que le corresponde cada una de esas escuchas cuya canción no está en la lista de
        Normal y sí en la de un único perfil (si está en dos, no se sabe dónde sonó y se queda). Solo
        toca las anteriores a la primera escucha guardada en otro perfil: desde ahí ya se guardaron bien.
        Antes deja una copia de la base (`estadisticas.sqlite.bak`). Devuelve cuántas movió."""
        settings = QSettings()
        if self._db is None or settings.value("stats/legacyProfilesFixed", False, type=bool):
            return 0
        normal = libraries.get(NORMAL, set())
        owner: dict[str, str | None] = {}
        for pid, paths in libraries.items():
            if pid != NORMAL:
                for path in paths - normal:
                    owner[path] = None if path in owner else pid  # en dos perfiles: no se sabe
        first_other = self._db.execute("SELECT MIN(played_at) FROM plays WHERE profile != ?", (NORMAL,)).fetchone()[0]
        limit = first_other if first_other is not None else 2 ** 62
        moves = [(pid, path, limit) for path, pid in owner.items() if pid]
        moved = 0
        if moves and self._db.execute(
                "SELECT COUNT(*) FROM plays WHERE profile = ? AND played_at < ?", (NORMAL, limit)).fetchone()[0]:
            if self._path:
                try:
                    self._db.execute("VACUUM INTO ?", (self._path + ".bak",))
                except sqlite3.Error:
                    pass  # ya existe una copia de otra vez: se conserva esa
            before = self._db.total_changes
            self._db.executemany("UPDATE plays SET profile = ? WHERE profile = 'normal' AND path = ? "
                                 "AND played_at < ?", moves)
            self._db.commit()
            moved = self._db.total_changes - before
        settings.setValue("stats/legacyProfilesFixed", True)
        if moved:
            self.changed.emit()
        return moved

    @staticmethod
    def enabled() -> bool:
        return QSettings().value("listeningStats", FLAGS["listeningStats"], type=bool)

    # ------------------------------------------------- seguimiento (desde Player)
    def set_playing(self, playing: bool):
        now = time.monotonic()
        if playing and self._since is None:
            self._since = now
        elif not playing and self._since is not None:
            self._listened += now - self._since
            self._since = None

    def set_track(self, track: Track | None, playing: bool):
        """Cambió la canción: se guarda la anterior si llegó a contar como escucha."""
        self.finish()
        self._track = track
        self._profile = active_id()  # al cambiar de perfil, la que sonaba cuenta para el anterior
        self._started_at = int(time.time())
        self._listened = 0.0
        self._since = time.monotonic() if playing and track else None

    def finish(self):
        if self._since is not None:
            self._listened += time.monotonic() - self._since
            self._since = None
        track, listened_ms = self._track, int(self._listened * 1000)
        self._track, self._listened = None, 0.0
        if track is None or self._db is None or not self.enabled():
            return
        needed = min(MIN_LISTEN_MS, track.duration // 2) if track.duration else MIN_LISTEN_MS
        if listened_ms >= max(needed, 1000):
            self.record(track, self._started_at, listened_ms, self._profile)

    def record(self, track: Track, played_at: int, listened_ms: int, profile: str = ""):
        self._db.execute("INSERT INTO plays (path, title, artist, album, played_at, listened_ms, profile) "
                         "VALUES (?, ?, ?, ?, ?, ?, ?)", (track.path, track.title, track.artist, track.album,
                                                          played_at, listened_ms, profile or active_id()))
        self._db.commit()
        self.changed.emit()

    # --------------------------------------------------------------- para QML
    def profile_changed(self):
        """Otro perfil activo: lo que muestra QML pasa a ser lo suyo."""
        self.changed.emit()

    def remove_profile(self, profile: str):
        """Se borró un perfil: sus escuchas también."""
        self._db.execute("DELETE FROM plays WHERE profile = ?", (profile,))
        self._db.commit()
        self.changed.emit()

    @Slot()
    def clear(self):
        """Borra las estadísticas del perfil activo (las de los demás se quedan)."""
        self.remove_profile(active_id())

    def _since_ts(self, days: int) -> int:
        if days <= 0:
            return 0
        start = datetime.combine(date.today() - timedelta(days=days - 1), datetime.min.time())
        return int(start.timestamp())

    @Slot(int, result="QVariantMap")
    def summary(self, days: int):
        """Resumen de los últimos `days` días (0 = desde siempre)."""
        since, profile = self._since_ts(days), active_id()
        q = self._db.execute
        # shortcut: corre en el hilo de la interfaz; si alguien pasa de ~50 000 escuchas, mover
        # summary() a QThreadPool. El índice (profile, played_at) sirve con y sin periodo.
        where = "profile = ? AND played_at >= ?"
        plays, total_ms, songs = q("SELECT COUNT(*), COALESCE(SUM(listened_ms), 0), COUNT(DISTINCT path) "
                                   f"FROM plays WHERE {where}", (profile, since)).fetchone()
        top_songs = [{"path": p, "title": t, "artist": _artist(a), "plays": n, "ms": ms}
                     for p, t, a, n, ms in q(
                         "SELECT path, title, artist, COUNT(*) AS n, SUM(listened_ms) AS ms FROM plays "
                         f"WHERE {where} GROUP BY path ORDER BY n DESC, ms DESC LIMIT ?", (profile, since, TOP))]

        # Artistas: "Alvaro Diaz, Mora" suma para los dos
        by_artist = defaultdict(lambda: [0, 0, ""])
        for artist, n, ms in q("SELECT artist, COUNT(*), SUM(listened_ms) FROM plays "
                               f"WHERE {where} GROUP BY artist", (profile, since)):
            if not _artist(artist):
                continue  # sin artista: no se inventa uno
            for name in split_artists(artist) or [artist]:
                entry = by_artist[name.casefold()]
                entry[0] += n
                entry[1] += ms
                entry[2] = entry[2] or name
        top_artists = [{"name": name, "plays": n, "ms": ms}
                       for n, ms, name in sorted(by_artist.values(), key=lambda e: (-e[0], -e[1]))[:TOP]]

        top_albums = [{"title": al, "artist": _artist(ar), "plays": n, "ms": ms}
                      for al, ar, n, ms in q(
                          "SELECT album, artist, COUNT(*) AS n, SUM(listened_ms) AS ms FROM plays "
                          f"WHERE {where} AND album != '' GROUP BY album ORDER BY n DESC, ms DESC LIMIT ?",
                          (profile, since, TOP))]

        return {"plays": plays, "ms": total_ms, "songs": songs, "topSongs": top_songs,
                "topArtists": top_artists, "topAlbums": top_albums, "chart": self._chart(days)}

    def _chart(self, days: int) -> list[dict]:
        """Minutos escuchados por día (7 o 30 días) o por mes (siempre: últimos 12 meses)."""
        if days > 0:
            fmt, labels = "%Y-%m-%d", [date.today() - timedelta(days=d) for d in range(days - 1, -1, -1)]
            keys = [d.strftime(fmt) for d in labels]
            names = [d.strftime("%d/%m") for d in labels]
            since = self._since_ts(days)
        else:
            today = date.today()
            months = [((today.year * 12 + today.month - 1 - k) // 12, (today.month - 1 - k) % 12 + 1)
                      for k in range(11, -1, -1)]
            fmt, keys = "%Y-%m", [f"{y:04d}-{m:02d}" for y, m in months]
            names = ["ene feb mar abr may jun jul ago sep oct nov dic".split()[m - 1] for _, m in months]
            since = int(datetime(months[0][0], months[0][1], 1).timestamp())
        totals = dict(self._db.execute(
            "SELECT strftime(?, played_at, 'unixepoch', 'localtime') AS k, SUM(listened_ms) FROM plays "
            "WHERE profile = ? AND played_at >= ? GROUP BY k", (fmt, active_id(), since)))
        return [{"label": n, "minutes": round(totals.get(k, 0) / 60000)} for k, n in zip(keys, names)]

    # ------------------------------------------------------ por canción (listas inteligentes)
    def play_counts(self) -> dict[str, tuple[int, int]]:
        """Ruta -> (escuchas, última vez en segundos desde 1970) en el perfil activo."""
        if self._db is None:
            return {}
        return {p: (n, last) for p, n, last in self._db.execute(
            "SELECT path, COUNT(*), MAX(played_at) FROM plays WHERE profile = ? GROUP BY path", (active_id(),))}

    # -------------------------------------------------------------- historial
    @Slot(int, result="QVariantList")
    def history(self, limit: int):
        """Las últimas `limit` escuchas del perfil activo, de la más reciente a la más antigua.
        `day` agrupa por día («Hoy», «Ayer», «lunes 7 de diciembre»); `row` es su fila en la lista
        (-1 si ya no está en la biblioteca)."""
        if self._db is None:
            return []
        rows = self._db.execute("SELECT path, title, artist, album, played_at, listened_ms FROM plays "
                                "WHERE profile = ? ORDER BY played_at DESC LIMIT ?", (active_id(), max(0, limit)))
        lookup = self.library_lookup()
        today = date.today()
        result = []
        for path, title, artist, album, at, ms in rows:
            when = datetime.fromtimestamp(at)
            row, cover = lookup.get(path, (-1, ""))
            result.append({"path": path, "title": title or os.path.basename(path), "artist": _artist(artist),
                           "album": album or "", "time": when.strftime("%H:%M"), "day": _day_label(when.date(), today),
                           "ms": ms, "row": row, "cover": cover})
        return result

    # ------------------------------------------------- resumen mensual y anual
    @Slot(result="QVariantList")
    def recapPeriods(self):
        """Años y meses con escuchas, del más reciente al más antiguo: [{key: "2026" o "2026-12", label}]."""
        if self._db is None:
            return []
        months = [m for (m,) in self._db.execute(
            "SELECT DISTINCT strftime('%Y-%m', played_at, 'unixepoch', 'localtime') AS m FROM plays "
            "WHERE profile = ? ORDER BY m DESC", (active_id(),))]
        result, years = [], []
        for m in months:
            year = m[:4]
            if year not in years:
                years.append(year)
                result.append({"key": year, "label": f"Todo {year}", "year": True})
            result.append({"key": m, "label": _period_label(m), "year": False})
        return result

    @Slot(str, result="QVariantMap")
    def recap(self, key: str):
        """Resumen de un mes ("2026-12") o de un año ("2026") del perfil activo."""
        bounds = _period_bounds(key)
        if self._db is None or bounds is None:
            return {}
        start, end, prev_start = bounds
        profile = active_id()
        q = self._db.execute
        span = (profile, int(start.timestamp()), int(end.timestamp()))
        where = "profile = ? AND played_at >= ? AND played_at < ?"
        plays, total_ms, songs = q("SELECT COUNT(*), COALESCE(SUM(listened_ms), 0), COUNT(DISTINCT path) "
                                   f"FROM plays WHERE {where}", span).fetchone()
        if not plays:
            return {"key": key, "label": _period_label(key), "plays": 0}
        lookup = self.library_lookup()

        def with_cover(path):
            row, cover = lookup.get(path, (-1, ""))
            return {"row": row, "cover": cover}

        top_songs = [{"title": t or os.path.basename(p), "artist": _artist(a), "plays": n, "ms": ms, "path": p,
                      **with_cover(p)}
                     for p, t, a, n, ms in q("SELECT path, title, artist, COUNT(*) AS n, SUM(listened_ms) AS ms "
                                             f"FROM plays WHERE {where} GROUP BY path ORDER BY n DESC, ms DESC "
                                             "LIMIT 5", span)]
        by_artist = defaultdict(lambda: [0, 0, ""])
        for artist, n, ms in q(f"SELECT artist, COUNT(*), SUM(listened_ms) FROM plays WHERE {where} GROUP BY artist",
                               span):
            if not _artist(artist):
                continue
            for name in split_artists(artist) or [artist]:
                entry = by_artist[name.casefold()]
                entry[0] += n
                entry[1] += ms
                entry[2] = entry[2] or name
        top_artists = [{"name": name, "plays": n, "ms": ms}
                       for n, ms, name in sorted(by_artist.values(), key=lambda e: (-e[1], -e[0]))[:5]]
        album = q("SELECT album, artist, COUNT(*) AS n, SUM(listened_ms) AS ms, MIN(path) FROM plays "
                  f"WHERE {where} AND album != '' GROUP BY album ORDER BY ms DESC, n DESC LIMIT 1", span).fetchone()
        top_album = ({"title": album[0], "artist": _artist(album[1]), "plays": album[2], "ms": album[3],
                      **with_cover(album[4])} if album else {})

        # Por día: el de más música, la racha más larga y cuántos días hubo música
        per_day = dict(q("SELECT strftime('%Y-%m-%d', played_at, 'unixepoch', 'localtime') AS d, SUM(listened_ms) "
                         f"FROM plays WHERE {where} GROUP BY d", span))
        best_day, best_ms = max(per_day.items(), key=lambda kv: kv[1])
        days = sorted(date.fromisoformat(d) for d in per_day)
        streak = longest = 1
        for a, b in zip(days, days[1:]):
            streak = streak + 1 if (b - a).days == 1 else 1
            longest = max(longest, streak)

        # Momento del día con más minutos
        moments = defaultdict(int)
        for hour, ms in q("SELECT CAST(strftime('%H', played_at, 'unixepoch', 'localtime') AS INTEGER) AS h, "
                          f"SUM(listened_ms) FROM plays WHERE {where} GROUP BY h", span):
            moments[_moment(hour)] += ms
        moment, moment_ms = max(moments.items(), key=lambda kv: kv[1])

        # Descubrimientos: canciones que sonaron por primera vez en el periodo
        new_songs = q("SELECT COUNT(*) FROM (SELECT path, MIN(played_at) AS first FROM plays WHERE profile = ? "
                      "GROUP BY path) WHERE first >= ? AND first < ?", span).fetchone()[0]
        prev_ms = q("SELECT COALESCE(SUM(listened_ms), 0) FROM plays WHERE profile = ? AND played_at >= ? "
                    "AND played_at < ?", (profile, int(prev_start.timestamp()), int(start.timestamp()))).fetchone()[0]

        return {"key": key, "label": _period_label(key), "year": len(key) == 4,
                "plays": plays, "ms": total_ms, "songs": songs, "artists": len(by_artist),
                "newSongs": new_songs, "previousMs": prev_ms,
                "topSongs": top_songs, "topArtists": top_artists, "topAlbum": top_album,
                "bestDay": _day_label(date.fromisoformat(best_day), date.today(), long=True), "bestDayMs": best_ms,
                "activeDays": len(days), "streak": longest,
                "moment": moment, "momentShare": round(100 * moment_ms / max(1, total_ms)),
                "chart": self._recap_chart(key, start, end, span)}

    def _recap_chart(self, key: str, start: datetime, end: datetime, span) -> list[dict]:
        """Minutos por mes (año) o por día (mes)."""
        yearly = len(key) == 4
        fmt = "%m" if yearly else "%d"
        totals = {int(k): ms for k, ms in self._db.execute(
            f"SELECT strftime('{fmt}', played_at, 'unixepoch', 'localtime') AS k, SUM(listened_ms) FROM plays "
            "WHERE profile = ? AND played_at >= ? AND played_at < ? GROUP BY k", span)}
        if yearly:
            return [{"label": MONTHS[m - 1][:3], "minutes": round(totals.get(m, 0) / 60000)} for m in range(1, 13)]
        count = (end - start).days
        return [{"label": f"{d:02d}/{start.month:02d}", "minutes": round(totals.get(d, 0) / 60000)}
                for d in range(1, count + 1)]

    def library_lookup(self) -> dict[str, tuple[int, str]]:
        """Ruta -> (fila en la lista, URL de la carátula). La pone Player; sin ella, nada está en la biblioteca."""
        return self.lookup() if self.lookup else {}

    def close(self):
        if self._db is None:
            return
        self.finish()
        self._db.close()
        self._db = None

    count = Property(int, lambda self: self._db.execute("SELECT COUNT(*) FROM plays WHERE profile = ?",
                                                         (active_id(),)).fetchone()[0] if self._db else 0,
                     notify=changed)  # escuchas del perfil activo
