package com.mtga.app.screenshot

import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.feature.media.SavedCell
import com.mtga.app.feature.media.SavedHeader
import com.mtga.app.feature.media.SavedMediaContent
import com.mtga.app.feature.media.SavedMediaUiState
import com.mtga.app.feature.media.SavedPostBar
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The real Saved media page (requests.md point 74): SavedMediaContent, the stateless part SavedMediaScreen calls, with
 * its bare title pinned, no bar and no arrow, the total as its first row, two accounts with their posts and cells
 * (pictures and videos, no file read: the cells are drawn empty, a video with its mark); and the page with nothing
 * saved. Pictures saved_media_files and saved_media_empty, each on a phone and a tablet by day and by night, then
 * _edge_font200 and _edge_narrow.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SearchScreenshotTest.kt#SearchScreenshotTest
 * as MTGA's SearchScreenshotTest
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class SavedMediaScreenshotTest : ScreenshotBase() {

    // The title's height is measured after the first frame: frames are given before the picture.
    private fun settle() {
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    private val files = SavedMediaUiState(
        loading = false,
        rows = listOf(
            SavedHeader("NASA", files = 5, appFiles = 5, appBytes = 48_300_000),
            SavedPostBar("1850000000000000061", files = 3, appBytes = 41_000_000),
            SavedCell("1850000000000000061", 0, null, video = true),
            SavedCell("1850000000000000061", 1, null, video = false),
            SavedCell("1850000000000000061", 2, null, video = false),
            SavedPostBar("1850000000000000062", files = 2, appBytes = 7_300_000),
            SavedCell("1850000000000000062", 0, null, video = false),
            SavedCell("1850000000000000062", 1, null, video = false),
            SavedHeader("a_very_long_handle_name", files = 1, appFiles = 0, appBytes = 0),
            SavedPostBar("1850000000000000063", files = 1, appBytes = 0),
            SavedCell("1850000000000000063", 0, null, video = true)
        ),
        fileCount = 6,
        appBytes = 48_300_000
    )

    private val empty = SavedMediaUiState(loading = false)

    @Composable
    private fun Page(state: SavedMediaUiState) {
        SavedMediaContent(state = state, onOpenPost = {}, onDeleteAccount = {}, onDeletePost = {})
    }

    @Test
    fun withFiles() = capture("saved_media_files", interact = ::settle) { Page(files) }

    @Test
    fun withFilesEdge() = captureEdge("saved_media_files", interact = ::settle) { Page(files) }

    // Point 78: saved media of many accounts, drawn once scrolled by a swipe under a 48 dp status bar
    // (ScreenshotBase's statusBarThenSwipe, after the post page's `scrolled`).
    // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#scrolled
    private val manyFiles = files.copy(
        rows = files.rows + (1..8).flatMap { n ->
            listOf(
                SavedHeader("reader$n", files = 3, appFiles = 3, appBytes = 2_400_000),
                SavedPostBar("18500000000000007%02d".format(n), files = 3, appBytes = 2_400_000),
                SavedCell("18500000000000007%02d".format(n), 0, null, video = false),
                SavedCell("18500000000000007%02d".format(n), 1, null, video = false),
                SavedCell("18500000000000007%02d".format(n), 2, null, video = true)
            )
        },
        fileCount = 30,
        appBytes = 67_500_000
    )

    @Test
    fun scrolled() = capture("saved_media_scrolled", interact = {
        settle()
        statusBarThenSwipe()
    }, phoneOnly = true) { Page(manyFiles) }

    @Test
    fun empty() = capture("saved_media_empty", interact = ::settle) { Page(empty) }

    @Test
    fun emptyEdge() = captureEdge("saved_media_empty", interact = ::settle) { Page(empty) }
}
