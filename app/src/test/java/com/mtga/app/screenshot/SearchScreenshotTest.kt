package com.mtga.app.screenshot

import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.di.appModule
import com.mtga.app.feature.search.SearchContent
import com.mtga.app.feature.search.SearchUiState
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The real Search screen (requests.md point 72): SearchContent, the stateless part SearchScreen calls, over fixed data:
 * the field empty, "artemis" typed with three matches (PostCard marks the typed words with MarkedText), "zzzz" typed
 * with no match. Pictures search_screen_empty, search_screen_typed, search_screen_nomatch, each on a phone and a tablet
 * by day and by night, then search_screen_*_edge_font200 and _edge_narrow. Koin is started with the app's module, as
 * the post cards ask for it.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SearchScreenshotTest.kt#SearchScreenshotTest
 * not ported: the view model, the focus request (no keyboard on the JVM), the media viewer and the downloader
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class SearchScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    // The bar's height is measured after the first frame: frames are given before the picture.
    private fun settle() {
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    // Saved posts that carry the word, in several letter cases.
    private val results = listOf(
        Post(
            id = "1850000000000000051", authorHandle = "NASA", authorName = "NASA",
            text = "Artemis II rolls out to the pad next week. The Artemis crew trained in the lab today.",
            publishedAtMillis = FIXED_NOW - 2 * 60 * 60 * 1000,
            permalink = "https://x.com/NASA/status/1850000000000000051",
            stats = PostStats(replies = 128, reposts = 412, likes = 9_300)
        ),
        Post(
            id = "1850000000000000052", authorHandle = "esa", authorName = "ESA",
            text = "Our service module for ARTEMIS III left Bremen this morning.",
            publishedAtMillis = FIXED_NOW - 26 * 60 * 60 * 1000,
            permalink = "https://x.com/esa/status/1850000000000000052",
            stats = PostStats(replies = 41, reposts = 97, likes = 2_100)
        ),
        Post(
            id = "1850000000000000053", authorHandle = "marie_k", authorName = "Marie K",
            text = "Took the class to the museum: the artemis model was the hit of the day.",
            publishedAtMillis = FIXED_NOW - 3 * 24 * 60 * 60 * 1000,
            permalink = "https://x.com/marie_k/status/1850000000000000053",
            stats = PostStats(replies = 2, reposts = 1, likes = 30)
        )
    )

    @Composable
    private fun Search(typed: String, found: List<Post>) {
        SearchContent(
            state = SearchUiState(query = typed, loaded = true, savedCount = 1_204, results = found),
            typed = typed,
            showCounts = true,
            onQueryChange = {},
            onOpenPost = {},
            onOpenProfile = {},
            onDownload = { _, _ -> },
            focusRequest = false
        )
    }

    @Test
    fun empty() = capture("search_screen_empty", interact = ::settle) { Search("", emptyList()) }

    @Test
    fun typed() = capture("search_screen_typed", interact = ::settle) { Search("artemis", results) }

    @Test
    fun nomatch() = capture("search_screen_nomatch", interact = ::settle) { Search("zzzz", emptyList()) }

    @Test
    fun emptyEdge() = captureEdge("search_screen_empty", interact = ::settle) { Search("", emptyList()) }

    @Test
    fun typedEdge() = captureEdge("search_screen_typed", interact = ::settle) { Search("artemis", results) }

    @Test
    fun nomatchEdge() = captureEdge("search_screen_nomatch", interact = ::settle) { Search("zzzz", emptyList()) }
}
