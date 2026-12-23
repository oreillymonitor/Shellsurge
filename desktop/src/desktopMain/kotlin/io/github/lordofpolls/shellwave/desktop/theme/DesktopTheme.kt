package io.github.lordofpolls.shellwave.desktop.theme

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.lordofpolls.shellwave.core.prefs.ColourTheme
import io.github.lordofpolls.shellwave.ui.design.LocalDesktopAccentColorArgb
import io.github.lordofpolls.shellwave.ui.design.ShellwaveTheme

/**
 * Desktop design tokens (DESIGN_SPEC.md §2). The Android spacing/radius values are lifted from
 * `HomeScreen.kt`, `HostCard.kt` and `ActionTrayChip.kt`; the desktop-only dimensions follow the
 * density guidance in `specs/001-linux-desktop-client/plan.md` (32-36dp controls, not 48dp touch
 * targets).
 */
object DesktopSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    /** `HomeScreen.ScreenMargin`. */
    val screenMargin = 16.dp
    /** `HomeScreen.SectionGap`. */
    val sectionGap = 24.dp
    /** Gap between list rows (`HomeScreen` LazyColumn `spacedBy(8.dp)`). */
    val listGap = 8.dp
}

object DesktopRadii {
    /** `ActionTrayChip`, `FingerprintBlock`, `LiveSessionStrip`. */
    val chip = 8.dp
    /** Buttons inside banners. */
    val button = 10.dp
    /** `Card` / update banner. */
    val card = 12.dp
    /** M3 `extraLarge`; used by `AlertDialog`. */
    val dialog = 28.dp
}

object DesktopDims {
    /** Icon buttons in dense chrome (tab strip, pane headers). */
    val iconButton = 32.dp
    val iconGlyph = 18.dp
    val controlHeight = 36.dp
    val paneHeader = 48.dp
    val tabHeight = 38.dp
    val toolbarHeight = 36.dp

    val sidebarDefault = 380.dp
    val railWidth = 48.dp
    val sidebarMin = 240.dp
    val sidebarMax = 640.dp
    /** The sidebar never takes more than this fraction of the window, so the terminal keeps room. */
    const val SIDEBAR_MAX_FRACTION = 0.5f
    val resizeHandle = 6.dp

    /** `ReadableInset`: forms and lists stay a 640dp column on wide panes. */
    val readableMax = 640.dp

    /** Minimum AWT window size, so resizing can never collapse the shell. */
    const val MIN_WINDOW_WIDTH_PX = 720
    const val MIN_WINDOW_HEIGHT_PX = 480
}

/** M3 shape scale with the spec's radii: chip 8, card/banner 12, dialog 28. */
val DesktopShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(DesktopRadii.chip),
    medium = RoundedCornerShape(DesktopRadii.card),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(DesktopRadii.dialog),
)

/**
 * The one theme entry point for the desktop window. It delegates colours and typography to the
 * shared [ShellwaveTheme] (the same palettes the Android app ships), adds the shape scale, and
 * paints the window background, which Compose Desktop does not do on its own.
 *
 * Wrap the *whole* window content, dialogs included: `AlertDialog` opens a separate AWT window
 * that inherits composition locals, so a dialog composed outside this call renders with the
 * unthemed M3 defaults.
 */
@Composable
fun ShellSurgeDesktopTheme(
    darkTheme: Boolean,
    colourTheme: ColourTheme,
    systemAccentColorArgb: Int? = null,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalDesktopAccentColorArgb provides systemAccentColorArgb) {
        ShellwaveTheme(darkTheme = darkTheme, colourTheme = colourTheme) {
            MaterialTheme(
                colorScheme = MaterialTheme.colorScheme,
                typography = MaterialTheme.typography,
                shapes = DesktopShapes,
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    content = content,
                )
            }
        }
    }
}
