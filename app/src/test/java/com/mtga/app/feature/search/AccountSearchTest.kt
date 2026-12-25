package com.mtga.app.feature.search

import android.os.Looper
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.navigation.Routes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Point 94, Search opened from an account's page: its own posts alone are searched, in any letter case of its handle,
 * and the recent searches are the same list. Bluesky's ProfileSearchScreen gives the search a fixed author:
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/screens/Profile/ProfileSearch.tsx#ProfileSearchScreen
 * The view model built from its parts as RecentSearchesTest builds it:
 * https://github.com/213YaZ786/MTGA/blob/main/app/src/test/java/com/mtga/app/feature/search/RecentSearchesTest.kt#setUp
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36])
class AccountSearchTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private fun post(id: String, handle: String) = Post(
        id = id, authorHandle = handle, authorName = handle, text = "Artemis on the pad",
        publishedAtMillis = 1_750_000_000_000 + id.toLong(), permalink = "https://x.com/$handle/status/$id"
    )

    private fun found(author: String?): List<String> {
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        val cache = FeedCache(context, RequestLog())
        runBlocking {
            cache.write(Feed("NASA", "NASA", listOf(post("2", "NASA"), post("1", "esa")), "x.com", 0))
            cache.write(Feed("esa", "ESA", listOf(post("3", "esa")), "x.com", 0))
        }
        val model = SearchViewModel(cache, SettingsStore(context), author)
        // The state is read while someone looks at it, as the page does.
        val seen: Job = CoroutineScope(Dispatchers.Default).launch { model.state.collect {} }
        model.setQuery("artemis")
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idle()
            if (model.state.value.loaded && model.state.value.query == "artemis") return model.state.value.results.map { it.id }.also { seen.cancel() }
            Thread.sleep(10)
        }
        seen.cancel()
        error("no results")
    }

    @Test
    fun `an account's search finds its own posts alone`() {
        assertEquals(listOf("2"), found("nasa"))
        assertEquals(setOf("1", "2", "3"), found(null).toSet())
    }

    @Test
    fun `the route carries the handle`() {
        assertEquals("search?author=NASA", Routes.profileSearch("NASA"))
    }

    @Test
    fun `a search made there is in the one list of recent searches`() {
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        val store = SettingsStore(context)
        SearchViewModel(FeedCache(context, RequestLog()), store, "NASA").onSearchTriggered("artemis")
        assertEquals(listOf("artemis"), SearchViewModel(FeedCache(context, RequestLog()), store).recentSearchQueries.value)
    }
}
