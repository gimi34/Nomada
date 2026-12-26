package io.github.gimi34.nomada.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gimi34.nomada.BuildConfig
import io.github.gimi34.nomada.R
import io.github.gimi34.nomada.library.FAVORITES_KEY
import io.github.gimi34.nomada.library.GroupKind
import io.github.gimi34.nomada.library.Library
import io.github.gimi34.nomada.library.LibraryData
import io.github.gimi34.nomada.library.UserData
import io.github.gimi34.nomada.playback.PlayerState
import kotlin.math.roundToInt

@Composable
fun NomadaApp(libraryState: State<LibraryData>, player: PlayerState, hasPermission: Boolean, onAskPermission: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { TAB_NAMES.size }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val profile = io.github.gimi34.nomada.library.Profiles.active.collectAsState()
    val episodes = UserData.get(context).episodes.collectAsState()
    val app = remember {
        AppState(context.applicationContext, player, UserData.get(context), Library.get(context), libraryState, profile, episodes, scope, pager, drawer)
    }
    val settings by app.user.settings.collectAsState()

    FollowAccent(player, settings.theme)

    CompositionLocalProvider(LocalApp provides app) {
        NomadaTheme(base = themeColor(settings.theme)) {
            DynamicBackground {
                Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = TextMain) {
                    val library = app.library
                    when {
                        !hasPermission -> PermissionScreen(onAskPermission)
                        !library.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Accent)
                        }
                        else -> Main(app)
                    }
                }
            }
        }
    }
}

@Composable
private fun Main(app: AppState) {
    val activity = LocalContext.current as? Activity
    val density = LocalDensity.current
    val width = LocalConfiguration.current.screenWidthDp.dp

    // Atrás: el panel, luego «Sonando», luego la página de encima, luego la pestaña de la
    // biblioteca, luego Inicio. En Inicio, la app pasa a segundo plano (sigue sonando).
    BackHandler {
        when {
            app.drawer.isOpen -> app.closeDrawer()
            app.sheet.targetValue > 0f && app.showLyrics -> app.showLyrics = false  // la letra vuelve a la portada
            app.sheet.targetValue > 0f -> app.closeSheet()
            app.pages.isNotEmpty() -> app.back()
            app.tab == 1 && app.libraryView != 0 -> app.libraryView = 0
            app.tab != 0 -> app.goTab(0)
            else -> activity?.moveTaskToBack(true)
        }
    }

    ModalNavigationDrawer(
        drawerState = app.drawer,
        gesturesEnabled = app.drawer.isOpen,  // se abre con ☰ (deslizar es para cambiar de apartado)
        scrimColor = Color.Black.copy(alpha = 0.5f),
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(minOf(width * 0.84f, 360.dp)),
                drawerContainerColor = Surface,
                drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
            ) { SidePanel(app) }
        },
    ) {
        Box(Modifier.fillMaxSize().onSizeChanged { app.sheetHeight = it.height.toFloat().coerceAtLeast(1f) }) {
            // ------------------------------------------------ apartados (Inicio, Biblioteca, Colección)
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                TopBar(app)
                HorizontalPager(
                    state = app.pager,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 2,  // los tres apartados quedan construidos: deslizar no los arma a medias
                    key = { it },
                ) { page ->
                    when (page) {
                        0 -> HomeTab()
                        1 -> LibraryTab()
                        else -> CollectionTab()
                    }
                }
            }

            // ------------------------------------------------ páginas encima de los apartados
            val top = app.pages.lastOrNull()
            val depth = app.pages.size
            AnimatedContent(
                targetState = top to depth,
                transitionSpec = {
                    val forward = targetState.second > initialState.second
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(motion()) { it / 4 * dir } + fadeIn(motion())) togetherWith
                        (slideOutHorizontally(motion()) { -it / 4 * dir } + fadeOut(motion(MOTION_FAST)))
                },
                contentKey = { it.first },
                label = "pages",
            ) { (page, _) ->
                if (page != null) {
                    Box(Modifier.fillMaxSize().dynamicBackground().clickable(remember { MutableInteractionSource() }, null) {}) {
                        AccentMaterial { PageContent(page) }
                    }
                }
            }

            // ------------------------------------------------ barra inferior con el mini reproductor
            Dock(
                app,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                    .onSizeChanged { app.dockHeight = with(density) { it.height.toDp() } + 8.dp },
            )

            // ------------------------------------------------ «Sonando»: sube desde el mini reproductor
            // La posición de la hoja solo se lee al dibujar (graphicsLayer/offset): leerla aquí
            // recomponía toda la pantalla en cada fotograma mientras la hoja se movía.
            val sheetShown by remember { derivedStateOf { app.sheet.value > 0f } }
            // Solo si hay o no canción: leer la canción aquí reconstruía toda la pantalla al cambiarla
            val hasSong by remember { derivedStateOf { app.player.current != null } }
            if (sheetShown) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = app.sheet.value }
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable(remember { MutableInteractionSource() }, null) { app.closeSheet() },
                )
            }
            // Se queda compuesta (fuera de la pantalla) mientras haya canción: al abrirla no hay
            // que construirla en el primer fotograma, que era el tirón del principio
            if (hasSong) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .offset { IntOffset(0, ((1f - app.sheet.value) * app.sheetHeight).roundToInt()) }
                        .graphicsLayer { alpha = if (app.sheet.value > 0f) 1f else 0f },
                ) { NowPlaying() }
            } else if (sheetShown) {
                LaunchedEffect(Unit) { app.closeSheet() }
            }

            Toast(app, Modifier.align(Alignment.BottomCenter))
        }
    }

    // Menús y diálogos que se abren desde cualquier sitio
    AccentMaterial {
        app.trackMenu?.let { TrackSheet(it) }
        app.playlistDialog?.let { PlaylistDialog(it) }
        if (app.sleepDialog) SleepDialog()
    }
}

@Composable
private fun PageContent(page: Page) {
    when (page) {
        is Page.AlbumP -> AlbumPage(page.id)
        is Page.SeasonP -> SeasonPage(page.key)
        is Page.GroupP -> GroupPage(page.kind, page.name)
        is Page.PlaylistP -> PlaylistPage(page.key)
        Page.Queue -> QueuePage()
        Page.History -> HistoryPage()
        Page.Stats -> StatsPage()
        is Page.InfoP -> InfoPage(page.trackId)
        Page.Search -> SearchPage()
        Page.Settings -> SettingsPage()
        is Page.SettingsGroup -> SettingsGroupPage(page.group)
        is Page.SoundP -> SoundPage(page.what)
    }
}

/** ☰ (panel lateral), el nombre del apartado y la lupa. El título entra con un fundido al cambiar. */
@Composable
private fun TopBar(app: AppState) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(Icons.Rounded.Menu, "Menú") { app.openDrawer() }
        AnimatedContent(
            targetState = if (app.tab == 0) "Nómada" else TAB_NAMES[app.tab],
            transitionSpec = {
                (fadeIn(motion()) + slideInVertically(motion()) { it / 3 }) togetherWith fadeOut(motion(MOTION_FAST))
            },
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
            label = "title",
        ) { title ->
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        RoundIcon(Icons.Rounded.Search, "Buscar") { app.open(Page.Search) }
    }
}

/** Aviso breve encima de la barra inferior. */
@Composable
private fun Toast(app: AppState, modifier: Modifier) {
    AnimatedVisibility(
        visible = app.toastText != null,
        enter = fadeIn(motion(MOTION_MENU)) + slideInVertically(motion(MOTION_MENU)) { it / 3 },
        exit = fadeOut(motion(MOTION_MENU)) + slideOutVertically(motion(MOTION_MENU)) { it / 3 },
        modifier = modifier.navigationBarsPadding().padding(bottom = app.dockHeight + 12.dp),
    ) {
        var last by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
        app.toastText?.let { last = it }
        Text(
            last,
            color = TextMain,
            fontSize = 14.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xF21F1F21))
                .padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}

// ------------------------------------------------------------------ panel lateral
@Composable
private fun SidePanel(app: AppState) {
    fun go(action: () -> Unit) { app.closeDrawer(); action() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Image(
                painterResource(R.mipmap.ic_launcher), null,
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Nómada", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Versión ${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = TextMain.copy(alpha = DIM))
            }
            IconButton(onClick = { go { app.open(Page.Settings) } }) { Icon(Icons.Rounded.Settings, "Ajustes") }
        }
        PanelHeader("Perfil")
        ProfilePicker(
            onPick = { id -> go { app.switchProfile(id) } },
            onManage = { go { app.open(Page.SettingsGroup("profiles")) } },
        )
        PanelHeader("Escuchar")
        if (!app.podcast) PanelEntry(Icons.Rounded.Shuffle, "Aleatorio") { go { app.shuffleAll() } }
        PanelEntry(Icons.Rounded.Favorite, "Favoritas") { go { app.open(Page.PlaylistP(FAVORITES_KEY)) } }
        PanelEntry(Icons.Rounded.History, "Historial") { go { app.open(Page.History) } }
        PanelEntry(Icons.Rounded.Insights, "Estadísticas") { go { app.open(Page.Stats) } }
        PanelEntry(Icons.Rounded.Bedtime, "Temporizador") { go { app.sleepDialog = true } }
        PanelEntry(Icons.Rounded.Equalizer, "Ecualizador") { go { app.open(Page.SoundP("eq")) } }
        PanelHeader("Biblioteca")
        if (app.podcast) {
            PanelEntry(Icons.Rounded.Podcasts, "Episodios") { go { app.openLibraryView(0) } }
            PanelEntry(Icons.Rounded.VideoLibrary, "Temporadas") { go { app.openLibraryView(1) } }
        } else {
            PanelEntry(Icons.Rounded.Album, "Álbumes") { go { app.openLibraryView(1) } }
            PanelEntry(Icons.Rounded.Person, "Artistas") { go { app.openLibraryView(2) } }
            PanelEntry(Icons.Rounded.Category, "Géneros") { go { app.openLibraryView(3) } }
        }
        PanelEntry(Icons.Rounded.Folder, "Elegir carpetas") { go { app.open(Page.SettingsGroup("library")) } }
        PanelEntry(Icons.Rounded.Refresh, if (app.podcast) "Buscar episodios nuevos" else "Buscar canciones nuevas") { go { app.rescan() } }
        Spacer(Modifier.height(8.dp))
        PanelEntry(Icons.Rounded.Settings, "Ajustes") { go { app.open(Page.Settings) } }
        PanelEntry(Icons.Rounded.Info, "Acerca de Nómada") { go { app.open(Page.SettingsGroup("about")) } }
    }
}

/**
 * El perfil, como en escritorio: un desplegable con el activo; al tocarlo se abren los demás para elegir,
 * y debajo «Gestionar perfiles».
 */
@Composable
private fun ProfilePicker(onPick: (String) -> Unit, onManage: () -> Unit) {
    val items by io.github.gimi34.nomada.library.Profiles.items.collectAsState()
    val active by io.github.gimi34.nomada.library.Profiles.active.collectAsState()
    var open by remember { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, motion(MOTION_MENU), label = "profileChevron")
    val border by androidx.compose.animation.animateColorAsState(if (open) Accent else TextMain.copy(alpha = 0.18f), motion(MOTION_FAST), label = "profileBorder")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(20.dp))
            .border(1.dp, border, RoundedCornerShape(20.dp))
            .background(Accent.copy(alpha = 0.08f))
            .animateContentSize(motion(MOTION_MENU)),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TintedIcon(if (active.podcast) Icons.Rounded.Podcasts else Icons.Rounded.MusicNote, 38.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(active.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(active.detail, fontSize = 12.sp, color = TextMain.copy(alpha = DIM), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ExpandMore, if (open) "Cerrar perfiles" else "Elegir perfil", modifier = Modifier.graphicsLayer { rotationZ = turn })
        }
        if (open) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(TextMain.copy(alpha = 0.1f)))
            items.forEach { p ->
                val current = p.id == active.id
                Row(
                    Modifier.fillMaxWidth().clickable { open = false; if (!current) onPick(p.id) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (p.podcast) Icons.Rounded.Podcasts else Icons.Rounded.MusicNote, null,
                        tint = if (current) Accent else TextMain.copy(alpha = 0.8f), modifier = Modifier.padding(start = 8.dp).size(22.dp),
                    )
                    Spacer(Modifier.width(20.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontSize = 15.sp, color = if (current) Accent else TextMain, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (p.name.equals(p.typeName, ignoreCase = true)) p.detail else p.typeName, fontSize = 12.sp, color = TextMain.copy(alpha = DIM))
                    }
                    if (current) Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(20.dp))
                }
            }
            Row(
                Modifier.fillMaxWidth().clickable { open = false; onManage() }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.ManageAccounts, null, tint = Accent, modifier = Modifier.padding(start = 8.dp).size(22.dp))
                Spacer(Modifier.width(20.dp))
                Text("Gestionar perfiles", fontSize = 15.sp, color = Accent)
            }
        }
    }
}

@Composable
private fun PanelHeader(text: String) {
    Text(
        text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Accent,
        modifier = Modifier.padding(start = 24.dp, top = 14.dp, bottom = 4.dp),
    )
}

@Composable
private fun PanelEntry(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = TextMain.copy(alpha = 0.85f), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(text, fontSize = 16.sp)
    }
}

// -------------------------------------------------------------------- arranque
@Composable
private fun PermissionScreen(onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.LibraryMusic, null, tint = Accent, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text("Tu música", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Nómada necesita permiso para leer la música del teléfono. No sale de aquí.",
            color = TextMain.copy(alpha = DIM), textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAsk, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
            Text("Dar permiso")
        }
    }
}

/**
 * Tema: un color fijo, o el de la carátula que suena (Dinámico). Va aparte para que el cambio de
 * canción solo reconstruya esto y no la raíz de la app.
 *
 * El acento cambia de golpe, una vez por canción y un poco después de la carátula. Animarlo
 * reconstruía la app entera en cada fotograma; lo grande que lo lleva (el botón de reproducir,
 * el fondo) se funde solo.
 */
@Composable
private fun FollowAccent(player: io.github.gimi34.nomada.playback.PlayerState, theme: String) {
    val model = coverOf(player.current)
    val raw = if (theme == DYNAMIC) coverColor(model) else null
    // Gris (o sin carátula) de verdad, no «aún calculando»: entonces el fondo vuelve a neutro
    val gray = theme == DYNAMIC && raw == null && hasNoColor(model)
    val accent = raw?.vivid() ?: themeColor(theme)
    // Con el tema dinámico también se tiñe el fondo
    val backdrop = raw?.deep(0.17f) ?: Color.Unspecified
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(accent) {
        // Recolorear la app toca muchos sitios a la vez: se hace cuando la carátula nueva ya llegó,
        // para no juntarlo con la transición del cambio de canción (si se sigue cambiando, espera)
        if (!first) delay(650)
        first = false
        setAccent(accent)
    }
    LaunchedEffect(backdrop, gray) {
        if (backdrop.isSpecified || gray || theme != DYNAMIC) setBackdrop(backdrop)
    }
}
