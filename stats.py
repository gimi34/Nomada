"""Estadísticas de escucha: se guardan solo en este equipo (SQLite en la carpeta de datos de la app).

Una escucha cuenta si la canción sonó al menos 30 s o la mitad de su duración (lo que sea menor).
Con el ajuste `listeningStats` desactivado no se guarda nada.
"""
import os
import re
import sqlite3
import time
from collections import defaultdict
from datetime import date, datetime, timedelta

from PySide6.QtCore import QObject, QSettings, QStandardPaths, Property, Signal, Slot

from metadata import Track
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


class ListeningStats(QObject):
    """Expuesto a QML como `player.stats`."""

    changed = Signal()  # se guardó o se borró algo

    def __init__(self, db_path: str | None = None, parent=None):
        super().__init__(parent)
        if db_path is None:
            folder = QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppDataLocation)
            os.makedirs(folder, exist_ok=True)
            db_path = os.path.join(folder, "estadisticas.sqlite")
        self._db = sqlite3.connect(db_path)
        self._db.execute("""CREATE TABLE IF NOT EXISTS plays (
            path TEXT, title TEXT, artist TEXT, album TEXT,
            played_at INTEGER,   -- segundos desde 1970 (cuándo empezó a sonar)
            listened_ms INTEGER)""")
        self._db.execute("CREATE INDEX IF NOT EXISTS plays_at ON plays (played_at)")
        self._db.commit()
        self._track: Track | None = None
        self._started_at = 0
        self._listened = 0.0       # segundos acumulados de la canción actual
        self._since: float | None = None  # desde cuándo suena sin pausa (time.monotonic)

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
            self.record(track, self._started_at, listened_ms)

    def record(self, track: Track, played_at: int, listened_ms: int):
        self._db.execute("INSERT INTO plays VALUES (?, ?, ?, ?, ?, ?)",
                         (track.path, track.title, track.artist, track.album, played_at, listened_ms))
        self._db.commit()
        self.changed.emit()

    # --------------------------------------------------------------- para QML
    @Slot()
    def clear(self):
        self._db.execute("DELETE FROM plays")
        self._db.commit()
        self.changed.emit()

    def _since_ts(self, days: int) -> int:
        if days <= 0:
            return 0
        start = datetime.combine(date.today() - timedelta(days=days - 1), datetime.min.time())
        return int(start.timestamp())

    @Slot(int, result="QVariantMap")
    def summary(self, days: int):
        """Resumen de los últimos `days` días (0 = desde siempre)."""
        since = self._since_ts(days)
        q = self._db.execute
        # Sin periodo, recorrer la tabla entera es más rápido que pasar por el índice ("+" lo desactiva):
        # con 20 000 escuchas, 326 → ~100 ms. shortcut: corre en el hilo de la interfaz; si alguien pasa
        # de ~50 000 escuchas, mover summary() a QThreadPool.
        where = "played_at >= ?" if days > 0 else "+played_at >= ?"
        plays, total_ms, songs = q("SELECT COUNT(*), COALESCE(SUM(listened_ms), 0), COUNT(DISTINCT path) "
                                   f"FROM plays WHERE {where}", (since,)).fetchone()
        top_songs = [{"path": p, "title": t, "artist": _artist(a), "plays": n, "ms": ms}
                     for p, t, a, n, ms in q(
                         "SELECT path, title, artist, COUNT(*) AS n, SUM(listened_ms) AS ms FROM plays "
                         f"WHERE {where} GROUP BY path ORDER BY n DESC, ms DESC LIMIT ?", (since, TOP))]

        # Artistas: "Alvaro Diaz, Mora" suma para los dos
        by_artist = defaultdict(lambda: [0, 0, ""])
        for artist, n, ms in q("SELECT artist, COUNT(*), SUM(listened_ms) FROM plays "
                               f"WHERE {where} GROUP BY artist", (since,)):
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
                          (since, TOP))]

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
            "WHERE played_at >= ? GROUP BY k", (fmt, since)))
        return [{"label": n, "minutes": round(totals.get(k, 0) / 60000)} for k, n in zip(keys, names)]

    def close(self):
        if self._db is None:
            return
        self.finish()
        self._db.close()
        self._db = None

    count = Property(int, lambda self: self._db.execute("SELECT COUNT(*) FROM plays").fetchone()[0] if self._db else 0,
                     notify=changed)
