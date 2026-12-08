"""Temporadas de los podcasts (perfiles de tipo Podcast), sin necesitar etiquetas.

Dos formas (ajuste `seasonsBy` de cada perfil):
- "folder" (por defecto): cada carpeta con episodios es una temporada, con su nombre.
- "name": la temporada sale de lo que dice el nombre. Por orden:
1. de lo que se asignó a mano («Mover a temporada…»; se guarda en `temporadas.json`, el archivo no se toca),
2. de su subcarpeta, si no está suelto en la carpeta de la biblioteca («Temporada 3», «T3» o cualquier nombre),
3. del nombre del archivo («T3», «S03», «Temporada 3», «Season 3»),
4. del nombre de la carpeta de la biblioteca en la que está suelto («Toy Aburrido _ Temporada 3»).
Si no hay nada, va a «Sin temporada». El número de episodio («EP.27», «E05», «Cap. 4», «Episodio 12»)
ordena los episodios dentro de cada temporada.
"""
import json
import os
import re

from PySide6.QtCore import QObject, QStandardPaths, Property, Signal, Slot

# «Temporada 3», «Temp. 3», «Season 03»: con o sin espacio
_SEASON_WORD = re.compile(r"(?<![^\W\d_])(?:temporada|temp\.?|season)\s*0*(\d{1,3})(?!\d)", re.IGNORECASE)
# «T3», «S03», «S03E05»: solo en mayúscula y pegado al número (una «s» suelta no es una temporada)
_SEASON_LETTER = re.compile(r"(?<![^\W\d_])[TS]0*(\d{1,2})(?=E\d|(?![^\W_]))")
# «EP.27», «Ep 3», «Episodio 12», «Capítulo 4», «Cap. 4», «#12» y la «E05» de «S03E05»
_EPISODE = re.compile(r"(?<![^\W\d_])(?:episodio|episode|cap[ií]tulo|cap\.?|ep\.?)\s*0*(\d{1,4})(?!\d)"
                      r"|(?<=\d)E0*(\d{1,4})(?!\d)|#0*(\d{1,4})(?!\d)", re.IGNORECASE)


def season_in(text: str) -> int | None:
    """Número de temporada escrito en un nombre (de archivo o de carpeta), o None."""
    m = _SEASON_WORD.search(text) or _SEASON_LETTER.search(text)
    return int(m.group(1)) if m else None


def episode_in(text: str) -> int | None:
    m = _EPISODE.search(text)
    return int(next(g for g in m.groups() if g)) if m else None


BY_FOLDER, BY_NAME = "folder", "name"


def season_of(path: str, roots: list[str], manual: int | None = None,
              by: str = BY_NAME) -> tuple[str, str, int] | None:
    """(clave, título, número para ordenar) de la temporada de un episodio, o None = «Sin temporada».
    `roots`: las carpetas de la biblioteca; un episodio suelto en una de ellas no está en una subcarpeta.
    La asignada a mano (`manual`) manda en las dos formas."""
    if manual:
        return f"season|{manual}", f"Temporada {manual}", manual
    # normpath: en la lista hay rutas con «/» y con «\» de la misma carpeta
    folder = os.path.normpath(os.path.dirname(os.path.abspath(path)))
    if by == BY_FOLDER:
        return f"dir|{os.path.normcase(folder)}", os.path.basename(folder) or folder, 0
    loose = any(os.path.normcase(folder) == os.path.normcase(os.path.abspath(r)) for r in roots)
    if not loose and roots:
        name = os.path.basename(folder)
        n = season_in(name) or (int(name) if name.isdigit() else None)
        if n:
            return f"season|{n}", f"Temporada {n}", n
        return f"dir|{os.path.normcase(folder)}", name, 10_000  # una carpeta con otro nombre: tras las numeradas
    n = season_in(os.path.splitext(os.path.basename(path))[0]) or (season_in(os.path.basename(folder)) if loose else None)
    return (f"season|{n}", f"Temporada {n}", n) if n else None


class Seasons(QObject):
    """Temporadas asignadas a mano: {ruta: número}. Expuesto a QML como `player.seasons`."""

    changed = Signal()

    def __init__(self, folder: str | None = None, parent=None):
        super().__init__(parent)
        if folder is None:
            folder = QStandardPaths.writableLocation(QStandardPaths.StandardLocation.AppDataLocation)
        self._file = os.path.join(folder, "temporadas.json")
        self._manual: dict[str, int] = {}
        try:
            with open(self._file, encoding="utf-8") as f:
                self._manual = {p: n for p, n in json.load(f).items()
                                if isinstance(n, int) and not isinstance(n, bool) and n > 0}
        except (OSError, ValueError, AttributeError):
            pass

    def _save(self):
        os.makedirs(os.path.dirname(self._file), exist_ok=True)
        tmp = self._file + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self._manual, f, ensure_ascii=False)
        os.replace(tmp, self._file)

    def manual(self, path: str) -> int | None:
        return self._manual.get(path)

    @Slot(str, result=int)
    def assigned(self, path: str) -> int:
        """La temporada asignada a mano (0 = ninguna)."""
        return self._manual.get(path, 0)

    @Slot(str, result=int)
    def detected(self, path: str) -> int:
        """El número de temporada que dice el nombre del archivo (0 = ninguno): para proponerlo."""
        return season_in(os.path.splitext(os.path.basename(path))[0]) or 0

    @Slot("QStringList", int)
    def assign(self, paths: list[str], season: int):
        """Asigna esa temporada (0 = quitar la asignación: vuelve a la carpeta o al nombre)."""
        for path in paths:
            if season > 0:
                self._manual[path] = int(season)
            else:
                self._manual.pop(path, None)
        self._save()
        self.changed.emit()

    count = Property(int, lambda self: len(self._manual), notify=changed)
