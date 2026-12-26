"""Perfiles de corrección para audífonos del proyecto AutoEQ, incluidos en Nómada (`autoeq.txt`, que genera
update_autoeq.py). Se leen al buscar por primera vez, no al abrir la app.

Una línea por perfil, con tabuladores: modelo, quién lo midió, equipo y tipo, 1 si es la medición que AutoEQ
recomienda para ese modelo, preamplificador y filtros («PK 105 -2.3 0.7», separados por «;»).
"""
import re
import unicodedata
from functools import cache
from pathlib import Path

FILE = Path(__file__).parent / "autoeq.txt"
MAX_RESULTS = 100
_FORMS = {"over-ear": "De diadema", "in-ear": "In-ear", "earbud": "De botón"}


def to_line(name: str, source: str, kind: str, recommended: bool, preamp: float, bands: list[dict]) -> str:
    filters = ";".join(f"{b['type']} {b['freq']:g} {b['gain']:g} {b['q']:g}" for b in bands)
    return "\t".join((name, source, kind, str(int(recommended)), f"{preamp:g}", filters))


def _plain(text: str) -> str:
    """Sin acentos, espacios ni signos: «hd600» encuentra «HD 600»."""
    text = unicodedata.normalize("NFKD", text.casefold())
    return "".join(c for c in text if c.isalnum())


@cache
def _load() -> list[tuple[str, list[str]]]:
    """(modelo sin espacios ni signos, columnas) de cada perfil."""
    try:
        lines = FILE.read_text("utf-8").splitlines()
    except OSError:
        return []
    rows = [line.split("\t") for line in lines if line and not line.startswith("#")]
    return [(_plain(row[0]), row) for row in rows]


def _starts_word(name: str, text: str) -> bool:
    return any(_plain(name[m.start():]).startswith(text) for m in re.finditer(r"\w+", name))


def count() -> int:
    return len(_load())


def search(text: str) -> tuple[list[dict], int]:
    """(los mejores resultados, cuántos hay): modelos con todas las palabras. Primero los que tienen la
    primera al empezar una palabra («hd600»: HD 600 antes que AH-D600) y los nombres más cortos; de un mismo
    modelo, la medición recomendada."""
    words = [w for w in map(_plain, re.split(r"\s+", text)) if w]
    if not words:
        return [], 0
    found = [(not _starts_word(row[0], words[0]), len(name), name, row[3] != "1", row[1], i)
             for i, (name, row) in enumerate(_load()) if all(w in name for w in words)]
    out = []
    for *_, i in sorted(found)[:MAX_RESULTS]:
        name, source, kind, recommended = _load()[i][1][:4]
        rig, _, form = kind.rpartition(" ")
        out.append({"id": i, "name": name, "source": source, "rig": rig, "form": _FORMS.get(form, form),
                    "recommended": recommended == "1"})
    return out, len(found)


def profile(i: int) -> tuple[str, str, float, list[dict]] | None:
    """(modelo, quién lo midió, preamplificador, filtros) de un resultado de `search`."""
    if not 0 <= i < count():
        return None
    import parametric  # aquí: parametric.py importa este módulo

    name, source, _, _, preamp, filters = _load()[i][1]
    bands = [dict(zip(("type", "freq", "gain", "q"), f.split(" "))) for f in filters.split(";") if f]
    return name, source, parametric.clean_preamp(preamp), parametric.clean_bands(bands)
