"""Ecualizador paramétrico: hasta 20 filtros con su frecuencia, ganancia y Q.

- `response_db()`: la curva (dB) de unos filtros. `equalizer.py` la suma a la del ecualizador gráfico y
  hace un solo filtro de audio con las dos: usar ambos a la vez no cuesta más.
- `parse()` / `to_text()`: el formato de texto de Equalizer APO, que es también el de AutoEQ y REW.
- `ParametricEq`: el estado que ve QML (`player.parametric`), sus presets y su guardado en el perfil.
"""
import json
import math
import re
from pathlib import Path

import numpy as np
from PySide6.QtCore import QFile, QFileInfo, QIODevice, QObject, QSettings, QTimer, QUrl, Property, Signal, Slot

import autoeq
from profiles import profile_settings

TYPES = ("PK", "LS", "HS", "LP", "HP", "NO", "BP")
WITH_GAIN = ("PK", "LS", "HS")  # en los demás la ganancia no cuenta
MAX_BANDS = 20
# nombre -> (por defecto, mínimo, máximo)
LIMITS = {"freq": (1000.0, 20.0, 20000.0), "gain": (0.0, -20.0, 20.0), "q": (0.71, 0.1, 10.0)}
PREAMP = (-24.0, 12.0)
FLOOR_DB = -120.0  # fondo de una muesca (el exacto sería -infinito)
MAX_NAME = 100  # letras del nombre de un preset
CUSTOM = "Personalizado"
MAX_FILE = 64 * 1024
PRESETS_KEY = "parametric/presets"  # los presets son de la app, no del perfil: sirven en todos

CURVE_HZ = np.geomspace(20, 20000, 240)


# ------------------------------------------------------------------- filtros
def _coefficients(kind: str, freq: float, gain: float, q: float, rate: int):
    """(b, a) de cada filtro: las fórmulas del «Audio EQ Cookbook» de R. Bristow-Johnson."""
    w0 = 2 * math.pi * min(freq, 0.49 * rate) / rate
    c, alpha = math.cos(w0), math.sin(w0) / (2 * q)
    a = 10 ** (gain / 40)
    if kind == "PK":
        return (1 + alpha * a, -2 * c, 1 - alpha * a), (1 + alpha / a, -2 * c, 1 - alpha / a)
    if kind in ("LS", "HS"):
        s = 1 if kind == "LS" else -1
        r = 2 * math.sqrt(a) * alpha
        return ((a * (a + 1 - s * (a - 1) * c + r), s * 2 * a * (a - 1 - s * (a + 1) * c),
                 a * (a + 1 - s * (a - 1) * c - r)),
                (a + 1 + s * (a - 1) * c + r, -s * 2 * (a - 1 + s * (a + 1) * c), a + 1 + s * (a - 1) * c - r))
    den = (1 + alpha, -2 * c, 1 - alpha)
    return {"LP": ((1 - c) / 2, 1 - c, (1 - c) / 2), "HP": ((1 + c) / 2, -1 - c, (1 + c) / 2),
            "NO": (1, -2 * c, 1), "BP": (alpha, 0, -alpha)}[kind], den


def active(bands) -> list[dict]:
    """Los filtros que cambian algo."""
    return [b for b in bands if b["enabled"] and (b["gain"] or b["type"] not in WITH_GAIN)]


def response_db(freqs: np.ndarray, bands, rate: int) -> np.ndarray:
    """Respuesta (dB) de los filtros activos, uno tras otro, en esas frecuencias."""
    z = np.exp(-2j * math.pi * np.minimum(freqs, rate / 2) / rate)
    total = np.zeros(len(freqs))
    for band in active(bands):
        b, a = _coefficients(band["type"], band["freq"], band["gain"], band["q"], rate)
        h = np.abs((b[0] + b[1] * z + b[2] * z * z) / (a[0] + a[1] * z + a[2] * z * z))
        total += np.maximum(20 * np.log10(np.maximum(h, 1e-9)), FLOOR_DB)
    return np.maximum(total, FLOOR_DB)


def ring_s(bands) -> float:
    """Cuánto resuena el filtro más estrecho (constante de tiempo, en segundos)."""
    return max((b["q"] / (math.pi * b["freq"]) for b in active(bands)), default=0.0)


# -------------------------------------------------------------------- limpieza
def _number(value, low: float, high: float, default: float) -> float:
    try:
        value = float(value)
    except (TypeError, ValueError):
        return default
    return max(low, min(high, value)) if math.isfinite(value) else default


def clean_band(raw) -> dict | None:
    if not isinstance(raw, dict) or raw.get("type") not in TYPES:
        return None
    band = {name: round(_number(raw.get(name), low, high, default), 3)
            for name, (default, low, high) in LIMITS.items()}
    return {"type": raw["type"], "enabled": bool(raw.get("enabled", True)), **band}


def clean_preamp(value) -> float:
    return round(_number(value, *PREAMP, 0.0), 2)


def clean_bands(raw) -> list[dict]:
    """Lista de filtros válida a partir de un JSON (texto o ya leído); lo que no se entienda se descarta."""
    if isinstance(raw, str):
        try:
            raw = json.loads(raw)
        except ValueError:
            return []
    bands = [clean_band(b) for b in raw] if isinstance(raw, list) else []
    return [b for b in bands if b is not None][:MAX_BANDS]


# ------------------------------------------------------- texto (Equalizer APO)
_KINDS = {"PK": "PK", "PEQ": "PK", "MODAL": "PK", "LS": "LS", "LSC": "LS", "LSQ": "LS", "HS": "HS", "HSC": "HS",
          "HSQ": "HS", "LP": "LP", "LPQ": "LP", "HP": "HP", "HPQ": "HP", "NO": "NO", "BP": "BP"}
_NAMES = {"LS": "LSC", "HS": "HSC", "LP": "LPQ", "HP": "HPQ"}
_NUM = r"([+-]?\d[\d.,]*)"
_FILTER = re.compile(r"\s*Filter\s*\d*\s*:\s*(ON|OFF)\s+(\w+)(.*)", re.IGNORECASE)
_PREAMP = re.compile(rf"\s*Preamp\s*:\s*{_NUM}\s*dB", re.IGNORECASE)
_CHANNEL = re.compile(r"\s*Channel\s*:\s*(.+)", re.IGNORECASE)


def _value(pattern: str, text: str) -> float | None:
    m = re.search(pattern, text, re.IGNORECASE)
    if m is None:
        return None
    number = m.group(1)
    # «1,234.5» (miles) o «63,5» (coma decimal)
    number = number.replace(",", "") if "." in number else number.replace(",", ".")
    try:
        return float(number)
    except ValueError:
        return None


def parse(text: str) -> tuple[float, list[dict], int]:
    """(preamp, filtros, cuántos no se pudieron leer). ValueError, con el motivo, si no sirve."""
    preamp, bands, skipped = 0.0, [], 0
    for line in text.splitlines():
        channel = _CHANNEL.match(line)
        if channel and channel.group(1).strip().lower() != "all":
            raise ValueError("El archivo tiene filtros distintos para cada canal, y Nómada aplica los mismos a los dos.")
        if _PREAMP.match(line):
            preamp += _value(rf"Preamp\s*:\s*{_NUM}", line) or 0.0
            continue
        m = _FILTER.match(line)
        if m is None or m.group(2).upper() == "NONE":  # REW: «ON None» es un hueco vacío
            continue
        state, name, rest = m.groups()
        kind, freq = _KINDS.get(name.upper()), _value(rf"\bFc\s+{_NUM}\s*Hz", rest)
        # «LS 6dB», «LSC 10 dB»: pendiente en vez de Q. Leerlos a medias daría otra curva
        if kind is None or freq is None or re.match(r"\s*[\d.,]+\s*dB", rest, re.IGNORECASE) or re.search(r"\bBW\b", rest):
            skipped += 1
            continue
        q = _value(rf"\bQ\s+{_NUM}", rest)
        bands.append(clean_band({"type": kind, "enabled": state.upper() == "ON", "freq": freq, "q": q,
                                 "gain": _value(rf"\bGain\s+{_NUM}\s*dB", rest) or 0.0}))
    if not bands:
        raise ValueError("El archivo no tiene filtros paramétricos que Nómada pueda leer.")
    skipped += max(0, len(bands) - MAX_BANDS)
    return clean_preamp(preamp), bands[:MAX_BANDS], skipped


def to_text(preamp: float, bands) -> str:
    lines = [f"Preamp: {preamp:g} dB"]
    for i, b in enumerate(bands, 1):
        gain = f" Gain {b['gain']:g} dB" if b["type"] in WITH_GAIN else ""
        lines.append(f"Filter {i}: {'ON' if b['enabled'] else 'OFF'} {_NAMES.get(b['type'], b['type'])} "
                     f"Fc {b['freq']:.10g} Hz{gain} Q {b['q']:g}")
    return "\n".join(lines) + "\n"


def _file(url: str) -> QFile:
    """Con QFile y no con `open`: también abre los `content://` que da el selector de Android."""
    u = QUrl(url)
    return QFile(u.toLocalFile() if u.isLocalFile() else url)


# --------------------------------------------------------------------- objeto
class ParametricEq(QObject):
    """Expuesto a QML como `player.parametric`. Los filtros se piden con `bands[i]` y se cambian con `setBand`."""

    changed = Signal()
    presetsChanged = Signal()
    curveChanged = Signal()  # también al cambiar el ecualizador gráfico: la curva es la de los dos

    def __init__(self, equalizer, parent=None):
        super().__init__(parent)
        self._equalizer = equalizer
        # Mientras se arrastra un control: rediseñar el filtro y la curva como mucho cada 30 ms
        self._apply_timer = QTimer(self, singleShot=True, interval=30)
        self._apply_timer.timeout.connect(self._apply)
        self._presets = self._read_presets()
        equalizer.changed.connect(self.curveChanged)
        self.reload()

    @Slot()
    def reload(self):
        """Los ajustes del perfil activo."""
        s = profile_settings()
        self._enabled = s.value("peq/enabled", False, type=bool)
        self._preamp = clean_preamp(s.value("peq/preamp", 0.0))
        self._bands = clean_bands(s.value("peq/bands", "[]", type=str))
        self._apply_timer.stop()
        self._apply()
        self.changed.emit()

    def _apply(self):
        self._equalizer.filter.set_parametric(self._enabled, self._preamp, self._bands)
        self.curveChanged.emit()

    def _touch(self):
        s = profile_settings()
        s.setValue("peq/enabled", self._enabled)
        s.setValue("peq/preamp", self._preamp)
        s.setValue("peq/bands", json.dumps(self._bands))
        self.changed.emit()
        if not self._apply_timer.isActive():
            self._apply_timer.start()

    def is_active(self) -> bool:
        return self._enabled and bool(self._preamp or active(self._bands))

    # ----------------------------------------------------------------- filtros
    @Slot()
    def addBand(self):
        if len(self._bands) < MAX_BANDS:
            self._bands = self._bands + [clean_band({"type": "PK", "q": 1.0})]
            self._enabled = True
            self._touch()

    @Slot(int)
    def removeBand(self, i: int):
        if 0 <= i < len(self._bands):
            self._bands = self._bands[:i] + self._bands[i + 1:]
            self._touch()

    @Slot(int, str, "QVariant")
    def setBand(self, i: int, key: str, value):
        """Cambia `type`, `enabled`, `freq`, `gain` o `q` de un filtro (dentro de sus límites)."""
        if not 0 <= i < len(self._bands) or key not in self._bands[i]:
            return
        band = clean_band({**self._bands[i], key: value})
        if band is not None and band != self._bands[i]:
            self._bands = self._bands[:i] + [band] + self._bands[i + 1:]
            self._touch()

    @Slot()
    def clear(self):
        self._bands, self._preamp = [], 0.0
        self._touch()

    @Slot()
    def autoPreamp(self):
        """El preamplificador que deja el realce más alto en 0 dB: así los filtros no hacen saturar."""
        freqs = np.geomspace(10, 24000, 4000)
        peak = float(response_db(freqs, self._bands, self._equalizer.filter.rate).max())
        self._set_preamp(-math.ceil(max(0.0, peak) * 10 - 1e-6) / 10)

    # ----------------------------------------------------------------- presets
    def _read_presets(self) -> dict:
        try:
            raw = json.loads(QSettings().value(PRESETS_KEY, "{}", type=str))
            return {str(name): (clean_preamp(p.get("preamp")), clean_bands(p.get("bands"))) for name, p in raw.items()}
        except (ValueError, AttributeError):
            return {}

    def _save_presets(self):
        QSettings().setValue(PRESETS_KEY, json.dumps(
            {name: {"preamp": preamp, "bands": bands} for name, (preamp, bands) in self._presets.items()}))
        self.presetsChanged.emit()
        self.changed.emit()  # `preset` puede haber cambiado

    @Slot(str)
    def applyPreset(self, name: str):
        if name in self._presets:
            self._preamp, self._bands = self._presets[name]
            self._enabled = True
            self._touch()

    @Slot(str, result=bool)
    def savePreset(self, name: str) -> bool:
        """Guarda lo que hay con ese nombre (si ya existe, lo reemplaza)."""
        name = " ".join(name.split())[:MAX_NAME]
        if not name or name == CUSTOM:
            return False
        self._presets[name] = (self._preamp, self._bands)
        self._save_presets()
        return True

    @Slot(str)
    def removePreset(self, name: str):
        if self._presets.pop(name, None) is not None:
            self._save_presets()

    @Slot(str, result="QVariantMap")
    def importFile(self, url: str) -> dict:
        """Aplica un archivo de Equalizer APO, AutoEQ o REW y lo guarda como preset con su nombre.
        Devuelve {name, skipped} o {error: motivo}."""
        file = _file(url)
        if not file.open(QIODevice.OpenModeFlag.ReadOnly):
            return {"error": "No se pudo leer el archivo."}
        data = bytes(file.read(MAX_FILE + 1))
        file.close()
        if len(data) > MAX_FILE:
            return {"error": "El archivo es demasiado grande para ser de filtros."}
        try:
            preamp, bands, skipped = parse(data.decode("utf-8-sig", errors="replace"))
        except ValueError as e:
            return {"error": str(e)}
        stem = Path(QFileInfo(file.fileName()).fileName()).stem
        name = re.sub(r"\s*Parametric\s*EQ$", "", stem, flags=re.IGNORECASE).strip() or "Importado"
        return {"name": self._adopt(name, preamp, bands), "skipped": skipped}

    def _adopt(self, base: str, preamp: float, bands: list[dict]) -> str:
        """Aplica unos filtros y los guarda como preset; si ya hay otro distinto con ese nombre, lo numera."""
        base = " ".join(base.split())[:MAX_NAME - 6]
        name, n = base, 2
        while name == CUSTOM or self._presets.get(name, (preamp, bands)) != (preamp, bands):
            name, n = f"{base} ({n})", n + 1
        self._preamp, self._bands, self._enabled = preamp, bands, True
        self._touch()
        self.savePreset(name)
        return name

    # --------------------------------------------------- audífonos (autoeq.py)
    @Slot(result=int)
    def headphonesCount(self) -> int:
        return autoeq.count()

    @Slot(str, result="QVariantMap")
    def searchHeadphones(self, text: str) -> dict:
        """{items: [{id, name, source, rig, form, recommended}], total}"""
        items, total = autoeq.search(text)
        return {"items": items, "total": total}

    @Slot(int, result=str)
    def applyHeadphones(self, i: int) -> str:
        """Aplica la corrección de un resultado y la guarda como preset. Devuelve su nombre ("" si no existe)."""
        found = autoeq.profile(i)
        if found is None:
            return ""
        name, source, preamp, bands = found
        return self._adopt(f"{name} ({source})", preamp, bands)

    @Slot(str, result=bool)
    def exportFile(self, url: str) -> bool:
        file, data = _file(url), to_text(self._preamp, self._bands).encode()
        mode = QIODevice.OpenModeFlag.WriteOnly | QIODevice.OpenModeFlag.Truncate
        if not file.open(mode):
            return False
        ok = file.write(data) == len(data) and file.flush()
        file.close()
        return ok

    # -------------------------------------------------------------- propiedades
    def _set_enabled(self, value):
        if bool(value) != self._enabled:
            self._enabled = bool(value)
            self._touch()

    def _set_preamp(self, value):
        value = clean_preamp(value)
        if value != self._preamp:
            self._preamp = value
            self._touch()

    def _get_preset(self) -> str:
        now = (self._preamp, self._bands)
        return next((name for name, content in self._presets.items() if content == now), CUSTOM)

    def _get_curve(self) -> list[float]:
        """Lo que hacen juntos los dos ecualizadores (los que estén activados), en `CURVE_HZ`."""
        return [round(float(v), 2) for v in self._equalizer.filter.curve_db(CURVE_HZ)]

    enabled = Property(bool, lambda self: self._enabled, _set_enabled, notify=changed)
    preamp = Property(float, lambda self: self._preamp, _set_preamp, notify=changed)
    bands = Property("QVariantList", lambda self: self._bands, notify=changed)
    count = Property(int, lambda self: len(self._bands), notify=changed)
    maxBands = Property(int, lambda self: MAX_BANDS, constant=True)
    preset = Property(str, _get_preset, notify=changed)
    presets = Property("QVariantList", lambda self: sorted(self._presets, key=str.casefold), notify=presetsChanged)
    curve = Property("QVariantList", _get_curve, notify=curveChanged)
