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
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.mtga.app.feature.accounts.AccountRow
import com.mtga.app.feature.accounts.FoldersContent
import com.mtga.app.navigation.ReadableScroll
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.glassGround
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The real Folders screen (point 73): FoldersContent, the stateless page FoldersScreen calls, over fixed folders: Main,
 * Tech, a folder with a very long name and one with an Arabic name, then none but Main. "New folder" shows at the bottom
 * centre (MovableAction's startFraction), the list's last row clear of it. Pictures folders_screen_three, _open, _empty,
 * _menu and _menu_low, each on a phone and a tablet by day and by night, then _edge_font200 and _edge_narrow.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/FoldersScreenshotTest.kt
 * not ported: the view model, the store, the new folder, rename and delete dialogs (FoldersHoldTest reaches those)
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class FoldersScreenshotTest : ScreenshotBase() {

    // MovableAction places itself after the first frame: frames are given before the picture.
    private fun settle() {
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    private val longName = "Everything about phones, open source systems and the people who build them"
    private val arabicName = "أخبار التقنية والعلوم"
    private val folders = listOf("Main", "Tech", longName, arabicName)
    private val rows = listOf(
        AccountRow("NASA", "NASA", null, FIXED_NOW),
        AccountRow("GrapheneOS", "GrapheneOS", null, FIXED_NOW, folder = "Tech"),
        AccountRow("fdroidorg", "F-Droid, free and open source Android app repository", null, FIXED_NOW, folder = "Tech"),
        AccountRow("github", "GitHub", null, FIXED_NOW, folder = longName),
        AccountRow("aljazeera", "الجزيرة", null, FIXED_NOW, folder = arabicName)
    )

    // A long press on Tech's row, as a finger does: the real HoldMenu opens, frames let it lift. Compose's own longClick,
    // https://developer.android.com/reference/kotlin/androidx/compose/ui/test/package-summary#(androidx.compose.ui.test.TouchInjectionScope).longClick(androidx.compose.ui.geometry.Offset,kotlin.Long)
    private fun holdTech() {
        settle()
        compose.onNodeWithContentDescription("Tech, closed").performTouchInput { longClick() }
        repeat(30) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    @Test
    fun open() = capture("folders_screen_open", interact = ::settle) { Page(folders, rows, "Tech") }

    // HoldMenu is a Dialog, blurring the activity's window behind it: the picture is the window's (window = true).
    @Test
    fun menu() = capture("folders_screen_menu", interact = ::holdTech, window = true) { Page(folders, rows) }

    // The last folder held once the list is scrolled to its end: no room under it, the actions go above it.
    @Test
    fun menuLow() = capture("folders_screen_menu_low", interact = ::holdLast, window = true) { Page(manyFolders, rows) }

    private val manyFolders = listOf("Main", "Tech") + (1..12).map { "Folder $it" } + longName

    private fun holdLast() {
        settle()
        compose.onNode(hasScrollAction()).performScrollToIndex(manyFolders.size)
        compose.mainClock.advanceTimeBy(2000)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("$longName, closed").performTouchInput { longClick() }
        repeat(30) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    // The menu at 200 % text and on a 360 dp phone: ScreenshotBase's captureEdge with the window's capture, since the
    // menu is a Dialog. The font scale as captureRoboImage sets it, the device by qualifiers as captureMultiDevice:
    // https://github.com/takahirom/roborazzi/blob/main/roborazzi-compose/src/main/java/com/github/takahirom/roborazzi/RoborazziCompose.kt#captureRoboImage
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiDevice
    // not ported: captureRoboImage's own composition and captureMultiDevice's DefaultTestDevices (ScreenshotBase's sizes)
    @Test
    fun menuEdge() {
        val savedQualifiers = RuntimeEnvironment.getQualifiers()
        val savedFontScale = RuntimeEnvironment.getFontScale()
        try {
            listOf(
                Triple("font200", "w411dp-h914dp-420dpi", 2f),
                Triple("narrow", "w360dp-h760dp-xhdpi", 1f)
            ).forEach { (edge, qualifiers, fontScale) ->
                RuntimeEnvironment.setQualifiers(qualifiers)
                RuntimeEnvironment.setFontScale(fontScale)
                compose.activity.setContent {
                    CompositionLocalProvider(LocalInspectionMode provides true) {
                        MtgaTheme(darkTheme = false, dynamicColor = false) {
                            val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                            CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                                key(edge) {
                                    Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                                        ReadableScroll { Page(folders, rows) }
                                    }
                                }
                            }
                        }
                    }
                }
                compose.waitForIdle()
                holdTech()
                captureScreenRoboImage("src/test/screenshots/folders_screen_menu_edge_${edge}.png", roborazziOptions = edgeOptions)
            }
        } finally {
            RuntimeEnvironment.setQualifiers(savedQualifiers)
            if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
        }
    }

    // ScreenshotBase's options: pixel-perfect, recorded at half size.
    private val edgeOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f),
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5)
    )

    @Test
    fun openEdge() = captureEdge("folders_screen_open", interact = ::scrolledToEnd) { Page(folders, rows, "Tech") }

    // The list scrolled to its last folder: the bottom padding leaves it clear of "New folder". Compose's own
    // performScrollToIndex on the scrollable node, as in
    // https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/integration-tests/lazy-tests/src/androidTest/kotlin/androidx/compose/foundation/lazy/LazyListTest.kt
    private fun scrolledToEnd() {
        settle()
        compose.onNode(hasScrollAction()).performScrollToIndex(folders.size)
        compose.mainClock.advanceTimeBy(2000)
        compose.waitForIdle()
    }

    // As FoldersScreen calls it, the ground of ScreenshotBase behind it.
    @Composable
    private fun Page(names: List<String>, shown: List<AccountRow>, opened: String? = null) {
        FoldersContent(
            rows = shown,
            folders = names,
            open = opened,
            snapFraction = null,
            onSnapFraction = {},
            onToggle = {},
            onRename = {},
            onDelete = {},
            onFile = { _, _ -> },
            onCreate = {}
        )
    }

    // Point 78: many folders, Tech open with many accounts (the page opens one folder at a time), drawn once scrolled
    // by a swipe under a 48 dp status bar (ScreenshotBase's statusBarThenSwipe, after the post page's `scrolled`).
    // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#scrolled
    private val manyRows = rows + (1..10).map { n ->
        AccountRow("reader$n", "Reader $n", null, FIXED_NOW, folder = "Tech")
    }

    @Test
    fun scrolled() = capture("folders_screen_scrolled", interact = {
        settle()
        statusBarThenSwipe()
    }, phoneOnly = true) { Page(manyFolders, manyRows, "Tech") }

    @Test
    fun three() = capture("folders_screen_three", interact = ::settle) { Page(folders, rows) }

    @Test
    fun empty() = capture("folders_screen_empty", interact = ::settle) { Page(listOf("Main"), emptyList()) }

    @Test
    fun threeEdge() = captureEdge("folders_screen_three", interact = ::scrolledToEnd) { Page(folders, rows) }

    @Test
    fun emptyEdge() = captureEdge("folders_screen_empty", interact = ::settle) { Page(listOf("Main"), emptyList()) }
}
