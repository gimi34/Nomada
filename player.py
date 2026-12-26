import bisect
import json
import os
import random

from PySide6.QtCore import QCoreApplication, QObject, QSettings, QThreadPool, QTimer, QUrl, Property, Signal, Slot
from PySide6.QtMultimedia import QMediaDevices, QMediaPlayer

from albums import AlbumModel
from audio_engine import AudioEngine
from automix import LEAD_MS as MIX_LEAD_MS, MIN_DURATION_MS as MIX_MIN_MS, AutoMix
from covers import CoverProvider
from crossfade import Crossfade
from dynamic_color import CoverAccent
from episodes import Episodes
from seasons import Seasons
from equalizer import Equalizer
from favorites import Favorites
from levels import LevelMeter
from spectrum import Spectrum
from crossfeed import Crossfeed
from limiter import Limiter
from parametric import ParametricEq
from library import Library, collect_audio_files, path_key
from metadata import is_remote, read_audio_info, read_lyrics, read_track
from navidrome import Navidrome, fetch_lyrics, media_url
from loudness import LoudnessScanner
from tag_cache import TagCache
from playlist import PlaylistModel
from profiles import PODCAST_TYPE, active_type, other_profiles_paths, profile_ids, profile_paths, profile_settings
from playlists import FAVORITES_KEY, PREFIX as PLAYLIST_PREFIX, SMART_PREFIX, Playlists
from settings import FLAGS, OPTIONS
from sleep_timer import SleepTimer
from stats import ListeningStats
from up_next import UpNext

REPEAT_OFF, REPEAT_ALL, REPEAT_ONE = 0, 1, 2
EPISODE_SAVE_MS = 5000  # cada cuánto se guarda por dónde va un episodio mientras suena
SINK_RETRY_MS = 500     # tras perder la salida de audio, espera antes de reabrirla
CROSSFADE_LEAD_MS = 3000  # se empieza a decodificar la siguiente este tiempo antes del fundido


def _device_id(device) -> str:
    return bytes(device.id().data()).decode("utf-8", "replace")


class Player(QObject):
    playingChanged = Signal()
    positionChanged = Signal()
    durationChanged = Signal()
    trackChanged = Signal()
    audioInfoChanged = Signal()  # con cada canción, y si termina de analizarse la que suena
    volumeChanged = Signal()
    modeChanged = Signal()
    queueChanged = Signal()
    lyricsChanged = Signal()
    lyricIndexChanged = Signal()
    audioDevicesChanged = Signal()
    audioDeviceChanged = Signal()
    outputDeviceChanged = Signal()
    _remoteLyrics = Signal(int, object, bool)  # letra que llegó del servidor (desde otro hilo)

    def __init__(self, covers: CoverProvider, parent=None):
        super().__init__(parent)
        self._covers = covers
        self._model = PlaylistModel(covers, self)
        self._albums = AlbumModel(self._model, covers, self)
        self._favorites = Favorites(self)
        self._stats = ListeningStats(parent=self)
        self._stats.lookup = self._library_lookup  # historial y resumen: carátula y fila de cada canción
        # Las escuchas de antes de que cada perfil tuviera las suyas: al perfil donde sonaron (una vez)
        self._stats.fix_legacy_profiles({pid: profile_paths(pid) for pid in profile_ids()})
        self._playlists = Playlists(self._model, self._favorites, parent=self, stats=self._stats,
                                    playing_key=lambda: self._album_key, add_paths=self.addPaths)
        self._up_next = UpNext(self._model, self)
        self._library = Library(self._model.paths, self)
        self._navidrome = Navidrome(self)
        self._navidrome.songsArrived.connect(self._on_server_songs)
        self._navidrome.signedOut.connect(self._remove_server_songs)
        self._lyrics_token = 0
        self._remoteLyrics.connect(self._on_remote_lyrics)
        self._cover_accent = CoverAccent(self._track, self)
        self._episodes = Episodes(parent=self)
        self._seasons = Seasons(parent=self)
        self._albums.use_seasons(self._seasons, lambda: self._library.folders)
        self._podcast = False     # perfil de tipo Podcast: posición por episodio, velocidad, sin crossfade
        self._episode_saved = 0   # posición guardada por última vez del episodio actual
        self._episode_done = False  # terminó: ya quedó como escuchado, no guardar su posición
        self._tags = TagCache()  # etiquetas y volumen analizado, por archivo
        self._loudness = LoudnessScanner(self._model, self._tags, self)
        self._media = QMediaPlayer(self)
        self.play_gate = None  # ver _start
        self._meter = LevelMeter(self)
        self._spectrum = Spectrum(self)
        self._equalizer = Equalizer(self)
        self._parametric = ParametricEq(self._equalizer, self)
        self._crossfeed = Crossfeed(self)
        self._limiter = Limiter(self)
        self._engine = AudioEngine(self._media, self._equalizer.filter, (self._meter, self._spectrum), self,
                                   crossfeed=self._crossfeed.filter, limiter=self._limiter.filter)
        self._engine.sinkLost.connect(self._on_sink_lost)
        self._xfade = Crossfade(self._engine, self)
        self._automix = AutoMix(self._engine, self._media.position, self)
        self._automix.switched.connect(lambda: self._advance(auto=True))
        self._sleep = SleepTimer(self._media, self)
        self._balance = 0.0  # -1 = solo izquierdo, 1 = solo derecho
        self._index = -1
        self._album_key = ""  # contexto: "" = toda la lista; si no, clave de álbum, de playlist o "favorites"
        self._contexts = {}   # otros contextos: prefijo de la clave → función(clave) → índices
        self._resume = None   # tras sonar canciones de la cola, la lista sigue después de esta
        self._shuffle = False
        self._repeat = REPEAT_OFF
        self._lyrics: list[tuple[int, str]] = []
        self._lyric_times: list[int] = []
        self._lyrics_synced = False
        self._lyric_index = -1
        self._audio_info: dict = {}
        # Al abrir: posición y reproducción que se aplican cuando la canción termina de cargar
        # (Qt ignora setPosition antes de eso)
        self._pending_seek = 0
        self._pending_play = False
        self._pending_flush = True  # False tras un crossfade: lo de la anterior sigue sonando
        self._engine.deviceChanged.connect(self.outputDeviceChanged)
        self.trackChanged.connect(self.audioInfoChanged)
        self._loudness.analyzed_path.connect(self._on_analyzed)
        self._device_pref = ""  # "" = salida predeterminada del sistema
        self._devices = QMediaDevices(self)
        self._devices.audioOutputsChanged.connect(self._on_outputs_changed)

        self._media.playbackStateChanged.connect(lambda *_: self.playingChanged.emit())
        self._media.positionChanged.connect(self._on_position)
        self._media.durationChanged.connect(lambda *_: self.durationChanged.emit())
        self._media.mediaStatusChanged.connect(self._on_status)
        self._media.errorOccurred.connect(lambda _e, msg: print(f"[reproductor] Error: {msg}"))
        self._engine.volumeChanged.connect(self.volumeChanged)

        self.trackChanged.connect(self._cover_accent.refresh)
        self.playingChanged.connect(lambda: self._stats.set_playing(self._get_playing()))
        self.playingChanged.connect(lambda: self._get_playing() or self._remember_episode())  # al pausar
        app = QCoreApplication.instance()
        if app is not None:
            app.aboutToQuit.connect(self._stats.close)
            app.aboutToQuit.connect(self._loudness.shutdown)
            app.aboutToQuit.connect(self._automix.shutdown)
        self._library.found.connect(self._add_tracks)
        self._library.missing.connect(self._remove_missing)
        self._library.folderRemoved.connect(self._remove_folder)

        for signal in (self._up_next.changed, self.queueChanged, self.modeChanged, self._model.countChanged):
            signal.connect(self._check_mix)

        self._restore()
        QTimer.singleShot(0, self._library.start)  # escaneo en segundo plano, con la ventana ya abierta
        QTimer.singleShot(0, self._navidrome.sync)

        # Guardar al momento cada cambio (no solo al cerrar): así no se pierde
        # nada aunque se cierre la terminal o la app termine de golpe.
        self._save_timer = QTimer(self, singleShot=True, interval=500)
        self._save_timer.timeout.connect(self.save)
        for signal in (self.trackChanged, self.queueChanged, self.modeChanged,
                       self.volumeChanged, self.audioDeviceChanged, self.playingChanged,
                       self._model.countChanged, self._up_next.changed):
            signal.connect(self._save_timer.start)

    # ------------------------------------------------------------------ estado
    def _track(self):
        return self._model.at(self._index)

    def _get_playing(self):
        return self._media.playbackState() == QMediaPlayer.PlaybackState.PlayingState

    def _get_position(self):
        return self._media.position()

    def _get_duration(self):
        d = self._media.duration()
        t = self._track()
        return d if d > 0 or t is None else t.duration

    def _get_index(self):
        return self._index

    def _get_title(self):
        t = self._track()
        return t.title if t else ""

    def _get_artist(self):
        t = self._track()
        return t.artist if t else ""

    def _get_album(self):
        t = self._track()
        return t.album if t else ""

    def _get_cover(self):
        return self._covers.url_for(self._track())

    def _get_volume(self):
        return self._engine.volume()

    def _set_volume(self, v):
        self._engine.set_volume(max(0.0, min(1.0, float(v))))

    def _get_muted(self):
        return self._engine.muted()

    def _set_muted(self, m):
        self._engine.set_muted(bool(m))

    def _get_balance(self):
        return self._balance

    def _set_balance(self, b):
        b = max(-1.0, min(1.0, round(float(b), 2)))
        if b != self._balance:
            self._balance = b
            self.applyGain()
            self.volumeChanged.emit()

    def _get_shuffle(self):
        return self._shuffle

    def _set_shuffle(self, s):
        self._shuffle = bool(s)
        self.modeChanged.emit()

    def _get_repeat(self):
        return self._repeat

    def _get_playlist(self):
        return self._model

    def _get_albums(self):
        return self._albums

    def _get_album_key(self):
        return self._album_key

    def _get_audio_info(self):
        return self._audio_info

    def _get_lyrics(self):
        return [{"time": t, "text": s} for t, s in self._lyrics]

    def _get_lyrics_synced(self):
        return self._lyrics_synced

    def _get_lyric_index(self):
        return self._lyric_index

    playing = Property(bool, _get_playing, notify=playingChanged)
    position = Property(int, _get_position, notify=positionChanged)
    duration = Property(int, _get_duration, notify=durationChanged)
    currentIndex = Property(int, _get_index, notify=trackChanged)
    title = Property(str, _get_title, notify=trackChanged)
    artist = Property(str, _get_artist, notify=trackChanged)
    album = Property(str, _get_album, notify=trackChanged)
    coverSource = Property(str, _get_cover, notify=trackChanged)
    volume = Property(float, _get_volume, _set_volume, notify=volumeChanged)
    muted = Property(bool, _get_muted, _set_muted, notify=volumeChanged)
    balance = Property(float, _get_balance, _set_balance, notify=volumeChanged)
    sleepTimer = Property(QObject, lambda self: self._sleep, constant=True)
    shuffle = Property(bool, _get_shuffle, _set_shuffle, notify=modeChanged)
    repeatMode = Property(int, _get_repeat, notify=modeChanged)
    playlist = Property(QObject, _get_playlist, constant=True)
    albums = Property(QObject, _get_albums, constant=True)
    favorites = Property(QObject, lambda self: self._favorites, constant=True)
    playlists = Property(QObject, lambda self: self._playlists, constant=True)
    upNext = Property(QObject, lambda self: self._up_next, constant=True)
    library = Property(QObject, lambda self: self._library, constant=True)
    navidrome = Property(QObject, lambda self: self._navidrome, constant=True)
    coverAccent = Property(QObject, lambda self: self._cover_accent, constant=True)
    stats = Property(QObject, lambda self: self._stats, constant=True)
    episodes = Property(QObject, lambda self: self._episodes, constant=True)
    seasons = Property(QObject, lambda self: self._seasons, constant=True)
    loudness = Property(QObject, lambda self: self._loudness, constant=True)
    currentPath = Property(str, lambda self: self._track().path if self._track() else "", notify=trackChanged)
    albumKey = Property(str, _get_album_key, notify=queueChanged)
    audioInfo = Property("QVariantMap", _get_audio_info, notify=audioInfoChanged)
    lyrics = Property("QVariantList", _get_lyrics, notify=lyricsChanged)
    lyricsSynced = Property(bool, _get_lyrics_synced, notify=lyricsChanged)
    lyricIndex = Property(int, _get_lyric_index, notify=lyricIndexChanged)

    # ------------------------------------------------------------ salida audio
    def _apply_device(self, force: bool = False):
        """Usa la salida elegida; si no está conectada, la predeterminada. `force`: reabrirla aunque sea
        la misma (la anterior murió)."""
        outputs = QMediaDevices.audioOutputs()
        device = next((d for d in outputs if _device_id(d) == self._device_pref), None)
        if device is None:
            device = QMediaDevices.defaultAudioOutput()
        if force or device != self._engine.device() or not self._engine.is_open():
            self._engine.set_device(device)

    def _on_sink_lost(self, why: str):
        # Un momento antes de reabrir: si el dispositivo aún no volvió, no reintentar en bucle cerrado
        print(f"[reproductor] La salida de audio dejó de sonar ({why}): se vuelve a abrir")
        QTimer.singleShot(SINK_RETRY_MS, lambda: self._apply_device(force=True))

    def _on_outputs_changed(self):
        # Se conectó/desconectó un dispositivo o cambió el predeterminado de Windows
        self._apply_device()
        self.audioDevicesChanged.emit()

    def _get_audio_devices(self):
        default = QMediaDevices.defaultAudioOutput()
        name = default.description() if not default.isNull() else ""
        items = [{"id": "", "name": f"Predeterminado del sistema ({name})" if name
                  else "Predeterminado del sistema"}]
        items += [{"id": _device_id(d), "name": d.description()}
                  for d in QMediaDevices.audioOutputs()]
        return items

    def _get_output_format(self):
        """Formato con el que trabaja el dispositivo de salida, p. ej. "48 kHz · Estéreo"."""
        device = self._engine.device()
        if device.isNull():
            return ""
        fmt = device.preferredFormat()
        rate = fmt.sampleRate()
        channels = fmt.channelCount()
        parts = []
        if rate:
            parts.append(f"{rate / 1000:g} kHz")
        if channels:
            parts.append({1: "Mono", 2: "Estéreo"}.get(channels, f"{channels} canales"))
        return " · ".join(parts)

    def _get_meter(self):
        return self._meter

    def _get_equalizer(self):
        return self._equalizer

    def _get_audio_device(self):
        return self._device_pref

    def _set_audio_device(self, device_id):
        device_id = str(device_id)
        if device_id != self._device_pref:
            self._device_pref = device_id
            self._apply_device()
            self.audioDeviceChanged.emit()

    audioDevices = Property("QVariantList", _get_audio_devices, notify=audioDevicesChanged)
    audioDevice = Property(str, _get_audio_device, _set_audio_device, notify=audioDeviceChanged)
    outputDeviceName = Property(str, lambda self: self._engine.device().description(), notify=outputDeviceChanged)
    outputFormat = Property(str, _get_output_format, notify=outputDeviceChanged)
    meter = Property(QObject, _get_meter, constant=True)
    spectrum = Property(QObject, lambda self: self._spectrum, constant=True)
    equalizer = Property(QObject, _get_equalizer, constant=True)
    parametric = Property(QObject, lambda self: self._parametric, constant=True)
    crossfeed = Property(QObject, lambda self: self._crossfeed, constant=True)
    limiter = Property(QObject, lambda self: self._limiter, constant=True)

    # ------------------------------------------------------------------- cola
    def _set_album_key(self, key: str):
        if key != self._album_key:
            self._album_key = key
            self.queueChanged.emit()

    def add_context(self, prefix: str, indices):
        """Más cosas que reproducir como un álbum (en Android, artistas, géneros…): `indices(clave)`
        da sus canciones. Si al cerrar sonaba una de ellas, se sigue por ahí."""
        self._contexts[prefix] = indices
        saved = profile_settings().value("album", "", type=str)
        if saved.startswith(prefix) and self._index >= 0:
            self._set_album_key(saved)

    def _context_indices(self, key: str) -> list[int]:
        for prefix, indices in self._contexts.items():
            if key.startswith(prefix):
                return indices(key)
        if key == FAVORITES_KEY or key.startswith((PLAYLIST_PREFIX, SMART_PREFIX)):
            return self._playlists.indices(key)
        return self._albums.indices(key)

    def _queue(self) -> list[int]:
        """Índices de la lista que se están reproduciendo, en orden."""
        if self._album_key:
            indices = self._context_indices(self._album_key)
            if indices:
                return indices
            self._set_album_key("")  # el álbum o la playlist ya no existe (o quedó vacía)
        return list(range(len(self._model)))

    def neighbor_paths(self) -> list[str]:
        """Las que sonarían con «siguiente» o «anterior», para tener algo listo antes (Android: la
        carátula de la notificación). Con aleatorio la siguiente no se sabe: no se sortea aquí."""
        queue = self._queue()
        indices = [self._up_next.peek()]
        if self._index in queue:
            pos = queue.index(self._index)
            if not self._shuffle:
                indices.append(queue[(pos + 1) % len(queue)])
            indices.append(queue[pos - 1])
        tracks = (self._model.at(i) for i in indices if i is not None and i != self._index)
        return list(dict.fromkeys(t.path for t in tracks if t is not None))

    # ----------------------------------------------------------------- letras
    def _load_lyrics(self):
        t = self._track()
        self._lyrics_token += 1
        if t is not None and is_remote(t.path):  # se pide al servidor sin esperar: llega por _remoteLyrics
            token, path = self._lyrics_token, t.path
            QThreadPool.globalInstance().start(lambda: self._remoteLyrics.emit(token, *fetch_lyrics(path)))
        self._show_lyrics(*(read_lyrics(t.path) if t else ([], False)))

    def _on_remote_lyrics(self, token: int, lyrics, synced: bool):
        if token == self._lyrics_token and lyrics:
            self._show_lyrics(lyrics, synced)

    def _show_lyrics(self, lyrics, synced: bool):
        self._lyrics, self._lyrics_synced = lyrics, synced
        self._lyric_times = [time for time, _ in self._lyrics]
        self._lyric_index = -1
        self.lyricsChanged.emit()
        self.lyricIndexChanged.emit()

    def _on_position(self, pos: int):
        self.positionChanged.emit()
        if self._podcast and abs(pos - self._episode_saved) >= EPISODE_SAVE_MS:
            self._remember_episode()
        self._maybe_prepare_crossfade(pos)
        if self._lyrics_synced:
            heard = pos - self._engine.latency_ms()
            i = bisect.bisect_right(self._lyric_times, heard) - 1
            if i != self._lyric_index:
                self._lyric_index = i
                self.lyricIndexChanged.emit()

    # --------------------------------------------------------------- episodios
    def _remember_episode(self):
        """Perfil Podcast: guarda por dónde va el episodio actual."""
        t = self._track()
        # Con una búsqueda pendiente, la posición aún es la del principio: guardarla borraría la buena
        if not self._podcast or t is None or self._episode_done or self._pending_seek:
            return
        self._episode_saved = self._media.position()
        self._episodes.update(t.path, self._episode_saved, self._get_duration())

    @Slot()
    def applySpeed(self):
        """Velocidad del perfil (solo los de tipo Podcast; los demás, siempre 1x)."""
        speed = profile_settings().value("speed", "1", type=str) if self._podcast else "1"
        try:
            self._engine.set_speed(float(speed))
        except ValueError:
            self._engine.set_speed(1.0)

    @Slot(int)
    def skip(self, ms: int):
        """Retroceder o avanzar `ms` dentro del episodio (botones de -15 s y +30 s)."""
        if self._index >= 0:
            self.seek(max(0, min(self._media.position() + ms, self._get_duration() - 1000)))

    # ------------------------------------------------- ganancia y crossfade
    def _gains_for(self, replaygain_db) -> tuple[float, float]:
        use = profile_settings().value("replayGain", FLAGS["replayGain"], type=bool)
        g = 10 ** (replaygain_db / 20) if use and replaygain_db is not None else 1.0
        return g * min(1.0, 1 - self._balance), g * min(1.0, 1 + self._balance)

    @Slot()
    def applyGain(self):
        """ReplayGain y balance de la canción actual (también al cambiar los ajustes)."""
        self._engine.set_gains(*self._gains_for(self._audio_info.get("gain")))
        self._check_mix()

    def _audio_info_for(self, track) -> dict:
        """`read_audio_info` + lo que analizó Nómada: la ganancia y la sonoridad si el archivo no las trae
        en etiquetas, y el True Peak."""
        info = read_audio_info(track)
        rows = info["rows"]
        labels = {r["label"] for r in rows}
        analyzed = self._tags.gain(track.path) if info["gain"] is None else None
        lufs, true_peak = self._tags.loudness(track.path)
        extra = []
        if analyzed is not None:
            info["gain"] = analyzed
            extra.append(("ReplayGain", f"{analyzed:+.1f} dB (analizado)"))
        if lufs is not None and "Sonoridad" not in labels:
            extra.append(("Sonoridad", f"{lufs:.1f} LUFS (analizada)"))
        if true_peak is not None:
            extra.append(("True Peak", f"{true_peak:+.1f} dBTP"))
        at = next((i for i, r in enumerate(rows) if r["label"] == "Duración"), len(rows))
        rows[at:at] = [{"label": k, "value": v.replace(".", ",")} for k, v in extra]
        return info

    def _on_analyzed(self, path: str):
        """Terminó de analizarse la que suena: sus datos al día, sin tocar la ganancia que ya se aplica
        (un salto de volumen a media canción molesta más; la nueva vale desde la próxima vez)."""
        track = self._track()
        if track is not None and track.path == path:
            info = self._audio_info_for(track)
            info["gain"] = self._audio_info.get("gain")
            self._audio_info = info
            self.audioInfoChanged.emit()

    @Slot(str, result="QVariantMap")
    def trackInfo(self, path: str) -> dict:
        """Datos técnicos de cualquier canción (la ventana «Información», abierta desde su menú)."""
        current = self._track()
        if current is not None and current.path == path:
            track, info = current, dict(self._audio_info)
        else:
            try:
                track = self._model.at(self._model.paths().index(path))
            except ValueError:  # no está en la lista del perfil (p. ej., una playlist con archivos sueltos)
                track = self._navidrome.track(path) if is_remote(path) else self._tags.read(path)
            if track is None:
                return {}
            info = self._audio_info_for(track)
        info.update(title=track.title, cover=self._covers.url_for(track), current=track is current)
        return info

    @Slot(result="QVariantMap")
    def outputInfo(self) -> dict:
        """Qué le pasa a la señal de la canción actual hasta llegar al dispositivo.

        Nada de «bit-perfect» por coincidir la frecuencia: Qt la convierte a la del dispositivo y a
        32 bit float (o 16 bit), y el sistema mezcla la salida (modo compartido). Así que siempre es «No»."""
        if self._track() is None:
            return {}
        rate = self._engine.rate()
        source = self._audio_info.get("sampleRate") or 0
        if not source or not rate:
            resampling = ""
        elif source == rate:
            resampling = "No"
        else:
            resampling = f"Sí: {source / 1000:g} → {rate / 1000:g} kHz"

        sample = "16 bit" if self._engine.is_int16() else "32 bit float"
        steps = []
        gain = self._audio_info.get("gain")
        if gain is not None and profile_settings().value("replayGain", FLAGS["replayGain"], type=bool):
            steps.append(f"ReplayGain {gain:+.1f} dB".replace(".", ","))
        eq = self._equalizer
        if eq.enabled and (eq.preamp or any(eq.gains)):
            steps.append("Ecualizador")
        if self._parametric.is_active():
            steps.append("Ecualizador paramétrico")
        if self._crossfeed.enabled:
            steps.append("Crossfeed")
        if self._limiter.enabled:
            steps.append(f"Limitador a {self._limiter.ceiling:.1f} dBTP".replace(".", ","))
        if self._balance:
            steps.append(f"Balance {abs(round(self._balance * 100))} % {'D' if self._balance > 0 else 'I'}")
        if self._media.playbackRate() != 1:
            steps.append(f"Velocidad {self._media.playbackRate():g}x")
        crossfade = self._crossfade_setting()
        if not self._podcast and crossfade != "0":
            steps.append("Fundido al ritmo" if crossfade == "auto" else f"Fundido de {crossfade} s")
        if self._engine.muted() or self._engine.volume() < 1:
            steps.append("Volumen digital")

        reasons = ["el sistema mezcla la salida (modo compartido)", f"se convierte a {sample}"]
        if resampling.startswith("Sí"):
            reasons.append("cambia la frecuencia")
        if steps:
            reasons.append("hay procesamiento activo")
        rows = [
            ("Dispositivo", self._engine.device().description()),
            ("Formato de salida", f"{sample} · {rate / 1000:g} kHz · Estéreo" if rate else ""),
            ("Cambio de frecuencia", resampling),
            ("Procesamiento", ", ".join(steps) or "Ninguno"),
            ("Bit-perfect", "No: " + ", ".join(reasons)),
        ]
        return {"rows": [{"label": k, "value": v} for k, v in rows if v]}

    def _maybe_prepare_crossfade(self, pos: int):
        if self._podcast:
            return  # sin fundidos: cada episodio empieza donde se quedó
        end = self._media.duration()
        if (self._automix.index < 0 <= self._index and end >= MIX_MIN_MS and end - pos <= MIX_LEAD_MS
                and self._crossfade_setting() == "auto"):
            self._prepare_mix()
        if self._xfade.index >= 0 or self._index < 0 or end <= 0 or end - pos > 12000 + CROSSFADE_LEAD_MS:
            return
        setting = self._crossfade_setting()
        seconds = 0 if setting == "auto" else int(setting)
        if not seconds or end - pos > seconds * 1000 + CROSSFADE_LEAD_MS or end < 3 * seconds * 1000:
            return
        i = self._next_index(auto=True)
        if i is not None:
            track = self._model.at(i)
            self._xfade.prepare(i, track.path, self._gains_for(self._audio_info_for(track)["gain"]), seconds, end)

    def _crossfade_setting(self) -> str:
        return profile_settings().value("crossfade", OPTIONS["crossfade"][0], type=str)

    def _prepare_mix(self):
        i = self._next_index(auto=True)
        if i is not None:
            track = self._model.at(i)
            self._automix.prepare(i, self._track().path, track.path, self._gains_for(self._audio_info.get("gain")),
                                  self._gains_for(self._audio_info_for(track)["gain"]))

    def _check_mix(self):
        """Cambió la cola, el modo o un ajuste: descarta la mezcla preparada si ya no es la que toca."""
        mix = self._automix
        if mix.index < 0 or mix.started():
            return
        track = self._model.at(mix.index)
        draws = self._shuffle and self._up_next.peek() is None and self._repeat != REPEAT_ONE  # cada consulta sortea
        if (track is None or track.path != mix.path or self._crossfade_setting() != "auto"
                or not (draws or self._next_index(auto=True) == mix.index)):
            mix.cancel()

    # ----------------------------------------------------------------- acciones
    def _start(self):
        """Empieza a sonar por orden del usuario (no al pasar sola a la siguiente). `play_gate` deja que
        Android prepare antes la notificación (AndroidPlatform._gate); en el escritorio no hay."""
        if self.play_gate is None:
            self._media.play()
        else:
            self.play_gate(self._media.play)

    def _load(self, i: int, play: bool = True, flush: bool = True, start_ms: int = 0):
        """`flush=False` al pasar sola a la siguiente: el final de la anterior termina de sonar.
        `start_ms`: tras un crossfade, la siguiente sigue desde donde acabó su intro."""
        self._remember_episode()  # la que deja de sonar
        self._xfade.cancel()
        self._automix.cancel()
        self._resume = None
        self._pending_seek, self._pending_play, self._pending_flush = 0, False, True
        self._index = i
        track = self._model.at(i)
        if self._podcast and not start_ms:
            start_ms = self._episodes.resume_at(track.path)
        self._episode_saved, self._episode_done = start_ms, False
        url = media_url(track.path)  # el archivo o, si es de Navidrome, su stream
        if start_ms and self._media.source() == url:
            # Qt ignora la misma fuente y no avisaría al cargar: la búsqueda pendiente no llegaría
            self._media.setSource(QUrl())
        self._media.setSource(url)
        # Después de setSource: al cambiar tras EndOfMedia, Qt emite al momento un LoadedMedia de la anterior
        self._pending_seek, self._pending_play, self._pending_flush = start_ms, bool(start_ms and play), flush
        if flush:
            self._engine.flush(0)
        self._audio_info = self._audio_info_for(track)
        self.applyGain()
        self._stats.set_track(track, self._get_playing())
        self.trackChanged.emit()
        self.durationChanged.emit()
        self._load_lyrics()
        if play and not start_ms:  # con start_ms se reproduce al cargar, ya en su sitio
            self._start() if flush else self._media.play()

    def _unload(self):
        self._remember_episode()
        self._xfade.cancel()
        self._automix.cancel()
        self._media.stop()
        self._media.setSource(QUrl())
        self._engine.flush()
        self._stats.set_track(None, False)
        self._index = -1
        self._audio_info = {}
        self.trackChanged.emit()
        self.durationChanged.emit()
        self._load_lyrics()

    def _next_index(self, auto: bool) -> int | None:
        """La que sonará después (None = parar al acabar). Con aleatorio, cada llamada sortea."""
        if auto and self._repeat == REPEAT_ONE and self._index >= 0:
            return self._index
        if self._up_next.peek() is not None:
            return self._up_next.peek()
        queue = self._queue()
        if not queue:
            return None
        current = self._resume if self._resume is not None else self._index
        if self._shuffle and len(queue) > 1:
            return random.choice([j for j in queue if j != current])
        pos = queue.index(current) + 1 if current in queue else 0
        if pos >= len(queue):
            if auto and self._repeat == REPEAT_OFF:
                return None
            pos = 0
        return queue[pos]

    def _advance(self, auto: bool):
        fade = self._automix if self._automix.index >= 0 else self._xfade
        prepared = auto and fade.index >= 0  # su intro ya pudo empezar a sonar: es la que sigue
        i = fade.index if prepared else self._next_index(auto)
        start_ms = fade.start_ms if prepared else 0
        if i is None:
            if auto:
                self._media.stop()
            return
        if auto and i == self._index and not start_ms and self._repeat == REPEAT_ONE:  # repetir la canción
            self._xfade.cancel()
            self._automix.cancel()
            self._stats.set_track(self._track(), self._get_playing())  # cada vuelta cuenta como escucha
            self._media.setPosition(0)
            self._media.play()
            return
        from_queue = i == self._up_next.peek()
        resume = (self._resume if self._resume is not None else self._index) if from_queue else None
        if from_queue:
            self._up_next.pop()
        self._load(i, flush=not auto, start_ms=start_ms)
        self._resume = resume

    def _on_status(self, status):
        if status == QMediaPlayer.MediaStatus.EndOfMedia:
            if self._podcast and self._track():
                self._episodes.finished(self._track().path, self._get_duration())
                self._episode_done = True
            self._advance(auto=True)
        elif status == QMediaPlayer.MediaStatus.LoadedMedia:
            if self._pending_seek:
                self._media.setPosition(self._pending_seek)
                if self._pending_flush:
                    self._engine.flush(self._pending_seek)
            if self._pending_play:
                self._start() if self._pending_flush else self._media.play()
            self._pending_seek, self._pending_play, self._pending_flush = 0, False, True

    @Slot()
    def togglePlay(self):
        if self._index < 0:
            queue = self._queue()
            if queue:
                self._load(queue[0])
        elif self._get_playing():
            self._media.pause()
        else:
            self._start()

    @Slot()
    def next(self):
        self._advance(auto=False)

    @Slot()
    def previous(self):
        queue = self._queue()
        if not queue:
            return
        if self._media.position() > 3000:
            self.seek(0)
            return
        pos = queue.index(self._index) - 1 if self._index in queue else -1
        self._load(queue[pos])  # pos = -1 vuelve a la última

    @Slot(int)
    def playIndex(self, i: int):
        """Reproduce desde la lista completa."""
        if 0 <= i < len(self._model):
            self._set_album_key("")
            self._load(i)

    @Slot(int, result="QVariantList")
    def upcoming(self, limit: int) -> list:
        """Las que siguen en la lista que suena (álbum, playlist o todas) tras la cola, para enseñarlas.
        Vacío con aleatorio (la siguiente se sortea al pasar) o si no suena nada."""
        current = self._resume if self._resume is not None else self._index
        queue = self._queue() if current >= 0 and not self._shuffle else []
        if current not in queue:
            return []
        pos = queue.index(current) + 1
        rows = queue[pos:pos + limit]
        if self._repeat != REPEAT_OFF and len(rows) < limit:  # al acabar vuelve a empezar
            rows += [i for i in queue[:limit - len(rows)] if i != current]
        out = []
        for i in rows:
            t = self._model.at(i)
            if t is not None:
                out.append({"row": i, "title": t.title, "artist": t.artist, "duration": t.duration,
                            "cover": self._model.cover_url(t)})
        return out

    @Slot(int)
    def playUpcoming(self, i: int):
        """Salta a una de las que siguen sin salir del álbum o la playlist que suena (la cola se queda)."""
        if i in self._queue():
            self._load(i)

    @Slot(int)
    def playFromQueue(self, pos: int):
        """Reproduce ya una canción de la cola (la quita de ella)."""
        rows = self._up_next.rows()
        if 0 <= pos < len(rows):
            resume = self._resume if self._resume is not None else self._index
            self._up_next.removeAt(pos)
            self._load(rows[pos])
            self._resume = resume

    # Álbumes y playlists: `key` es la clave de uno u otro
    @Slot(str)
    def playAlbum(self, key: str):
        self._playlists.refreshSmart(key)  # una inteligente, con lo último
        self.playAlbumFrom(key, -1)

    @Slot(str, int)
    def playAlbumFrom(self, key: str, index: int):
        indices = self._context_indices(key)
        if not indices:
            return
        self._set_album_key(key)
        self._load(index if index in indices else indices[0])

    @Slot(str)
    def continueAlbum(self, key: str):
        """Temporada (perfil Podcast): el primer episodio sin terminar, donde se quedó; si ya se
        escucharon todos, desde el primero."""
        indices = self._context_indices(key)
        paths = self._model.paths()
        pending = [i for i in indices if not self._episodes.listened(paths[i])]
        self.playAlbumFrom(key, pending[0] if pending else -1)

    @Slot(str)
    def shuffleAlbum(self, key: str):
        self._playlists.refreshSmart(key)
        indices = self._context_indices(key)
        if indices:
            self._set_shuffle(True)
            self.playAlbumFrom(key, random.choice(indices))

    @Slot(int)
    def seek(self, ms: int):
        self._xfade.cancel()
        self._automix.cancel()
        self._media.setPosition(int(ms))
        self._engine.flush(int(ms))

    @Slot()
    def cycleRepeat(self):
        self._repeat = (self._repeat + 1) % 3
        self.modeChanged.emit()

    @Slot("QVariantList")
    def addUrls(self, urls):
        """Las carpetas pasan a la biblioteca (se vigilan); los archivos sueltos se añaden tal cual."""
        paths = []
        for u in urls:
            local = QUrl(u).toLocalFile() or str(u)
            if os.path.isdir(local):
                self._library.add_folder(local)  # sus canciones llegan por `found`, sin repetir
            else:
                paths += collect_audio_files(local)
        if paths:
            self.addPaths(paths)

    def addPaths(self, paths: list[str]):
        self._add_tracks([read_track(p) for p in paths])

    def _add_tracks(self, tracks: list):
        was_empty = self._index < 0
        first_new = len(self._model)
        self._model.append(tracks)
        if was_empty and len(self._model) > first_new:
            self._set_album_key("")
            self._load(first_new)

    def _remove_rows(self, rows):
        rows = sorted({r for r in rows if 0 <= r < len(self._model)})
        if not rows:
            return
        if self._index in rows:
            self._unload()
        elif self._index >= 0:
            self._index -= bisect.bisect_left(rows, self._index)
        if self._resume is not None:
            self._resume = None if self._resume in rows else self._resume - bisect.bisect_left(rows, self._resume)
        self._up_next.removed(rows)
        if len(rows) == 1:
            self._model.remove(rows[0])
        else:
            self._model.remove_rows(rows)
        self.trackChanged.emit()

    def _remove_missing(self, keys: list[str]):
        gone = set(keys)
        self._remove_rows([i for i, p in enumerate(self._model.paths()) if path_key(p) in gone])

    def _remove_folder(self, folder: str):
        """Quita las canciones de una carpeta que dejó la biblioteca (salvo las de otra que siga)."""
        others = self._library.folders
        self._remove_rows([i for i, p in enumerate(self._model.paths()) if not is_remote(p)
                           and Library.contains(folder, p) and not any(Library.contains(f, p) for f in others)])

    def _on_server_songs(self, tracks: list):
        """Sincronizó Navidrome: entran las nuevas, se actualizan las cambiadas y salen las que ya no están."""
        server = {t.path: t for t in tracks}
        if server:  # un servidor que de pronto responde vacío no vacía la lista
            self._remove_rows([i for i, p in enumerate(self._model.paths()) if is_remote(p) and p not in server])
        self._model.replace({i: server[p] for i, p in enumerate(self._model.paths())
                             if p in server and self._model.at(i) != server[p]})
        have = set(self._model.paths())
        self._add_tracks([t for t in tracks if t.path not in have])

    def _remove_server_songs(self):
        self._remove_rows([i for i, p in enumerate(self._model.paths()) if is_remote(p)])

    @Slot(int)
    def removeAt(self, i: int):
        self._remove_rows([i])

    @Slot()
    def clear(self):
        """Vacía la biblioteca: también olvida las carpetas y el servidor (si no, la volverían a llenar)."""
        for folder in list(self._library.folders):
            self._library.removeFolder(folder)
        self._navidrome.forget()
        self._unload()
        self._set_album_key("")
        self._up_next.clear()
        self._model.clear()

    # ----------------------------------------------------------- persistencia
    def _restore(self):
        common = QSettings()  # volumen y salida son de todos los perfiles; lo demás, del activo
        self._engine.set_volume(common.value("volume", 0.8, type=float))
        self._device_pref = common.value("audioDevice", "", type=str)
        self._apply_device()
        self._restore_profile(startup=True)

    def _restore_profile(self, startup: bool):
        """La lista y lo que sonaba en el perfil activo. Autoplay solo al abrir Nómada."""
        s = profile_settings()
        self._podcast = active_type() == PODCAST_TYPE
        self._albums.set_podcast(self._podcast)  # temporadas en vez de álbumes
        self._balance = s.value("balance", 0.0, type=float)
        self._shuffle = s.value("shuffle", False, type=bool)
        self._repeat = s.value("repeat", REPEAT_OFF, type=int)
        try:
            paths = json.loads(s.value("playlist", "[]", type=str))
        except ValueError:
            paths = []
        # Sin abrir cada archivo: ~50 ms en vez de ~1 s con 1500 canciones
        self._navidrome.load()  # las del servidor, de lo que se guardó en la última sincronización
        self._model.append([t for t in (self._navidrome.track(p) if is_remote(p) else self._tags.read(p)
                                        for p in paths) if t is not None])
        self._tags.retain(other_profiles_paths())  # que cambiar de perfil no vuelva a abrir sus archivos
        self._tags.save()
        self._album_key = s.value("album", "", type=str)
        index = s.value("index", -1, type=int)
        if 0 <= index < len(self._model):
            self._load(index, play=False)  # en Podcast, ya desde donde se quedó el episodio
            if not self._podcast and s.value("resumePosition", FLAGS["resumePosition"], type=bool):
                self._pending_seek = s.value("position", 0, type=int)
            self._pending_play = startup and s.value("autoplay", FLAGS["autoplay"], type=bool)
        try:
            self._up_next.set_rows(json.loads(s.value("upNext", "[]", type=str)))
        except (ValueError, TypeError):
            pass
        self.applySpeed()

    def reload_playback(self):
        """Se restauraron los ajustes del perfil activo: balance, aleatorio y repetir desde lo guardado."""
        s = profile_settings()
        self._balance = s.value("balance", 0.0, type=float)
        self._shuffle = s.value("shuffle", False, type=bool)
        self._repeat = s.value("repeat", REPEAT_OFF, type=int)
        self.applyGain()
        self.applySpeed()
        self.modeChanged.emit()
        self.volumeChanged.emit()

    def _library_lookup(self) -> dict:
        """Ruta -> (fila en la lista, URL de la carátula)."""
        return {t.path: (i, self._model.cover_url(t))
                for i, t in enumerate(self._model.at(i) for i in range(len(self._model)))}

    def uncached(self, paths) -> int:
        """Canciones de esas que aún no están en la caché de etiquetas."""
        return self._tags.missing(paths)

    def reload_profile(self):
        """Otro perfil (ya activo): suelta la lista del anterior y carga la suya, en pausa.
        Lo del anterior ya se guardó con `save()`."""
        self._save_timer.stop()
        self._unload()
        self._up_next.clear()
        self._model.clear()
        self._restore_profile(startup=False)
        self._stats.profile_changed()  # la que sonaba ya se guardó (en _unload) para el anterior
        self._playlists.profile_changed()
        self.applyGain()  # balance y ReplayGain del perfil nuevo
        self.modeChanged.emit()
        self.volumeChanged.emit()
        self.queueChanged.emit()
        self._library.reload()
        self._navidrome.sync()

    @Slot()
    def save(self):
        self._remember_episode()
        self._episodes.save()
        common = QSettings()
        common.setValue("volume", self._engine.volume())
        common.setValue("audioDevice", self._device_pref)
        s = profile_settings()
        s.setValue("balance", self._balance)
        s.setValue("shuffle", self._shuffle)
        s.setValue("repeat", self._repeat)
        s.setValue("playlist", json.dumps(self._model.paths()))
        s.setValue("index", self._index)
        s.setValue("position", self._media.position())
        s.setValue("album", self._album_key)
        s.setValue("upNext", json.dumps(self._up_next.rows()))
