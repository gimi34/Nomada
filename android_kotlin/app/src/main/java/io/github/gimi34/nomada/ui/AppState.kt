package io.github.gimi34.nomada.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.DrawerState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import io.github.gimi34.nomada.library.GroupKind
import io.github.gimi34.nomada.library.Library
import io.github.gimi34.nomada.library.LibraryData
import io.github.gimi34.nomada.library.Profile
import io.github.gimi34.nomada.library.Track
import io.github.gimi34.nomada.library.UserData
import io.github.gimi34.nomada.playback.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lo que se abre encima de los apartados. Se guarda la clave, no el objeto: si la biblioteca cambia, se ve lo nuevo. */
sealed interface Page {
    data class AlbumP(val id: Long) : Page
    data class SeasonP(val key: String) : Page
    data class GroupP(val kind: GroupKind, val name: String) : Page
    data class PlaylistP(val key: String) : Page
    data object Queue : Page
    data object History : Page
    data object Stats : Page
    data class InfoP(val trackId: Long) : Page
    data object Search : Page
    data object Settings : Page
    data class SettingsGroup(val group: String) : Page
    data class SoundP(val what: String) : Page
}

/** Menú de una canción (hoja inferior). Lo que no venga, no sale. */
data class TrackMenuInfo(
    val track: Track,
    val onPlay: (() -> Unit)? = null,
    val playlistKey: String? = null,  // abierta desde una playlist: «Quitar» y, si es del usuario, «Subir/Bajar»
    val queueIndex: Int? = null,      // abierta desde la cola
)

/** Crear (key nula) o renombrar una playlist; `adding` se añade a la nueva. */
data class PlaylistDialogInfo(val key: String? = null, val adding: List<String> = emptyList())

val TAB_NAMES = listOf("Inicio", "Biblioteca", "Colección")

/**
 * Estado de la navegación, compartido por todas las pantallas (LocalApp): apartado, páginas abiertas,
 * hoja de «Sonando», menús y avisos. Mismo orden y comportamiento que la versión anterior.
 */
class AppState(
    private val context: android.content.Context,
    val player: PlayerState,
    val user: UserData,
    val libraryStore: Library,
    private val libraryState: State<LibraryData>,
    private val profileState: State<Profile>,
    private val episodesState: State<Map<String, io.github.gimi34.nomada.library.Episode>>,
    val scope: CoroutineScope,
    val pager: PagerState,
    val drawer: DrawerState,
) {
    val library: LibraryData get() = libraryState.value
    val profile: Profile get() = profileState.value
    /** Perfil de tipo Podcast: episodios, temporadas, velocidad y saltos. */
    val podcast: Boolean get() = profileState.value.podcast
    /** Por dónde va cada episodio (Podcast). */
    val episodes: Map<String, io.github.gimi34.nomada.library.Episode> get() = episodesState.value

    val pages = mutableStateListOf<Page>()
    var libraryView by mutableIntStateOf(0)  // pestaña de Biblioteca (Canciones, Álbumes…)

    /** «Sonando»: 0 cerrada, 1 abierta; sigue al dedo mientras se arrastra. */
    val sheet = Animatable(0f)
    private val sheetOpenState = derivedStateOf { sheet.value >= 1f }
    private val sheetClosedState = derivedStateOf { sheet.value <= 0f }
    /** «Sonando» tapa toda la pantalla (cambia pocas veces: leerlo no reconstruye en cada fotograma). */
    val sheetOpen: Boolean get() = sheetOpenState.value
    /** «Sonando» está del todo abajo, fuera de la vista. */
    val sheetClosed: Boolean get() = sheetClosedState.value
    var sheetHeight = 1f
    var dockHeight by mutableStateOf(0.dp)  // lo que tapa la barra inferior: las listas dejan ese hueco

    var trackMenu by mutableStateOf<TrackMenuInfo?>(null)
    /** «Sonando» muestra la letra en lugar de la portada. */
    var showLyrics by mutableStateOf(false)
    var playlistDialog by mutableStateOf<PlaylistDialogInfo?>(null)
    var sleepDialog by mutableStateOf(false)
    var toastText by mutableStateOf<String?>(null)
    private var toastJob: Job? = null

    val tab: Int get() = pager.currentPage

    fun goTab(i: Int) {
        pages.clear()
        scope.launch { pager.animateScrollToPage(i, animationSpec = motion()) }
    }

    fun open(page: Page) {
        if (pages.lastOrNull() == page) return
        pages.add(page)
        if (sheet.value > 0f) closeSheet()
    }

    fun back() { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }

    fun openLibraryView(i: Int) {
        libraryView = i
        goTab(1)
    }

    // La hoja se mueve con un muelle: sigue la velocidad con la que se soltó el dedo y se puede
    // agarrar a medio camino sin saltos
    private fun sheetSpring() = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 500f, visibilityThreshold = 0.001f)

    fun openSheet(velocity: Float = 0f) { scope.launch { sheet.animateTo(1f, sheetSpring(), velocity) } }
    fun closeSheet(velocity: Float = 0f) { scope.launch { sheet.animateTo(0f, sheetSpring(), velocity) } }
    fun dragSheet(deltaPx: Float) {
        scope.launch { sheet.snapTo((sheet.value - deltaPx / sheetHeight).coerceIn(0f, 1f)) }
    }
    /** `velocity`: px/s del dedo (hacia abajo, positiva). */
    fun releaseSheet(velocity: Float) {
        val open = when {
            velocity < -800f -> true
            velocity > 800f -> false
            else -> sheet.value > 0.5f
        }
        val v = -velocity / sheetHeight  // en fracción de pantalla por segundo
        if (open) openSheet(v) else closeSheet(v)
    }

    fun openDrawer() { scope.launch { drawer.open() } }
    fun closeDrawer() { scope.launch { drawer.close() } }

    fun toast(text: String) {
        toastJob?.cancel()
        toastText = text
        toastJob = scope.launch { delay(2200); toastText = null }
    }

    fun toggleFavorite(track: Track) {
        val added = user.toggleFavorite(track.path)
        toast(if (added) "En favoritas" else "Quitada de favoritas")
    }

    fun shuffleAll() {
        val tracks = library.tracks
        if (tracks.isNotEmpty()) player.play(tracks, -1, shuffled = true)
    }

    fun rescan() {
        scope.launch {
            runCatching { libraryStore.load() }
            toast("Biblioteca al día: ${items(library.tracks.size)}")
        }
    }

    /** Otro perfil: otra biblioteca, otra cola y otros ajustes. Lo abierto encima ya no tiene sentido. */
    fun switchProfile(id: String, keepPages: Boolean = false, after: suspend () -> Unit = {}) {
        if (id == profile.id) return
        scope.launch {
            io.github.gimi34.nomada.library.switchProfile(context, id)
            after()
            if (!keepPages) pages.clear()
            libraryView = 0
            showLyrics = false
            closeSheet()
            pager.scrollToPage(0)
            toast("Perfil «${profile.name}»")
        }
    }

    fun setSeasonsBy(by: String) {
        user.updateSettings { it.copy(seasonsBy = by) }
        scope.launch { libraryStore.setSeasonsBy(by) }
    }

    fun setHiddenFolders(folders: Set<String>) {
        user.updateSettings { it.copy(hiddenFolders = folders.toList()) }
        scope.launch { libraryStore.setHidden(folders) }
    }

}

val LocalApp = staticCompositionLocalOf<AppState> { error("Sin AppState") }

fun songs(n: Int) = if (n == 1) "1 canción" else "$n canciones"
fun episodes(n: Int) = if (n == 1) "1 episodio" else "$n episodios"
/** «N canciones» o «N episodios», según el perfil. */
fun AppState.items(n: Int) = if (podcast) episodes(n) else songs(n)
fun albums(n: Int) = if (n == 1) "1 álbum" else "$n álbumes"

/**
 * `value`, salvo mientras `hidden`: entonces se queda el último que se vio. Así lo que está tapado
 * (el mini reproductor bajo «Sonando», o «Sonando» cerrada) no arma carátulas y transiciones nuevas
 * en cada cambio de canción; se pone al día al volver a verse.
 */
@androidx.compose.runtime.Composable
fun <T> holdWhile(hidden: Boolean, value: T): T {
    val held = androidx.compose.runtime.remember { arrayOf<Any?>(value) }
    if (!hidden) held[0] = value
    @Suppress("UNCHECKED_CAST")
    return held[0] as T
}
