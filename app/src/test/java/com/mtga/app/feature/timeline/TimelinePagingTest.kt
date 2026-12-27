package com.mtga.app.feature.timeline

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import com.mtga.app.core.common.AppError
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.core.network.HostThrottle
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.fxtwitter.FxTwitterSource
import com.mtga.app.data.instances.InstanceStore
import com.mtga.app.data.instances.NitterInstance
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.di.appModule
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.java.KoinJavaComponent.get
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.time.Duration
import java.util.Collections

// Test protocol: JUnit 4 (https://github.com/junit-team/junit4) on Robolectric
// (https://github.com/robolectric/robolectric), set up as SensitivePostsTest: the app's real classes over an HttpClient
// whose OkHttp interceptor answers every request, so none leaves the test.
// https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/data/repository/SensitivePostsTest.kt#setUp
/** Home further down when an account's page fails (point 103): the real TimelineViewModel over neutral words. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36])
class TimelinePagingTest {

    @Volatile
    private var answer: (String) -> Pair<Int, String> = { 502 to "" }
    private val requested = Collections.synchronizedList(mutableListOf<String>())
    private val now = System.currentTimeMillis()

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        InstanceStore(context).apply {
            save(listOf(NitterInstance(id = "one.example", label = "one.example", baseUrl = "https://one.example", builtIn = true)))
            markListUpdated(System.currentTimeMillis())
        }
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val online = ShadowNetworkCapabilities.newInstance()
        shadowOf(online).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(online).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, online)
        val client = HttpClient(OkHttp) {
            expectSuccess = false
            engine {
                addInterceptor { chain ->
                    val url = chain.request().url.toString()
                    requested += url
                    val (code, body) = answer(url)
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("A")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
        }
        startKoin {
            androidContext(context)
            modules(
                appModule,
                module {
                    single<HttpClient> { client }
                    single { HostThrottle(minIntervalMs = 0) }
                    single { FxTwitterSource(get(), get(), get(), retryDelayMs = 0) }
                }
            )
        }
        get<SettingsStore>(SettingsStore::class.java).update {
            it.copy(useXcomDirect = false, useFxTwitter = true, useNitter = true, olderFromArchives = true, useDuckDuckGo = false)
        }
    }

    @After
    fun tearDown() = stopKoin()

    private fun asked(part: String) = requested.count { part in it }

    private fun idAt(days: Long) = ((now - Duration.ofDays(days).toMillis() - 1_288_834_974_657L) shl 22).toString()

    /** An account Home follows, one post stored [days] old, its next page behind [cursor]. */
    private fun follow(handle: String, days: Long, cursor: String) = runBlocking {
        val id = idAt(days)
        get<AccountStore>(AccountStore::class.java).add(handle)
        get<FeedCache>(FeedCache::class.java).write(
            Feed(
                handle, handle,
                posts = listOf(
                    Post(
                        id = id, authorHandle = handle, authorName = handle, text = "Post $id",
                        publishedAtMillis = now - Duration.ofDays(days).toMillis(), permalink = "https://x.com/$handle/status/$id"
                    )
                ),
                fetchedFromHost = "one.example", fetchedAtMillis = now, nextCursor = cursor
            )
        )
    }

    /** An account whose next page the archive's list, kept, has: one post a day older. */
    private fun followListed(handle: String, days: Long) {
        follow(handle, days, "archive|${idAt(days)}")
        File(RuntimeEnvironment.getApplication().filesDir, "archive").apply { mkdirs() }.resolve("$handle.txt")
            .writeText("$now|archive\n${idAt(days)}\n${idAt(days + 1)}")
    }

    private fun status(handle: String, id: String) =
        """{"code":200,"status":{"id":"$id","url":"https://x.com/$handle/status/$id","text":"Post $id",
        "created_timestamp":${((id.toLong() shr 22) + 1_288_834_974_657L) / 1000},"author":{"screen_name":"$handle","name":"$handle"},"media":{"all":[]}}}"""

    // The view model runs on the main looper, paused by Robolectric: it is run until the state is there.
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/feature/post/RepliesPagingTest.kt#until
    private fun TimelineViewModel.until(what: String, reached: (TimelineUiState) -> Boolean) {
        repeat(1_000) {
            shadowOf(Looper.getMainLooper()).idle()
            if (reached(state.value)) return
            Thread.sleep(10)
        }
        error("never $what: ${state.value} asked $requested")
    }

    private fun home(posts: Int): TimelineViewModel =
        get<TimelineViewModel>(TimelineViewModel::class.java).apply { until("painted") { it.posts.size == posts && it.canLoadMore && !it.loading } }

    // A wait in one line over until, as RepliesPagingTest's settle:
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/feature/post/RepliesPagingTest.kt#settle
    /** The reader reaches the end of the list. A request made while Home still starts is dropped, the next one goes. */
    private fun TimelineViewModel.reachEnd() = until("asked a page") {
        loadMore()
        state.value.loadingMore
    }

    @Test
    fun `an account's failed page raises no alert, the others go on and it is not asked at each scroll`() {
        follow("alice", 40, "page2")
        followListed("bob", 50)
        followListed("carol", 60)
        answer = { url ->
            when {
                "/2/status/${idAt(51)}" in url -> 200 to status("bob", idAt(51))
                "/2/status/${idAt(61)}" in url -> 200 to status("carol", idAt(61))
                "/2/status/" in url || "tweet-result" in url -> 403 to ""
                else -> 502 to ""
            }
        }
        val home = home(posts = 3)
        home.reachEnd()
        home.until("bob's page") { it.posts.size == 4 && !it.loadingMore }
        assertEquals(emptyMap<String, AppError>(), home.state.value.errors)
        assertFalse(home.state.value.pagingFailed)
        val asked = asked("one.example/alice")
        assertTrue(asked > 0)

        home.reachEnd()
        home.until("carol's page") { it.posts.size == 5 && !it.loadingMore }
        assertEquals(emptyMap<String, AppError>(), home.state.value.errors)
        assertEquals(asked, asked("one.example/alice"))
        assertTrue(home.state.value.canLoadMore)
    }

    @Test
    fun `every page failed, Home offers Try again without an alert and asks nothing by itself`() {
        follow("alice", 40, "page2")
        val home = home(posts = 1)
        home.reachEnd()
        home.until("failed") { it.pagingFailed && !it.loadingMore }
        assertEquals(emptyMap<String, AppError>(), home.state.value.errors)
        assertTrue(home.state.value.canLoadMore)

        val asked = requested.size
        home.loadMore()
        assertFalse(home.state.value.loadingMore)
        assertEquals(asked, requested.size)

        home.loadMore(manual = true)
        home.until("asked again") { it.pagingFailed && !it.loadingMore }
        assertTrue(requested.size > asked)
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above.
    @Test
    fun `two accounts silent for ten days below their recent posts leave an ordinary one its turn`() {
        val handles = listOf("alice", "bob", "carol")
        // An account's own numbers: its place in the list on the last bits, which hold no time.
        fun List<String>.of(handle: String) = map { (it.toLong() + handles.indexOf(handle)).toString() }
        val fresh = (10L..30L step 5).map { ((now - Duration.ofMinutes(it).toMillis() - 1_288_834_974_657L) shl 22).toString() }
        val cache = get<FeedCache>(FeedCache::class.java)
        for (handle in handles) {
            // The ordinary one: a post a day, twenty stored. The silent ones: five of today, then ten days before.
            val (recent, days) = if (handle == "carol") emptyList<String>() to 1L..20L else fresh to 10L..14L
            val held = (recent + days.map(::idAt)).of(handle)
            follow(handle, 0, "archive|${held.last()}")
            runBlocking {
                val stored = cache.read(handle)!!
                val posts = held.map { stored.posts.first().copy(id = it, publishedAtMillis = (it.toLong() shr 22) + 1_288_834_974_657L) }
                cache.write(stored.copy(posts = posts))
            }
            File(RuntimeEnvironment.getApplication().filesDir, "archive").apply { mkdirs() }.resolve("$handle.txt")
                .writeText("$now|archive\n" + (recent + (days.first..90L).map(::idAt)).of(handle).joinToString("\n"))
        }
        answer = { url ->
            val id = url.substringAfterLast('/')
            if ("/2/status/" in url) 200 to status(handles[(id.toLong() and 3).toInt()], id) else 403 to ""
        }
        val home = home(posts = 40)
        home.reachEnd()
        home.until("the first page") { it.posts.size == 64 && !it.loadingMore }
        home.reachEnd()
        home.until("the second page") { it.posts.size == 88 && !it.loadingMore }
        for (handle in handles) assertEquals(handle, 1, asked("/2/status/${listOf(idAt(21)).of(handle).single()}"))
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above.
    @Test
    fun `a bot check met further down is still offered, without an alert`() {
        follow("alice", 40, "page2")
        answer = { 200 to "<html><head><title>Making sure you're not a bot!</title></head><body></body></html>" }
        val home = home(posts = 1)
        home.reachEnd()
        home.until("failed") { it.pagingFailed && !it.loadingMore }
        assertEquals("one.example", home.state.value.pagingCheck?.host)
        assertEquals(emptyMap<String, AppError>(), home.state.value.errors)
    }
}
