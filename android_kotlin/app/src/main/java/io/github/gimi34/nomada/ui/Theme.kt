package io.github.gimi34.nomada.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb

// La identidad de Nómada: oscuro con un color de acento (naranja de serie, el de escritorio)
private val accentState = mutableStateOf(Color(0xFFFF7A1A))

/** El acento del tema elegido. Leerlo dentro de un @Composable hace que se repinte al cambiar. */
val Accent: Color get() = accentState.value

fun setAccent(color: Color) { accentState.value = color }

private val backdropState = mutableStateOf(Color.Unspecified)

/** Con el tema dinámico, el tono de la carátula para teñir el fondo; si no, sin especificar. */
val Backdrop: Color get() = backdropState.value

fun setBackdrop(color: Color) { backdropState.value = color }

/**
 * El fondo de la app: con el tema dinámico, un degradado desde el color de la carátula. Se funde al
 * cambiar de canción y se lee al dibujar (no reconstruye nada).
 */
@Composable
fun Modifier.dynamicBackground(): Modifier {
    val target = Backdrop
    val tint = androidx.compose.animation.animateColorAsState(
        if (target.isSpecified) target else Window, androidx.compose.animation.core.tween(700), label = "backdrop",
    )
    return drawBehind {
        drawRect(Window)
        if (tint.value != Window) drawRect(Brush.verticalGradient(0f to tint.value, 0.65f to Window))
    }
}

/** Envuelve la app con [dynamicBackground] en un ámbito propio: el contenido no se rehace al cambiar el tinte. */
@Composable
fun DynamicBackground(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().dynamicBackground()) { content() }
}

val Window = Color(0xFF0E0E10)
val Surface = Color(0xFF18181B)
val SurfaceHigh = Color(0xFF232327)
val TextMain = Color(0xFFF2F2F3)
const val DIM = 0.7f  // opacidad del texto secundario: ≥ 6:1 sobre el fondo

// Movimiento: una sola curva (sale rápido y se posa) y tres duraciones
val MotionEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
const val MOTION_FAST = 150
const val MOTION_MENU = 200
const val MOTION_PAGE = 350
fun <T> motion(ms: Int = MOTION_PAGE) = tween<T>(ms, easing = MotionEasing)

data class ThemeOption(val key: String, val name: String, val color: Color)

val THEMES = listOf(
    ThemeOption("orange", "Naranja", Color(0xFFFF7A1A)),
    ThemeOption("amber", "Ámbar", Color(0xFFFFB020)),
    ThemeOption("red", "Rojo", Color(0xFFFF4D5E)),
    ThemeOption("pink", "Rosa", Color(0xFFFF5FA2)),
    ThemeOption("purple", "Morado", Color(0xFFA78BFA)),
    ThemeOption("blue", "Azul", Color(0xFF4DA3FF)),
    ThemeOption("teal", "Turquesa", Color(0xFF2DD4BF)),
    ThemeOption("green", "Verde", Color(0xFF4ADE80)),
)
const val DYNAMIC = "dynamic"

fun themeName(key: String) = if (key == DYNAMIC) "Dinámico" else THEMES.firstOrNull { it.key == key }?.name ?: "Naranja"
fun themeColor(key: String) = THEMES.firstOrNull { it.key == key }?.color ?: THEMES.first().color

/** Un color de carátula llevado a un acento vivo que se lee sobre el fondo oscuro. */
fun Color.vivid(): Color {
    val hsl = FloatArray(3)
    androidx.core.graphics.ColorUtils.colorToHSL(toArgb(), hsl)
    if (hsl[1] < 0.15f) return THEMES.first().color  // gris: no hay color que sacar
    hsl[1] = hsl[1].coerceAtLeast(0.65f)
    hsl[2] = 0.62f
    return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
}

/** Un color sobre otro, con la transparencia del primero (para los fondos teñidos). */
fun Color.tint(alpha: Float) = copy(alpha = alpha)

/**
 * El tema de Material de toda la app, con un color **fijo** (`base`: el del tema elegido). Material
 * guarda sus colores de forma que, si cambian, se reconstruye la app entera: con el tema dinámico
 * eso pasaba en cada cambio de canción. Lo poco de Material que lleva el acento (ajustes, diálogos)
 * va dentro de [AccentMaterial].
 */
@Composable
fun NomadaTheme(base: Color, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = remember(base) { schemeOf(base) }, content = content)
}

/** Lo de dentro usa el acento actual (el de la carátula con el tema dinámico) en Material. */
@Composable
fun AccentMaterial(content: @Composable () -> Unit) {
    val accent = Accent
    MaterialTheme(colorScheme = remember(accent) { schemeOf(accent) }, content = content)
}

private fun schemeOf(accent: Color) =
        darkColorScheme(
            primary = accent,
            onPrimary = Color.Black,
            secondary = accent,
            secondaryContainer = accent.copy(alpha = 0.22f),
            onSecondaryContainer = TextMain,
            background = Window,
            onBackground = TextMain,
            surface = Window,
            onSurface = TextMain,
            surfaceVariant = Surface,
            onSurfaceVariant = TextMain.copy(alpha = DIM),
            surfaceContainer = Surface,
            surfaceContainerHigh = SurfaceHigh,
            surfaceContainerHighest = SurfaceHigh,
            surfaceContainerLow = Surface,
            surfaceContainerLowest = Window,
            outline = Color(0xFF3A3A40),
            outlineVariant = Color(0xFF2A2A2F),
        )
