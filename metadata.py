import base64
import math
import os
import re
from dataclasses import dataclass
from pathlib import Path

from mutagen import File as MutagenFile
from mutagen.flac import Picture

AUDIO_EXTENSIONS = {
    ".mp3", ".flac", ".ogg", ".oga", ".opus", ".m4a", ".mp4",
    ".aac", ".wav", ".wma", ".aiff", ".aif",
}

# Canciones de un servidor Navidrome (`navidrome.py`): su «ruta» es navidrome:<álbum>/<canción>
REMOTE_PREFIX = "navidrome:"


def is_remote(path: str) -> bool:
    return path.startswith(REMOTE_PREFIX)


@dataclass(frozen=True)
class Track:
    path: str
    title: str
    artist: str
    album: str
    album_artist: str
    year: str
    track_no: int
    disc_no: int
    duration: int  # milisegundos
    has_cover: bool
    genre: str = ""  # tal cual la etiqueta («Rock; Pop»): `genres()` lo separa


def _first(tags, key: str) -> str:
    try:
        value = tags.get(key)
    except Exception:
        return ""
    return str(value[0]).strip() if value else ""


def _number(text: str) -> int:
    """'3/12' -> 3"""
    m = re.match(r"\s*(\d+)", text)
    return int(m.group(1)) if m else 0


# Para WAV/AIFF mutagen no ofrece modo "easy": se leen los marcos ID3 directamente.
_ID3_FRAMES = {"title": "TIT2", "artist": "TPE1", "album": "TALB", "albumartist": "TPE2",
               "date": "TDRC", "tracknumber": "TRCK", "discnumber": "TPOS", "genre": "TCON"}


def _id3_text(tags, frame_id: str) -> str:
    frame = tags.get(frame_id)
    if frame_id == "TCON" and frame is not None:  # «(17)» -> «Rock»
        return "; ".join(g.strip() for g in frame.genres if g.strip())
    return str(frame.text[0]).strip() if frame is not None and frame.text else ""


def read_track(path: str) -> Track:
    tags = {}
    duration = 0
    try:
        audio = MutagenFile(path, easy=True)
    except Exception:
        audio = None
    if audio is not None:
        duration = int(getattr(audio.info, "length", 0) * 1000)
        if audio.tags:
            if hasattr(audio.tags, "getall"):
                tags = {k: _id3_text(audio.tags, f) for k, f in _ID3_FRAMES.items()}
            else:
                tags = {k: _first(audio.tags, k) for k in _ID3_FRAMES}
    return Track(
        path=path,
        title=tags.get("title") or Path(path).stem,
        artist=tags.get("artist", ""),  # vacío, no «Artista desconocido»: no se agrupa por un valor inventado
        album=tags.get("album", ""),
        album_artist=tags.get("albumartist", ""),
        year=tags.get("date", "")[:4],
        track_no=_number(tags.get("tracknumber", "")),
        disc_no=_number(tags.get("discnumber", "")),
        duration=duration,
        # Reusar el archivo ya abierto; los envoltorios "Easy" (MP3/MP4) ocultan la carátula
        has_cover=(read_cover(path) if audio is None or type(audio).__name__.startswith("Easy")
                   else _cover_from(audio)) is not None,
        genre=tags.get("genre", ""),
    )


_GENRE_SPLIT = re.compile(r"\s*[;,/|]\s*")


def genres(track: Track) -> set[str]:
    """Géneros de la canción, en minúsculas («Rock; Pop» -> {"rock", "pop"})."""
    return {g.casefold() for g in _GENRE_SPLIT.split(track.genre) if g}


def read_cover(path: str) -> bytes | None:
    """Devuelve los bytes de la carátula embebida, o None."""
    if is_remote(path):
        from navidrome import read_cover as remote_cover
        return remote_cover(path)
    try:
        audio = MutagenFile(path)
    except Exception:
        return None
    return _cover_from(audio) if audio is not None else None


def _cover_from(audio) -> bytes | None:
    try:
        pictures = getattr(audio, "pictures", None)  # FLAC
        if pictures:
            return pictures[0].data
        tags = audio.tags
        if not tags:
            return None
        if hasattr(tags, "getall"):  # ID3 (MP3, WAV, AIFF)
            frames = tags.getall("APIC")
            front = [f for f in frames if f.type == 3]
            return (front or frames)[0].data if frames else None
        covr = tags.get("covr")  # MP4 / M4A
        if covr:
            return bytes(covr[0])
        blocks = tags.get("metadata_block_picture")  # Ogg Vorbis / Opus
        if blocks:
            return Picture(base64.b64decode(blocks[0])).data
    except Exception:
        return None
    return None


# ------------------------------------------------------------------- letras
_LRC_TIME = re.compile(r"\[(\d+):(\d{1,2}(?:[.:]\d{1,3})?)\]")
_LRC_OFFSET = re.compile(r"\[offset:\s*([+-]?\d+)\s*\]", re.IGNORECASE)
_LRC_WORD_TIME = re.compile(r"<\d+:\d+(?:[.:]\d+)?>")
_LRC_VOICE = re.compile(r"^v\d+:\s*")  # marca de voz/cantante ("v1:", "v2:") de algunos LRC

Lyrics = list[tuple[int, str]]  # (milisegundos o -1 si no está sincronizada, texto)


def parse_lrc(text: str) -> Lyrics:
    """Convierte texto LRC en [(ms, línea)]. Devuelve [] si no tiene marcas de tiempo."""
    offset = 0
    lines = []
    for raw in text.splitlines():
        raw = raw.strip()
        m = _LRC_OFFSET.match(raw)
        if m:
            offset = int(m.group(1))
            continue
        times, pos = [], 0
        while m := _LRC_TIME.match(raw, pos):
            minutes, seconds = int(m.group(1)), float(m.group(2).replace(":", "."))
            times.append(int(minutes * 60000 + seconds * 1000))
            pos = m.end()
        lyric = _LRC_VOICE.sub("", _LRC_WORD_TIME.sub("", raw[pos:]).strip())
        lines += [(max(0, t - offset), lyric) for t in times]
    return sorted(lines, key=lambda line: line[0])


def _read_text_file(path: Path) -> str | None:
    for encoding in ("utf-8-sig", "cp1252"):
        try:
            return path.read_text(encoding=encoding)
        except UnicodeDecodeError:
            continue
        except OSError:
            return None
    return None


def _embedded_lyrics(path: str) -> tuple[str | None, Lyrics]:
    """Devuelve (texto, líneas_sincronizadas) de las etiquetas del archivo."""
    try:
        audio = MutagenFile(path)
        tags = audio.tags if audio is not None else None
        if not tags:
            return None, []
        if hasattr(tags, "getall"):  # ID3
            for frame in tags.getall("SYLT"):
                if frame.format == 2 and frame.text:  # marcas en milisegundos
                    return None, sorted((t, s.strip()) for s, t in frame.text)
            uslt = tags.getall("USLT")
            return (uslt[0].text if uslt else None), []
        for key in ("\xa9lyr", "lyrics", "syncedlyrics", "unsyncedlyrics"):  # MP4 / Vorbis (FLAC, OGG)
            try:
                value = tags.get(key)
            except ValueError:  # p. ej. "©lyr" no es una clave válida en Vorbis
                continue
            if value:
                return str(value[0]), []
    except Exception:
        pass
    return None, []


def read_lyrics(path: str) -> tuple[Lyrics, bool]:
    """Busca un .lrc junto al archivo y, si no hay, la letra incrustada.
    Devuelve (líneas, sincronizada). Las de Navidrome se piden al servidor (`navidrome.fetch_lyrics`)."""
    if is_remote(path):
        return [], False
    lrc = Path(path).with_suffix(".lrc")
    text = _read_text_file(lrc) if lrc.is_file() else None
    if text is None:
        text, synced = _embedded_lyrics(path)
        if synced:
            return synced, True
    if not text or not text.strip():
        return [], False
    synced = parse_lrc(text)
    if synced:
        return synced, True
    return [(-1, line.rstrip()) for line in text.strip().splitlines()], False


# ------------------------------------------------------------ calidad de audio
_LOSSLESS = {"FLAC", "WAV", "AIFF", "ALAC", "WavPack", "APE", "TTA"}
_FORMAT_BY_CLASS = {
    "FLAC": "FLAC", "MP3": "MP3", "EasyMP3": "MP3", "OggVorbis": "Vorbis", "OggOpus": "Opus",
    "OggFLAC": "FLAC", "WAVE": "WAV", "AIFF": "AIFF", "ASF": "WMA", "WavPack": "WavPack",
    "MonkeysAudio": "APE", "TrueAudio": "TTA", "AAC": "AAC",
}


def _format_name(audio, path: str) -> tuple[str, str]:
    """Devuelve (formato, descripción del códec)."""
    name = type(audio).__name__ if audio is not None else ""
    if name in ("MP4", "EasyMP4"):
        codec = getattr(audio.info, "codec", "") or ""
        desc = getattr(audio.info, "codec_description", "") or ""
        return ("ALAC" if codec == "alac" else "AAC"), desc
    if name in ("MP3", "EasyMP3"):
        info = audio.info
        return "MP3", f"MPEG-{info.version:g} Layer {info.layer}"
    fmt = _FORMAT_BY_CLASS.get(name) or Path(path).suffix.lstrip(".").upper() or "Desconocido"
    return fmt, ""


def _tag_text(value) -> str:
    if isinstance(value, list):
        value = value[0] if value else ""
    if isinstance(value, bytes):  # MP4 freeform
        value = value.decode("utf-8", "replace")
    return str(value)


def _tag_number(text: str) -> float | None:
    m = re.match(r"\s*([+-]?\d+(?:\.\d+)?)", text)
    return float(m.group(1)) if m else None


REPLAYGAIN_LUFS = -18.0  # referencia de ReplayGain 2.0 (como loudness.REFERENCE_LUFS, sin importar numpy)


def _loudness_tags(audio) -> tuple[float | None, float | None]:
    """(ganancia de pista en dB tal cual la etiqueta, pico lineal) de ReplayGain, o R128 en Opus."""
    try:
        # ID3 "TXXX:replaygain_track_gain", MP4 "----:com.apple.iTunes:replaygain_track_gain", Vorbis "replaygain_track_gain"
        tags = {str(k).rsplit(":", 1)[-1].lower(): _tag_text(v) for k, v in audio.tags.items()}
    except Exception:
        return None, None
    gain = _tag_number(tags.get("replaygain_track_gain", ""))
    if gain is None:
        r128 = _tag_number(tags.get("r128_track_gain", ""))  # Q7.8 respecto a -23 LUFS; ReplayGain usa ~-18
        gain = None if r128 is None else r128 / 256 + 5
    return gain, _tag_number(tags.get("replaygain_track_peak", ""))


def capped_gain(gain: float | None, peak: float | None) -> float | None:
    """La ganancia, limitada por el pico para no saturar."""
    if gain is not None and peak:
        gain = min(gain, -20 * math.log10(peak))
    return gain


def replaygain(audio) -> float | None:
    """Ganancia de pista en dB (ReplayGain, o R128 en Opus), limitada por el pico para no saturar."""
    return capped_gain(*_loudness_tags(audio))


def _khz(sample_rate: int) -> str:
    return f"{sample_rate / 1000:g} kHz"


def _duration(ms: int) -> str:
    s = ms // 1000
    return f"{s // 3600}:{s // 60 % 60:02d}:{s % 60:02d}" if s >= 3600 else f"{s // 60}:{s % 60:02d}"


def read_audio_info(track: Track) -> dict:
    """Datos técnicos de la canción, listos para mostrar."""
    path = track.path
    if is_remote(path):
        from navidrome import audio_info
        return audio_info(track)
    try:
        audio = MutagenFile(path)
    except Exception:
        audio = None
    info = audio.info if audio is not None else None
    fmt, codec = _format_name(audio, path)

    sample_rate = getattr(info, "sample_rate", 0) or (48000 if fmt == "Opus" else 0)
    bits = getattr(info, "bits_per_sample", 0) or 0
    channels = getattr(info, "channels", 0) or 0
    try:
        size = os.path.getsize(path)
    except OSError:
        size = 0
    bitrate = getattr(info, "bitrate", 0) or 0  # bits por segundo
    if not bitrate and size and track.duration:
        bitrate = int(size * 8 * 1000 / track.duration)
    mode = getattr(info, "bitrate_mode", None)
    mode = {1: "CBR", 2: "VBR", 3: "ABR"}.get(int(mode), "") if mode is not None else ""
    raw_gain, peak = _loudness_tags(audio) if audio is not None else (None, None)
    return audio_info_dict(track, fmt, codec, sample_rate, bits, channels, bitrate, mode, size, raw_gain,
                           os.path.normpath(path), os.path.dirname(os.path.abspath(path)), peak)


def _db(value: float, unit: str) -> str:
    return f"{value:+.1f} {unit}".replace(".", ",")


def audio_info_dict(track: Track, fmt: str, codec: str, sample_rate: int, bits: int, channels: int, bitrate: int,
                    mode: str, size: int, raw_gain: float | None, location: str, folder: str,
                    peak: float | None = None) -> dict:
    """Lo que muestra «Información» y la etiqueta de calidad (`folder` = "": sin botón para abrirla).

    `raw_gain` y `peak` son los de las etiquetas ReplayGain (ganancia en dB sin limitar, pico lineal):
    de ellos salen la sonoridad, el pico y la ganancia que se aplica (`gain`, limitada por el pico)."""
    gain = capped_gain(raw_gain, peak)
    lossless = fmt in _LOSSLESS
    hires = lossless and (bits > 16 or sample_rate > 48000)
    tag = "HI-RES" if hires else "LOSSLESS" if lossless else ""

    if lossless and bits and sample_rate:
        badge = f"{fmt} · {bits} bit / {_khz(sample_rate)}"
    else:
        parts = [fmt]
        if bitrate:
            parts.append(f"{round(bitrate / 1000)} kbps")
        if sample_rate:
            parts.append(_khz(sample_rate))
        badge = " · ".join(parts)

    quality = " · ".join(p for p in (f"{bits} bit" if bits else "", _khz(sample_rate) if sample_rate else "") if p)
    channel_text = {1: "Mono", 2: "Estéreo"}.get(channels, f"{channels} canales" if channels else "")
    rows = [
        ("Título", track.title),
        ("Artista", track.artist),
        ("Álbum", track.album),
        ("Artista del álbum", track.album_artist if track.album_artist != track.artist else ""),
        ("Año", track.year),
        ("Pista", str(track.track_no) if track.track_no else ""),
        ("Formato", f"{fmt} ({codec})" if codec else fmt),
        ("Tipo", "Hi-Res (alta resolución)" if hires else "Sin pérdida" if lossless else "Con pérdida"),
        ("Calidad", quality),
        ("Bitrate", f"{round(bitrate / 1000)} kbps" + (f" ({mode})" if mode else "") if bitrate else ""),
        ("Canales", channel_text),
        ("ReplayGain", _db(gain, "dB") if gain is not None else ""),
        ("Sonoridad", _db(REPLAYGAIN_LUFS - raw_gain, "LUFS") if raw_gain is not None else ""),
        ("Pico", _db(20 * math.log10(peak), "dBFS") if peak else ""),
        ("Duración", _duration(track.duration) if track.duration else ""),
        ("Tamaño", (f"{size / 1_048_576:.1f} MB" if size >= 1_048_576 else f"{size / 1024:.0f} KB") if size else ""),
        ("Ubicación", location),
    ]
    return {
        "badge": badge,
        "tag": tag,
        "folder": folder,
        "gain": gain,
        "sampleRate": sample_rate,
        "bits": bits,
        "rows": [{"label": k, "value": v} for k, v in rows if v],
    }
