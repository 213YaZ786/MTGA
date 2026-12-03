package com.mtga.app.screenshot

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.link.LinkExpansion
import com.mtga.app.core.link.LinkSheet
import com.mtga.app.navigation.ReadableScroll
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.glassGround
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What Expand tells in the link sheet, drawn by the links kit's own LinkSheet (core/link/LinkSheet.kt; requests.md
 * point 71: the real composable, no copy). The sheet is a Dialog, a window of its own, so every picture is the window's
 * (ScreenshotBase's capture with window = true). Its Expand is given the answer of each picture, and tapped through its
 * own OnClick action, as Compose's testing guide acts on a node found by its text:
 * https://developer.android.com/develop/ui/compose/testing/interactions
 * Pictures: link_sheet_expand_draft (t.co/abc123 with Expand), link_sheet_expanded_draft (after Expand, the address
 * replaced by https://www.example.com/article, no Expand since example.com is no shortener), link_sheet_no_address_draft
 * (the shortener gives no address), link_sheet_unreached_draft (it could not be reached), link_sheet_plain_draft
 * (https://www.example.com/page, no Expand); phone and tablet, light and dark, with _edge_font200 and _edge_narrow.
 * As Frontr's dialogs drawn by the app's own composables:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/DialogLinesScreenshotTest.kt#DialogLinesScreenshotTest
 * not ported: DialogLinesScreenshotTest's ErrorPanel, DeleteFolderDialog, FolderDialog and Settings pictures (other
 * dialogs), its onPhone, drawn and shot (captureEdgeWindow below takes their place)
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class LinkSheetExpandDraftScreenshotTest : ScreenshotBase() {

    // t.co is put in the list of shorteners for the test (Shorteners.install): the app reads it from its assets, attached
    // by MtgaApplication, which these pictures do not run. As Frontr's LinkSheetExpandDraftScreenshotTest#shortenersInPlace,
    // on JUnit's Before and After:
    // https://github.com/junit-team/junit4/blob/main/src/main/java/org/junit/Before.java#Before
    @org.junit.Before
    fun shortenersInPlace() = com.mtga.app.core.link.Shorteners.install(com.mtga.app.core.link.Shorteners.parse("t.co"))

    // Frontr's LinkSheetExpandDraftScreenshotTest#shortenersOut, the list emptied for the next test:
    // https://github.com/junit-team/junit4/blob/main/src/main/java/org/junit/Before.java#Before
    @org.junit.After
    fun shortenersOut() = com.mtga.app.core.link.Shorteners.install(null)

    private val short = "https://t.co/abc123"
    private val lands = LinkExpansion.Lands("https://www.example.com/article")

    @Test
    fun expand() = capture("link_sheet_expand_draft", window = true) { Sheet(short, lands) }

    @Test
    fun expandEdge() = captureEdgeWindow("link_sheet_expand_draft") { Sheet(short, lands) }

    @Test
    fun expanded() = capture("link_sheet_expanded_draft", interact = ::tapExpand, window = true) { Sheet(short, lands) }

    @Test
    fun expandedEdge() = captureEdgeWindow("link_sheet_expanded_draft", interact = ::tapExpand) { Sheet(short, lands) }

    @Test
    fun noAddress() = capture("link_sheet_no_address_draft", interact = ::tapExpand, window = true) {
        Sheet(short, LinkExpansion.Stays(200))
    }

    @Test
    fun noAddressEdge() = captureEdgeWindow("link_sheet_no_address_draft", interact = ::tapExpand) {
        Sheet(short, LinkExpansion.Stays(200))
    }

    @Test
    fun unreached() = capture("link_sheet_unreached_draft", interact = ::tapExpand, window = true) {
        Sheet(short, LinkExpansion.Unreached)
    }

    @Test
    fun unreachedEdge() = captureEdgeWindow("link_sheet_unreached_draft", interact = ::tapExpand) {
        Sheet(short, LinkExpansion.Unreached)
    }

    @Test
    fun plain() = capture("link_sheet_plain_draft", window = true) { Sheet("https://www.example.com/page", lands) }

    @Test
    fun plainEdge() = captureEdgeWindow("link_sheet_plain_draft") { Sheet("https://www.example.com/page", lands) }

    // The app's own sheet, its Expand answering [answer] at once.
    @Composable
    private fun Sheet(url: String, answer: LinkExpansion) {
        LinkSheet(url = url, onDismiss = {}, onOpen = {}, expand = { answer })
    }

    // Expand through its own OnClick action: no position on screen, no ripple caught mid-way.
    private fun tapExpand() {
        compose.onNode(hasText("Expand") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    // ScreenshotBase's captureEdge with the window's capture, since the sheet is a window of its own (onRoot finds two
    // roots), as AlertDraftScreenshotTest's: 200 % text and a 360 dp phone, by day, qualifiers and font put back after.
    private fun captureEdgeWindow(name: String, interact: () -> Unit = {}, body: @Composable () -> Unit) {
        val savedQualifiers = RuntimeEnvironment.getQualifiers()
        val savedFontScale = RuntimeEnvironment.getFontScale()
        try {
            listOf(
                Triple("font200", "w411dp-h914dp-420dpi", 2f),
                Triple("narrow", "w360dp-h760dp-xhdpi", 1f)
            ).forEach { (edge, qualifiers, fontScale) ->
                RuntimeEnvironment.setQualifiers(qualifiers)
                RuntimeEnvironment.setFontScale(fontScale)
                val picture = edgePictures++
                compose.activity.setContent {
                    CompositionLocalProvider(LocalInspectionMode provides true) {
                        MtgaTheme(darkTheme = false, dynamicColor = false) {
                            val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                            CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                                key(picture) {
                                    Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                                        ReadableScroll { body() }
                                    }
                                }
                            }
                        }
                    }
                }
                compose.waitForIdle()
                interact()
                captureScreenRoboImage("src/test/screenshots/${name}_edge_${edge}.png", roborazziOptions = edgeOptions)
            }
        } finally {
            RuntimeEnvironment.setQualifiers(savedQualifiers)
            if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
        }
    }

    // ScreenshotBase's pictures counter, for the edge pictures: a key per picture gives each its own saved state.
    private var edgePictures = 1000

    // ScreenshotBase's options: pixel-perfect, recorded at half size.
    private val edgeOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f),
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5)
    )
}
