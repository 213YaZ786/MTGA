package com.mtga.app.feature.post

import android.os.Looper
import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.Outcome
import com.mtga.app.core.model.RankingMode
import com.mtga.app.data.repository.FeedRepository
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
import org.junit.Assert.assertNull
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
import java.util.Collections

// Test protocol: JUnit 4 on Robolectric, set up as SensitivePostsTest: the app's real classes over an HttpClient whose
// OkHttp interceptor answers every request, so none leaves the test.
// https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/data/repository/SensitivePostsTest.kt#setUp
/**
 * The replies under a post, page after page (requests.md point 86): the real PostDetailViewModel, FeedRepository and
 * FxTwitterSource over answers of the real shape (every page carries the post, its thread, the replies and
 * `cursor.bottom`). Neutral words, no real post.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36])
class RepliesPagingTest {

    /** The answer per address part, the first that matches; anything else answers 404. */
    private val answers = Collections.synchronizedMap(LinkedHashMap<String, Pair<Int, String>>())
    private val requested = Collections.synchronizedList(mutableListOf<String>())

    private lateinit var viewModel: PostDetailViewModel

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        val client = HttpClient(OkHttp) {
            expectSuccess = false
            engine {
                addInterceptor { chain ->
                    val url = chain.request().url.toString()
                    requested += url
                    val (code, body) = synchronized(answers) { answers.entries.firstOrNull { url.contains(it.key) }?.value } ?: (404 to "")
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
            modules(appModule, module { single<HttpClient> { client } })
        }
        get<SettingsStore>(SettingsStore::class.java).update {
            it.copy(useXcomDirect = false, useNitter = false, olderFromArchives = false, useDuckDuckGo = false)
        }
        viewModel = get(PostDetailViewModel::class.java)
    }

    @After
    fun tearDown() = stopKoin()

    private fun status(id: String) =
        """{"id":"$id","url":"https://x.com/example/status/$id","text":"Post $id","created_timestamp":1794100000,
        "author":{"screen_name":"example","name":"Example"},"media":{"all":[]},"possibly_sensitive":false}"""

    private fun page(next: String?, vararg replies: String) = 200 to
        """{"code":200,"author":null,"status":${status("300")},"thread":[${status("300")}],
        "replies":[${replies.joinToString(",") { status(it) }}],"cursor":${next?.let { """{"bottom":"$it"}""" }}}"""

    private fun replies() = (viewModel.state.value.thread as ThreadState.Ready).conversation.replies.flatten().map { it.id }

    // The view model runs on the main looper, paused by Robolectric: it is run until the state is there.
    private fun until(what: String, reached: (PostDetailUiState) -> Boolean) {
        repeat(1_000) {
            shadowOf(Looper.getMainLooper()).idle()
            if (reached(viewModel.state.value)) return
            Thread.sleep(10)
        }
        error("never $what: ${viewModel.state.value.replies} asked $requested")
    }

    private fun open() {
        viewModel.load("300", "example")
        until("read") { it.thread is ThreadState.Ready }
    }

    private fun settle() = until("settled") { !it.replies.loadingMore && !it.replies.loading }

    @Test
    fun `each page follows its cursor, a reply is shown once, and no cursor ends the list`() {
        // A real cursor carries +, / and =.
        answers["300?cursor=c%2F2%2Bx%3D"] = page("c3", "302", "303")
        answers["300?cursor=c3"] = page(null, "304")
        answers["conversation/300"] = page("c/2+x=", "301", "302")
        open()
        assertEquals(listOf("301", "302"), replies())

        viewModel.loadMore()
        settle()
        assertEquals(listOf("301", "302", "303"), replies())

        viewModel.loadMore()
        settle()
        assertEquals(listOf("301", "302", "303", "304"), replies())

        val asked = requested.size
        viewModel.loadMore(manual = true)
        settle()
        assertEquals(asked, requested.size)
    }

    @Test
    fun `a page with nothing new ends the list, whatever its cursor`() {
        answers["300?cursor=c2"] = page("c3", "301", "300")
        answers["conversation/300"] = page("c2", "301")
        open()
        viewModel.loadMore()
        settle()
        assertEquals(listOf("301"), replies())
        assertNull((viewModel.state.value.thread as ThreadState.Ready).conversation.cursor)
    }

    @Test
    fun `two taps ask for one page`() {
        answers["300?cursor=c2"] = page(null, "302")
        answers["conversation/300"] = page("c2", "301")
        open()
        viewModel.loadMore(manual = true)
        viewModel.loadMore(manual = true)
        settle()
        assertEquals(listOf("301", "302"), replies())
        assertEquals(1, requested.count { "cursor=" in it })
    }

    @Test
    fun `a page refused keeps the replies and waits for Try again`() {
        answers["300?cursor=c2"] = 401 to ""
        answers["conversation/300"] = page("c2", "301")
        open()
        viewModel.loadMore()
        settle()
        assertTrue(viewModel.state.value.replies.pagingFailed)
        assertEquals(listOf("301"), replies())

        // The list reaching its end again asks nothing by itself.
        val asked = requested.size
        viewModel.loadMore()
        assertFalse(viewModel.state.value.replies.loadingMore)
        assertEquals(asked, requested.size)

        answers["300?cursor=c2"] = page(null, "302")
        viewModel.loadMore(manual = true)
        settle()
        assertFalse(viewModel.state.value.replies.pagingFailed)
        assertEquals(listOf("301", "302"), replies())
    }

    @Test
    fun `another order reads page one again under the same post, and its pages keep that order`() {
        answers["300?ranking_mode=recency&cursor=r2"] = page(null, "306")
        answers["300?ranking_mode=recency"] = page("r2", "305", "301")
        answers["conversation/300"] = page("c2", "301", "302")
        open()
        val post = viewModel.state.value.post
        viewModel.refresh(RankingMode.RECENCY)
        // The old replies stay until the new ones come.
        assertTrue(viewModel.state.value.replies.loading)
        assertEquals(listOf("301", "302"), replies())
        settle()
        assertEquals(listOf("305", "301"), replies())
        assertEquals(post, viewModel.state.value.post)
        assertEquals(RankingMode.RECENCY, viewModel.state.value.replies.sort)

        viewModel.loadMore()
        settle()
        assertEquals(listOf("305", "301", "306"), replies())
    }

    @Test
    fun `an order refused keeps the replies, and picking the shown order again asks nothing`() {
        answers["ranking_mode=recency"] = 401 to ""
        answers["conversation/300"] = page("c2", "301")
        open()
        viewModel.refresh(RankingMode.RECENCY)
        settle()
        assertTrue(viewModel.state.value.replies.error != null)
        assertEquals(listOf("301"), replies())

        val asked = requested.size
        viewModel.refresh(RankingMode.LIKES)
        settle()
        assertNull(viewModel.state.value.replies.error)
        assertEquals(asked, requested.size)

        viewModel.refresh(RankingMode.RECENCY)
        settle()
        answers["ranking_mode=recency"] = page(null, "305")
        viewModel.refresh(RankingMode.RECENCY, retry = true)
        settle()
        assertEquals(listOf("305"), replies())
    }

    @Test
    fun `a cursor is FxTwitter's alone, never sent to a Nitter server`() = runBlocking {
        get<SettingsStore>(SettingsStore::class.java).update { it.copy(useFxTwitter = false, useNitter = true) }
        val outcome = get<FeedRepository>(FeedRepository::class.java).loadConversation("example", "300", cursor = "c2")
        assertTrue((outcome as Outcome.Failure).error is AppError.SourcesOff)
        // The server list alone may be read, Nitter being switched on; no post is asked of anybody.
        assertEquals(emptyList<String>(), requested.filter { "300" in it || "c2" in it })
    }
}
