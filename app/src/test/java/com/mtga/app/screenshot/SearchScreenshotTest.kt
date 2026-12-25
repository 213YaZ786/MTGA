package com.mtga.app.screenshot

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import com.mtga.app.data.mute.MutedWord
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

    // Point 87: "museum" folds its post, "artemis" folds none, being what was typed.
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/SearchScreenshotTest.kt#SearchScreenshotTest
    @Test
    fun muted() = capture("search_muted", phoneOnly = true, interact = {
        settle()
        compose.onAllNodesWithText("Muted word", substring = true).assertCountEquals(1)
        compose.onNodeWithText("Muted word: museum").assertExists()
    }) { Search("artemis", results, listOf(MutedWord("museum"), MutedWord("artemis"))) }

    @Composable
    private fun Search(typed: String, found: List<Post>, mutedWords: List<MutedWord> = emptyList()) {
        SearchContent(
            mutedWords = mutedWords,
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

    // Point 78: results enough to scroll on a phone, drawn once scrolled by a swipe under a 48 dp status bar
    // (ScreenshotBase's statusBarThenSwipe, after the post page's `scrolled`).
    // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#scrolled
    private val manyResults = results + (1..10).map { n ->
        Post(
            id = "18500000000000008%02d".format(n), authorHandle = "reader$n", authorName = "Reader $n",
            text = "Watched the Artemis rollout from the causeway this morning, the rocket looked enormous.",
            publishedAtMillis = FIXED_NOW - (n + 3) * 60 * 60 * 1000L,
            permalink = "https://x.com/reader$n/status/18500000000000008%02d".format(n),
            stats = PostStats(replies = n, reposts = 2 * n, likes = 10 * n)
        )
    }

    @Test
    fun scrolled() = capture("search_scrolled", interact = {
        settle()
        statusBarThenSwipe()
    }, phoneOnly = true) { Search("artemis", manyResults) }

    // Point 77 (3): the field empty over the recent searches, the newest first, the longest one a whole question; then
    // the same in Arabic, right to left. Written as this class's empty() above, the list given to SearchContent as
    // Now in Android's RecentSearchesBodyPreview gives its queries
    // (https://github.com/android/nowinandroid/blob/main/feature/search/impl/src/main/kotlin/com/google/samples/apps/nowinandroid/feature/search/impl/SearchScreen.kt#RecentSearchesBodyPreview).
    // not ported: the preview's NiaTheme and its own query list (ScreenshotBase draws the app's theme; the queries are
    // what an X reader types)
    private val recentSearchQueries = listOf(
        "artemis", "@NASA",
        "which launch window did the crew pick for the second flight around the moon and why", "spacewalk", "#ISS"
    )

    private val arabicQueries = listOf("محطة الفضاء", "نورة", "متى تنطلق الرحلة الثانية حول القمر ومن يقود طاقمها", "إطلاق")

    @Composable
    private fun Recent(queries: List<String>, author: String? = null) {
        SearchContent(
            state = SearchUiState(query = "", loaded = true, savedCount = 1_204, results = emptyList()),
            typed = "",
            showCounts = true,
            onQueryChange = {},
            onOpenPost = {},
            onOpenProfile = {},
            onDownload = { _, _ -> },
            focusRequest = false,
            recentSearchQueries = queries,
            author = author
        )
    }

    // Point 94: Search opened from an account, its field naming it, over the same recent searches; the longest handle
    // X allows at 200 % and on a narrow phone. Bluesky's ProfileSearchScreen gives its field the same words:
    // https://raw.githubusercontent.com/bluesky-social/social-app/main/src/screens/Profile/ProfileSearch.tsx#ProfileSearchScreen
    @Test
    fun account() = capture("search_account", phoneOnly = true, interact = ::settle) { Recent(recentSearchQueries, "NASA") }

    @Test
    fun accountEdge() = captureEdge("search_account", interact = ::settle) { Recent(recentSearchQueries, "NASAEarthquakes") }

    @Test
    fun recent() = capture("search_recent", interact = ::settle) { Recent(recentSearchQueries) }

    @Test
    fun recentEdge() = captureEdge("search_recent", interact = ::settle) { Recent(recentSearchQueries) }

    @Test
    fun recentArabic() = capture("search_recent_arabic", interact = ::settle) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { Recent(arabicQueries) }
    }
}
