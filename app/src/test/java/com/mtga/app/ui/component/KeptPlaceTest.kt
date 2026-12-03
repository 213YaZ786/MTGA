package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.StateRestorationTester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.data.read.FeedPlace
import com.mtga.app.data.read.FeedPlaces
import com.mtga.app.ui.component.MarkSeenPassed
import com.mtga.app.ui.component.feedItemKey
import com.mtga.app.ui.component.rememberKeptPlace
import com.mtga.app.ui.component.unreadAbove
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The reader kit's KeptPlace on a real LazyColumn, tested as androidx tests LazyListState's own position: the index and
 * offset a list opens at are what requestScrollToItem was given (requestScrollToItem, Saver):
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyListState.kt#requestScrollToItem
 * One header item sits above the posts, as Home's banner does.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36])
class KeptPlaceTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val tmp = TemporaryFolder()

    private val posts = (0 until 24).map { "p$it" }
    private val postTimes = (0 until 24).map { 1000L - it }

    private var feed by mutableStateOf("")
    private var ids by mutableStateOf(posts)
    private var times by mutableStateOf(postTimes)
    private var enabled by mutableStateOf(true)
    private var unread by mutableStateOf(emptySet<String>())
    private var above = 0
    private val marked = mutableListOf<String>()
    private lateinit var list: LazyListState

    private fun places(vararg kept: Pair<String, FeedPlace>) = FeedPlaces(tmp.root).also { places ->
        runBlocking { places.load() }
        kept.forEach { (name, place) -> places.put(name, place) }
    }

    private fun show(places: FeedPlaces) {
        compose.setContent {
            list = rememberKeptPlace(feed, ids, times, 1, places, enabled)
            MarkSeenPassed(list, ids, 1) { marked += it }
            above = unreadAbove(list, ids, 1) { it in unread }
            LazyColumn(state = list, modifier = Modifier.testTag("list")) {
                item(key = "header") { Box(Modifier.fillMaxWidth().height(60.dp)) }
                items(ids, key = { it }) { Box(Modifier.fillMaxWidth().height(80.dp)) }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `a list is restored to its kept post`() {
        show(places("" to FeedPlace("p5", 20, 995L)))
        assertEquals(6, list.firstVisibleItemIndex)
        assertEquals(20, list.firstVisibleItemScrollOffset)
    }

    @Test
    fun `a post inserted above keeps the place and counts one unread above`() {
        show(places("" to FeedPlace("p5", 0, 995L)))
        unread = setOf("new")
        ids = listOf("new") + posts
        times = listOf(2000L) + postTimes
        compose.waitForIdle()
        assertEquals(7, list.firstVisibleItemIndex)
        assertEquals(1, above)
    }

    @Test
    fun `a folder switch restores the other feed's place`() {
        show(places("" to FeedPlace("p2", 0, 998L), "News" to FeedPlace("p7", 0, 993L)))
        assertEquals(3, list.firstVisibleItemIndex)
        feed = "News"
        compose.waitForIdle()
        assertEquals(8, list.firstVisibleItemIndex)
        feed = ""
        compose.waitForIdle()
        assertEquals(3, list.firstVisibleItemIndex)
    }

    @Test
    fun `passed posts never seen stay unread`() {
        show(places("" to FeedPlace("p6", 0, 994L)))
        compose.onNodeWithTag("list").performScrollToIndex(9)
        compose.waitForIdle()
        assertTrue(marked.isNotEmpty())
        assertTrue(marked.all { it in posts.drop(6) })
        assertFalse("p0" in marked)
        assertFalse("p3" in marked)
    }

    // Same restore as the first test, after the list left the feed:
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyListState.kt#requestScrollToItem
    @Test
    fun `coming back from a view that is not kept restores the feed's place`() {
        show(places("" to FeedPlace("p4", 0, 996L)))
        assertEquals(5, list.firstVisibleItemIndex)
        enabled = false
        compose.waitForIdle()
        compose.onNodeWithTag("list").performScrollToIndex(0)
        compose.waitForIdle()
        assertEquals(0, list.firstVisibleItemIndex)
        enabled = true
        compose.waitForIdle()
        assertEquals(5, list.firstVisibleItemIndex)
    }

    // Same restore as the first test, for a feed left at its top:
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyListState.kt#requestScrollToItem
    @Test
    fun `a feed left at its top comes back with item 0 first`() {
        val kept = places("News" to FeedPlace("p7", 0, 993L))
        show(kept)
        assertEquals(0, list.firstVisibleItemIndex)
        assertEquals(0, list.firstVisibleItemScrollOffset)
        feed = "News"
        compose.waitForIdle()
        assertEquals(8, list.firstVisibleItemIndex)
        feed = ""
        compose.waitForIdle()
        assertEquals(0, list.firstVisibleItemIndex)
        assertEquals(0, list.firstVisibleItemScrollOffset)
    }

    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyListState.kt#requestScrollToItem
    @Test
    fun `a feed left mid list comes back where it was`() {
        show(places("" to FeedPlace("p3", 15, 997L), "News" to FeedPlace("p7", 0, 993L)))
        assertEquals(4, list.firstVisibleItemIndex)
        assertEquals(15, list.firstVisibleItemScrollOffset)
        feed = "News"
        compose.waitForIdle()
        feed = ""
        compose.waitForIdle()
        assertEquals(4, list.firstVisibleItemIndex)
        assertEquals(15, list.firstVisibleItemScrollOffset)
    }

    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyListState.kt#requestScrollToItem
    @Test
    fun `a feed never seen opens at item 0`() {
        show(places())
        assertEquals(0, list.firstVisibleItemIndex)
        assertEquals(0, list.firstVisibleItemScrollOffset)
    }

    @Test
    fun `keepPlace off opens at index 0`() {
        enabled = false
        show(places("" to FeedPlace("p5", 0, 995L)))
        assertEquals(0, list.firstVisibleItemIndex)
    }

    // Two feeds sharing posts, keyed as TimelineScreen keys them (feedItemKey), the header first as Home's banner is.
    // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/KeptPlace.kt#rememberKeptPlace
    private val mainPosts = posts.filterIndexed { i, _ -> i % 2 == 0 }
    private val mainTimes = postTimes.filterIndexed { i, _ -> i % 2 == 0 }
    private lateinit var scope: CoroutineScope

    @androidx.compose.runtime.Composable
    private fun Home(places: FeedPlaces) {
        scope = rememberCoroutineScope()
        list = rememberKeptPlace(feed, ids, times, 1, places, enabled)
        LazyColumn(state = list, modifier = Modifier.testTag("list")) {
            item(key = "header") { Box(Modifier.fillMaxWidth().height(60.dp)) }
            items(ids, key = { feedItemKey(feed, it) }) { Box(Modifier.fillMaxWidth().height(80.dp)) }
        }
    }

    private fun switchTo(name: String) {
        compose.runOnIdle {
            feed = name
            ids = if (name == "main") mainPosts else posts
            times = if (name == "main") mainTimes else postTimes
        }
        compose.waitForIdle()
    }

    private fun scrollTo(index: Int, offset: Int) {
        compose.runOnIdle { scope.launch { list.scrollToItem(index, offset) } }
        compose.waitForIdle()
    }

    private fun headerHalfOut() {
        compose.runOnIdle { list.dispatchRawDelta(30f) }
        compose.waitForIdle()
    }

    private fun assertBackOnAll(index: Int, offset: Int) {
        assertEquals(index, list.firstVisibleItemIndex)
        assertEquals(offset, list.firstVisibleItemScrollOffset)
        switchTo("main")
        switchTo("")
        assertEquals(index, list.firstVisibleItemIndex)
        assertEquals(offset, list.firstVisibleItemScrollOffset)
    }

    @Test
    fun `back to All from a folder, All at its top, stays still`() {
        val kept = places()
        compose.setContent { Home(kept) }
        compose.waitForIdle()
        assertBackOnAll(0, 0)
    }

    @Test
    fun `back to All from a folder, All mid list, stays still`() {
        val kept = places()
        compose.setContent { Home(kept) }
        compose.waitForIdle()
        scrollTo(7, 20)
        assertBackOnAll(7, 20)
    }

    @Test
    fun `back to All from a folder, header half out, stays still`() {
        val kept = places()
        compose.setContent { Home(kept) }
        compose.waitForIdle()
        headerHalfOut()
        assertBackOnAll(0, 30)
    }

    // StateRestorationTester: Home leaves composition for a route (Search) and comes back from the saver.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui-test/src/commonMain/kotlin/androidx/compose/ui/test/StateRestorationTester.kt#StateRestorationTester
    private fun assertKeptAcrossRoute(prepare: () -> Unit, index: Int, offset: Int) {
        val kept = places()
        val tester = StateRestorationTester(compose)
        tester.setContent { Home(kept) }
        compose.waitForIdle()
        prepare()
        assertEquals(index, list.firstVisibleItemIndex)
        assertEquals(offset, list.firstVisibleItemScrollOffset)
        tester.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertEquals(index, list.firstVisibleItemIndex)
        assertEquals(offset, list.firstVisibleItemScrollOffset)
    }

    @Test
    fun `back from a route, Home at its top, stays still`() = assertKeptAcrossRoute({}, 0, 0)

    @Test
    fun `back from a route, Home mid list, stays still`() = assertKeptAcrossRoute({ scrollTo(7, 20) }, 7, 20)

    @Test
    fun `back from a route, header half out, stays still`() = assertKeptAcrossRoute({ headerHalfOut() }, 0, 30)
}
