import os
from dataclasses import dataclass, field

from PySide6.QtCore import QAbstractListModel, QModelIndex, Qt, Property, Signal, Slot

from covers import CoverProvider
from metadata import Track
from playlist import PlaylistModel
from search import normalize
from seasons import BY_FOLDER, episode_in, season_of

_ROLES = ["key", "title", "artist", "year", "count", "duration", "cover", "search"]
UNSORTED_KEY = "unsorted"  # «Sin clasificar»: las canciones sin etiqueta de álbum


def album_key(t: Track) -> tuple[str, str] | None:
    """(clave, título) del álbum de una canción. Sin etiqueta de álbum, None: no se inventa un álbum
    (ni por carpeta ni «Desconocido»); la canción va a «Sin clasificar»."""
    if not t.album:
        return None
    return f"{t.album.casefold()}|{(t.album_artist or os.path.dirname(t.path)).casefold()}", t.album


@dataclass
class Album:
    key: str
    title: str
    artist: str = ""
    year: str = ""
    duration: int = 0
    cover: str = ""
    search: str = ""
    indices: list[int] = field(default_factory=list)  # índices en la lista, en orden de pista

    @property
    def count(self):
        return len(self.indices)


class AlbumModel(QAbstractListModel):
    """Agrupa las canciones de la lista por álbum. Las que no tienen etiqueta de álbum van, si
    `showUnsorted`, a una entrada «Sin clasificar» al final (clave `UNSORTED_KEY`).

    En un perfil de tipo Podcast (`podcast`) agrupa por temporada (ver seasons.py), con los episodios
    por su número; los que no tienen temporada van siempre a «Sin temporada» (misma clave)."""

    revisionChanged = Signal()
    showUnsortedChanged = Signal()

    def __init__(self, playlist: PlaylistModel, covers: CoverProvider, parent=None):
        super().__init__(parent)
        self._playlist = playlist
        self._covers = covers
        self._albums: list[Album] = []
        self._by_key: dict[str, Album] = {}
        self._revision = 0
        self._show_unsorted = True
        self._podcast = False
        self._seasons = None          # temporadas asignadas a mano (Seasons)
        self._roots = lambda: []      # carpetas de la biblioteca
        self._seasons_by = BY_FOLDER  # temporadas por carpeta o por nombre (seasons.py)
        playlist.countChanged.connect(self.rebuild)

    def use_seasons(self, seasons, roots):
        """Lo que hace falta para agrupar por temporada: las asignadas a mano y las carpetas raíz."""
        self._seasons, self._roots = seasons, roots
        seasons.changed.connect(lambda: self._podcast and self.rebuild())

    def _set_seasons_by(self, by):
        if by != self._seasons_by:
            self._seasons_by = by
            if self._podcast:
                self.rebuild()

    def set_podcast(self, podcast: bool):
        if podcast != self._podcast:
            self._podcast = podcast
            self.rebuild()

    # --- modelo ---
    def rowCount(self, parent=QModelIndex()):
        return 0 if parent.isValid() else len(self._albums)

    def roleNames(self):
        return {Qt.ItemDataRole.UserRole + i: name.encode() for i, name in enumerate(_ROLES)}

    def data(self, index, role=Qt.ItemDataRole.DisplayRole):
        if not index.isValid() or role < Qt.ItemDataRole.UserRole:
            return None
        return getattr(self._albums[index.row()], _ROLES[role - Qt.ItemDataRole.UserRole])

    def _get_revision(self):
        return self._revision

    def _set_show_unsorted(self, show):
        if bool(show) != self._show_unsorted:
            self._show_unsorted = bool(show)
            self.showUnsortedChanged.emit()
            self.rebuild()

    revision = Property(int, _get_revision, notify=revisionChanged)
    count = Property(int, lambda self: len(self._albums), notify=revisionChanged)
    showUnsorted = Property(bool, lambda self: self._show_unsorted, _set_show_unsorted, notify=showUnsortedChanged)
    podcast = Property(bool, lambda self: self._podcast, notify=revisionChanged)  # temporadas en vez de álbumes
    seasonsBy = Property(str, lambda self: self._seasons_by, _set_seasons_by, notify=revisionChanged)
    # Álbumes o temporadas de verdad (sin contar «Sin clasificar» / «Sin temporada»)
    realCount = Property(int, lambda self: sum(a.key != UNSORTED_KEY for a in self._albums), notify=revisionChanged)

    # --- agrupación ---
    def _season_groups(self, tracks):
        """Temporadas: (grupos ordenados, índices sin temporada)."""
        roots = list(self._roots())
        groups: dict[str, Album] = {}
        order: dict[str, tuple] = {}
        loose = []
        for i, t in enumerate(tracks):
            found = season_of(t.path, roots, self._seasons.manual(t.path) if self._seasons else None,
                              self._seasons_by)
            if found is None:
                loose.append(i)
                continue
            key, title, n = found
            if key not in groups:
                groups[key] = Album(key=key, title=title)
                order[key] = (n, title.casefold())
            groups[key].indices.append(i)
        for album in groups.values():
            self._fill(album, tracks)
        return sorted(groups.values(), key=lambda a: order[a.key]), loose

    def _episode_order(self, tracks):
        def key(i):
            n = episode_in(os.path.splitext(os.path.basename(tracks[i].path))[0])
            return (n if n is not None else 1_000_000, tracks[i].title.casefold())
        return key

    def _fill(self, album, tracks):
        """Orden, artista, duración, portada y texto de búsqueda de un grupo."""
        if self._podcast:
            album.indices.sort(key=self._episode_order(tracks))
        else:
            album.indices.sort(key=lambda i: (tracks[i].disc_no, tracks[i].track_no or 9999,
                                              tracks[i].title.casefold()))
        members = [tracks[i] for i in album.indices]
        artists = {t.album_artist or t.artist for t in members} - {""}
        album.artist = artists.pop() if len(artists) == 1 else "Varios artistas" if artists else ""
        album.year = next((t.year for t in members if t.year), "")
        album.duration = sum(t.duration for t in members)
        album.cover = next((self._covers.url_for(t) for t in members if t.has_cover), "")
        album.search = normalize(" ".join([album.title, album.artist] + [t.title for t in members]))

    def rebuild(self):
        tracks = [self._playlist.at(i) for i in range(len(self._playlist))]
        if self._podcast:
            albums, unsorted = self._season_groups(tracks)
            groups = {a.key: a for a in albums}
            if unsorted:
                album = groups[UNSORTED_KEY] = Album(key=UNSORTED_KEY, title="Sin temporada", indices=unsorted)
                self._fill(album, tracks)
                albums.append(album)  # siempre la última
            self._publish(albums, groups)
            return

        groups: dict[str, Album] = {}
        unsorted = []
        for i, t in enumerate(tracks):
            found = album_key(t)
            if found is None:
                unsorted.append(i)
                continue
            key, title = found
            album = groups.get(key)
            if album is None:
                album = groups[key] = Album(key=key, title=title)
            album.indices.append(i)

        for album in groups.values():
            self._fill(album, tracks)

        albums = sorted(groups.values(), key=lambda a: (a.artist.casefold(), a.year, a.title.casefold()))
        if unsorted and self._show_unsorted:
            unsorted.sort(key=lambda i: tracks[i].title.casefold())
            members = [tracks[i] for i in unsorted]
            groups[UNSORTED_KEY] = Album(
                key=UNSORTED_KEY, title="Sin clasificar", indices=unsorted,
                duration=sum(t.duration for t in members),
                search=normalize(" ".join(["sin clasificar"] + [f"{t.title} {t.artist}" for t in members])))
            albums.append(groups[UNSORTED_KEY])  # siempre la última
        self._publish(albums, groups)

    def _publish(self, albums, groups):
        self.beginResetModel()
        self._albums = albums
        self._by_key = groups
        self.endResetModel()
        self._revision += 1
        self.revisionChanged.emit()

    # --- consultas ---
    def indices(self, key: str) -> list[int]:
        album = self._by_key.get(key)
        return list(album.indices) if album else []

    @Slot(str, result="QVariantMap")
    def info(self, key):
        album = self._by_key.get(key)
        if album is None:
            return {}
        return {name: getattr(album, name) for name in _ROLES}

    @Slot(str, result="QVariantList")
    def tracks(self, key):
        album = self._by_key.get(key)
        if album is None:
            return []
        result = []
        for i in album.indices:
            t = self._playlist.at(i)
            if self._podcast:  # el número de episodio, si el nombre lo dice
                number = episode_in(os.path.splitext(os.path.basename(t.path))[0]) or 0
            else:
                number = 0 if key == UNSORTED_KEY else t.track_no
            result.append({"index": i, "title": t.title, "artist": t.artist, "path": t.path,
                           "duration": t.duration, "trackNo": number, "discNo": t.disc_no})
        return result
