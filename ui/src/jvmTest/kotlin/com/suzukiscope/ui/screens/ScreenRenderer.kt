package com.suzukiscope.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.suzukiscope.ui.SuzukiScopeTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.Surface as Bitmap

/** A phone's screen in pixels, its pixels per dp, and the user's font size setting. */
data class Phone(val name: String, val width: Int, val height: Int, val density: Float, val fontScale: Float = 1f)

/** Draws a screen off-screen at a phone's size, presses things by their text, and saves pictures. */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class ScreenRenderer(private val phone: Phone, private val folder: File, content: @Composable () -> Unit) : AutoCloseable {
    private var nanos = 0L
    private val bitmap = Bitmap.makeRasterN32Premul(phone.width, phone.height)

    /** The page, then any menu or dialog over it. */
    private val owners = LinkedHashSet<SemanticsOwner>()

    private val platform = object : PlatformContext by PlatformContext.Empty {
        // Menus place themselves by the window's size.
        override val windowInfo = object : WindowInfo {
            override val isWindowFocused = true
            override val containerSize = IntSize(phone.width, phone.height)
        }
        override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
            override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners += semanticsOwner }
            override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners -= semanticsOwner }
            override fun onSemanticsChange(semanticsOwner: SemanticsOwner) = Unit
            override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) = Unit
        }
    }

    private val scene = CanvasLayersComposeScene(
        density = Density(phone.density, phone.fontScale),
        size = IntSize(phone.width, phone.height),
        coroutineContext = Dispatchers.Unconfined,
        composeSceneContext = object : ComposeSceneContext {
            override val platformContext: PlatformContext = platform
        },
    )

    init {
        scene.setContent {
            SuzukiScopeTheme {
                val base = MaterialTheme.typography
                MaterialTheme(colorScheme = MaterialTheme.colorScheme, typography = remember { base.withPhoneFont() }) {
                    Surface(Modifier.fillMaxSize()) { Box(Modifier.background(MaterialTheme.colorScheme.background)) { content() } }
                }
            }
        }
    }

    /** Runs [ms] of animations and effects. */
    fun settle(ms: Long = 1_000) {
        repeat((ms / FRAME_MS).toInt()) {
            nanos += FRAME_MS * 1_000_000
            bitmap.canvas.clear(0)
            scene.render(bitmap.canvas.asComposeCanvas(), nanos)
            Thread.sleep(2)
        }
    }

    private fun nodes(): List<SemanticsNode> = owners.toList().asReversed().flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }

    private fun SemanticsNode.says(text: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { text in it.text } ||
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { text in it }

    /** Presses the first thing that says [text] (its text or its description for screen readers). */
    fun press(text: String) {
        val node = nodes().firstOrNull { it.says(text) && it.config.contains(SemanticsActions.OnClick) }
            ?: error("Nothing to press says \"$text\" on ${phone.name}; there is: " +
                nodes().flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() })
        node.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
    }

    /** Scrolls the page by a share of its height; positive goes down the page. */
    fun scroll(screens: Float) {
        repeat(20) {
            scene.sendPointerEvent(
                PointerEventType.Scroll, Offset(phone.width / 2f, phone.height / 2f),
                scrollDelta = Offset(0f, screens * phone.height / phone.density / 20f / SCROLL_DP_PER_TICK),
            )
            settle(FRAME_MS * 2)
        }
        settle(500)
    }

    fun save(name: String) {
        settle(FRAME_MS * 4)
        val image = bitmap.makeImageSnapshot()
        folder.mkdirs()
        File(folder, "$name-${phone.name}.png").writeBytes(image.encodeToData()!!.bytes)
    }

    override fun close() = scene.close()

    companion object {
        private const val FRAME_MS = 16L
        private const val SCROLL_DP_PER_TICK = 64f

        /**
         * Android's own font when installed (fonts-roboto-unhinted), as line breaks only match a phone with it; else
         * Liberation Sans, which is close in width.
         */
        private val phoneFont: Pair<String, FontFamily>? by lazy {
            fun family(name: String, vararg styles: Pair<String, FontWeight>): FontFamily? = styles
                .mapNotNull { (style, weight) ->
                    File("/usr/share/fonts").walkTopDown().firstOrNull { it.name == "$name-$style.ttf" }?.let { Font(it, weight) }
                }
                .takeIf { it.isNotEmpty() }?.let { FontFamily(it) }
            family("Roboto", "Regular" to FontWeight.Normal, "Medium" to FontWeight.Medium, "Bold" to FontWeight.Bold)?.let { "Roboto" to it }
                ?: family("LiberationSans", "Regular" to FontWeight.Normal, "Bold" to FontWeight.Bold)?.let { "Liberation Sans (not Android's, so line breaks may differ)" to it }
        }
        val fontName: String get() = phoneFont?.first ?: "the system's default, so line breaks will differ"

        private fun Typography.withPhoneFont(): Typography {
            val f = phoneFont?.second ?: return this
            return Typography(
                displayLarge.copy(fontFamily = f), displayMedium.copy(fontFamily = f), displaySmall.copy(fontFamily = f),
                headlineLarge.copy(fontFamily = f), headlineMedium.copy(fontFamily = f), headlineSmall.copy(fontFamily = f),
                titleLarge.copy(fontFamily = f), titleMedium.copy(fontFamily = f), titleSmall.copy(fontFamily = f),
                bodyLarge.copy(fontFamily = f), bodyMedium.copy(fontFamily = f), bodySmall.copy(fontFamily = f),
                labelLarge.copy(fontFamily = f), labelMedium.copy(fontFamily = f), labelSmall.copy(fontFamily = f),
            )
        }
    }
}
