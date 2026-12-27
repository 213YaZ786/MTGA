package com.mtga.app.data.repository

import com.mtga.app.core.common.Outcome
import com.mtga.app.core.media.AutoMediaDownloader
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Post
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.marks.PostMarks
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.xcom.SyndicationSource
import com.mtga.app.di.appModule
import com.mtga.app.sync.NewPosts
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

// Test protocol: JUnit 4 (https://github.com/junit-team/junit4) on Robolectric
// (https://github.com/robolectric/robolectric), set up as Frontr's SensitivePostsTest
// (github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/data/repository/SensitivePostsTest.kt): the
// app's real classes over an HttpClient whose OkHttp interceptor answers every request, so none leaves the test.
/**
 * What X marks sensitive never enters the app (requests.md point 75): the app's own module with the real
 * FeedRepository, FeedCache, TimelineRepository, PostMarks and sources. A marked post reaches no list (Home, a profile,
 * Search, Liked, Archived, a post looked up), is never chosen for an automatic save or a notification, and its stored,
 * liked and archived copies go; a post from a source without the mark waits, is asked once, shows when read false,
 * goes when read true, and says "Couldn't check" when the answer fails. Neutral words, no real post.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36])
class SensitivePostsTest {

    /** The answer per address part; anything else answers 404. */
    private val answers = Collections.synchronizedMap(LinkedHashMap<String, Pair<Int, String>>())
    private val requested = Collections.synchronizedList(mutableListOf<String>())

    private lateinit var cache: FeedCache
    private lateinit var marks: PostMarks
    private lateinit var feeds: FeedRepository
    private lateinit var timeline: TimelineRepository

    /** An hour ago, in seconds: inside any retention, before the posts the pages bring. */
    private val base = System.currentTimeMillis() / 1000 - 3600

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
        // FxTwitter alone: the other sources would ask hosts the test does not answer.
        get<SettingsStore>(SettingsStore::class.java).update {
            it.copy(useXcomDirect = false, useNitter = false, olderFromArchives = false, useDuckDuckGo = false)
        }
        cache = get(FeedCache::class.java)
        marks = get(PostMarks::class.java)
        feeds = get(FeedRepository::class.java)
        timeline = get(TimelineRepository::class.java)
        get<AccountStore>(AccountStore::class.java).add("example")
    }

    @After
    fun tearDown() = stopKoin()

    private fun status(id: String, minutes: Int, mark: String, media: Boolean = true, quote: String = "") =
        """{"id":"$id","url":"https://x.com/example/status/$id","text":"Post $id","created_timestamp":${base + minutes * 60},
        "author":{"screen_name":"example","name":"Example"},$quote
        "media":{"all":[${if (media) """{"type":"photo","url":"https://pbs.twimg.com/media/$id.jpg","width":10,"height":10}""" else ""}]}$mark}"""

    private fun timelinePage(vararg statuses: String) = """{"code":200,"results":[${statuses.joinToString(",")}],"cursor":{"bottom":null}}"""

    /** A copy of [id] as a version before this change stored it, or Nitter gives it: no mark, its media named. */
    private fun stored(id: String, minutes: Int, media: Boolean = true) = Post(
        id = id, authorHandle = "example", authorName = "Example", text = "Post $id",
        publishedAtMillis = (base + minutes * 60) * 1000, permalink = "https://x.com/example/status/$id",
        media = if (media) listOf(MediaItem("https://pbs.twimg.com/media/$id.jpg", "https://pbs.twimg.com/media/$id.jpg?name=orig", MediaType.PHOTO)) else emptyList()
    )

    private fun embed(id: String, mark: String) =
        """{"__typename":"Tweet","id_str":"$id","text":"Post $id","user":{"screen_name":"example","name":"Example"},
        "mediaDetails":[{"type":"photo","media_url_https":"https://pbs.twimg.com/media/$id.jpg"}]$mark}"""

    @Test
    fun `a marked post reaches no list, save or notification, and its stored, liked and archived copies go`() = runBlocking {
        // Stored before the mark was read: the marked post among plain ones, liked and archived.
        cache.write(Feed("example", "Example", listOf(stored("101", 0), stored("102", 1, media = false)), "nitter", 1))
        marks.toggleLike(stored("101", 0))
        marks.toggleArchive(stored("101", 0))
        val before = mapOf("example" to NewPosts.snapshot(cache.read("example")!!.posts))

        val hiddenQuote = """"quote":{"id":"106","url":"https://x.com/other/status/106","text":"Quoted","author":{"screen_name":"other","name":"Other"},
            "media":{"all":[{"type":"photo","url":"https://pbs.twimg.com/media/106.jpg"}]},"possibly_sensitive":true},"""
        answers["/2/profile/example/statuses"] = 200 to timelinePage(
            status("101", 10, ""","possibly_sensitive":true"""),
            status("103", 9, ""","possibly_sensitive":false"""),
            status("104", 8, ""","possibly_sensitive":true"""),
            status("105", 7, ""","possibly_sensitive":false""", media = false, quote = hiddenQuote)
        )
        val merged = timeline.refresh()

        val ids = merged.posts.map { it.id }
        assertEquals(listOf("103", "105", "102"), ids)
        // A quote of a marked post keeps only its mark: no name, text or picture address.
        val quote = merged.posts.first { it.id == "105" }.quoted!!
        assertEquals(true, quote.sensitive)
        assertTrue(quote.media.isEmpty() && quote.text.isEmpty() && quote.permalink.isEmpty())
        // Home read from the disk, Search (every stored post), a post looked up by its id.
        assertEquals(ids, timeline.cached().posts.map { it.id })
        assertTrue(cache.allPosts().none { it.id == "101" || it.id == "104" })
        assertNull(cache.find("101", "example"))
        assertNull(cache.find("104", null))
        assertFalse("101" in cache.storedPostIds())
        // Liked and Archived lose their copies: the repository's leftOut through SensitiveChecks and the kit's toggles.
        assertTrue(marks.marks.value.liked.none { it.id == "101" })
        assertTrue(marks.marks.value.archived.none { it.id == "101" })
        assertEquals(true, get<SensitiveChecks>(SensitiveChecks::class.java).known("101"))
        // Automatic saving: only the post read not sensitive, never one without a mark.
        assertEquals(listOf("103"), AutoMediaDownloader.selectFresh(cache.allPosts(), since = 0, max = 10).map { it.id })
        assertTrue(AutoMediaDownloader.autoDownloadCandidates(cache.allPosts(), System.currentTimeMillis(), 0).all { it.post.id == "103" })
        // Notifications: what the sync would announce, read from the cache as SyncWorker does.
        val fresh = NewPosts.detect(before, mapOf("example" to cache.read("example")!!.posts), sinceMillis = 0)
        assertTrue(fresh.none { it.id == "101" || it.id == "104" })
        assertTrue(fresh.any { it.id == "103" })
        // A profile's own page (FeedViewModel reads loadFeed, then the cache) holds none.
        val page = (feeds.loadFeed("example") as Outcome.Success).value
        assertTrue(page.posts.none { it.sensitive == true })
        assertTrue(cache.append(page).posts.none { it.id == "101" || it.id == "104" })
        // Nothing of a media host was asked for: no picture or film address.
        assertEquals(emptyList<String>(), requested.filter { "twimg.com/media" in it || "video.twimg.com" in it })
    }

    @Test
    fun `a marked post opened by its link comes back empty, a plain one whole`() = runBlocking {
        answers["/2/conversation/107"] = 200 to """{"code":200,"status":${status("107", 1, ""","possibly_sensitive":true""")},"thread":[],"replies":[]}"""
        val marked = (feeds.loadConversation("example", "107") as Outcome.Success).value
        assertTrue(marked.sensitive)
        assertNull(marked.main)
        assertTrue(marked.replies.isEmpty())

        answers["/2/conversation/108"] = 200 to """{"code":200,"status":${status("108", 1, ""","possibly_sensitive":false""")},"thread":[],
            "replies":[${status("109", 2, ""","possibly_sensitive":true""")},${status("110", 3, "")}]}"""
        val plain = (feeds.loadConversation("example", "108") as Outcome.Success).value
        assertFalse(plain.sensitive)
        assertEquals("108", plain.main!!.id)
        // A marked reply goes; a reply without a mark stays, its media waiting for the card's check.
        assertEquals(listOf("110"), plain.replies.flatten().map { it.id })
        assertTrue(plain.replies.flatten().single().markUnknown)
    }

    /** Waits for the pass under way to give [id] a final state, as the card's recomposition would see it. */
    private suspend fun SensitiveChecks.awaitSettled(id: String): SensitiveChecks.Check {
        repeat(500) {
            val state = this.marks.value[id]
            if (state != null && state != SensitiveChecks.Check.CHECKING) return state
            delay(20)
        }
        error("no answer for $id")
    }

    @Test
    fun `a post without a mark waits, is asked once, shows when false, goes when true, says when it failed`() = runBlocking {
        cache.write(
            Feed(
                "example", "Example",
                listOf(stored("201", 4), stored("202", 3), stored("203", 2), stored("204", 1, media = false)),
                "nitter", 1
            )
        )
        marks.toggleLike(stored("202", 3))
        answers["tweet-result?id=201&"] = 200 to embed("201", ""","possibly_sensitive":false""")
        answers["tweet-result?id=202&"] = 200 to embed("202", ""","possibly_sensitive":true""")
        answers["tweet-result?id=203&"] = 500 to ""
        val stored = cache.read("example")!!.posts
        // Only the posts with media wait: a post without media needs no check.
        assertEquals(listOf("201", "202", "203"), stored.filter { it.markUnknown }.map { it.id })
        // Nothing of them is saved automatically while they wait.
        assertTrue(AutoMediaDownloader.selectFresh(stored, since = 0, max = 10).isEmpty())

        val checks = SensitiveChecks(
            ask = SensitiveChecks.fromSyndication(get(SyndicationSource::class.java)),
            settle = cache::settleMarks,
            forget = { ids -> marks.marks.value.liked.filter { it.id in ids }.forEach(marks::toggleLike) },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        )
        // Three cards on screen.
        listOf("201", "202", "203").forEach(checks::want)
        assertEquals(SensitiveChecks.Check.CLEAR, checks.awaitSettled("201"))
        assertEquals(SensitiveChecks.Check.SENSITIVE, checks.awaitSettled("202"))
        assertEquals(SensitiveChecks.Check.FAILED, checks.awaitSettled("203"))
        delay(100)

        // Read false: stored with its mark, saved automatically from now on. Read true: gone from the store and Liked.
        assertEquals(false, cache.find("201", "example")!!.sensitive)
        assertNull(cache.find("202", "example"))
        assertTrue(marks.marks.value.liked.none { it.id == "202" })
        assertNull(cache.find("203", "example")!!.sensitive)
        assertEquals(listOf("201"), AutoMediaDownloader.selectFresh(cache.allPosts(), since = 0, max = 10).map { it.id })

        // Asked once: a card that comes back finds the answer, no second request.
        checks.release("201")
        checks.want("201")
        delay(100)
        assertEquals(1, requested.count { it.contains("tweet-result?id=201&") })
        assertEquals(1, requested.count { it.contains("tweet-result?id=202&") })
        // The failed one is not asked again by itself; Try again asks once more.
        assertEquals(1, requested.count { it.contains("tweet-result?id=203&") })
        answers["tweet-result?id=203&"] = 200 to embed("203", ""","possibly_sensitive":false""")
        checks.retry("203")
        assertEquals(SensitiveChecks.Check.CLEAR, checks.awaitSettled("203"))
        assertEquals(2, requested.count { it.contains("tweet-result?id=203&") })
        // X's embed was asked for marks, never a media host for a picture or a film.
        assertEquals(emptyList<String>(), requested.filter { "twimg.com/media" in it || "video.twimg.com" in it })
        listOf("201", "202", "203").forEach(checks::release)
    }

    @Test
    fun `a pass gives up after three failures in a row and leaves nothing waiting`() = runBlocking {
        val settled = HashSet<String>()
        var asks = 0
        val done = MarkCompletion.run(listOf("1", "2", "3", "4", "5", "x"), settled, 15) { asks++; MarkCompletion.Answer.Unavailable }
        // Four are asked at once: the first four, never the fifth.
        assertEquals(4, asks)
        assertEquals(setOf("1", "2", "3", "4", "5", "x"), done.unanswered)
        assertTrue(settled.isEmpty())
        // Three in a row across two fours: the third four is not asked.
        val across = MarkCompletion.run((1..12).map(Int::toString), HashSet(), 15) { id ->
            if (id == "4" || id.toInt() > 4) MarkCompletion.Answer.Unavailable else MarkCompletion.Answer.Known(false)
        }
        assertEquals(8, across.asked)
        assertEquals(setOf("1", "2", "3"), across.marks.keys)
        assertEquals((4..12).map(Int::toString).toSet(), across.unanswered)
        // A pass asks no more than its limit; the rest waits for the next pass.
        val limited = MarkCompletion.run((10..40).map(Int::toString), settled, SensitiveChecks.CHECK_PER_PASS) { MarkCompletion.Answer.Known(false) }
        assertEquals(SensitiveChecks.CHECK_PER_PASS, limited.asked)
        assertTrue(limited.unanswered.isEmpty())
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above.
    @Test
    fun `a pass asks four posts at once and keeps their order`() = runBlocking {
        var running = 0
        var most = 0
        val settled = LinkedHashSet<String>()
        val done = MarkCompletion.run((1..9).map(Int::toString), settled, 15) { id ->
            running++
            most = maxOf(most, running)
            // The first asked answers last.
            delay(50L - 5 * id.toInt())
            running--
            MarkCompletion.Answer.Known(id == "2")
        }
        assertEquals(4, most)
        assertEquals((1..9).map(Int::toString), settled.toList())
        assertEquals((1..9).map(Int::toString).toSet(), done.marks.keys)
        assertEquals(setOf("2"), done.marks.filterValues { it }.keys)
    }

    @Test
    fun `a pass stopped when the cards leave settles nothing, a card that comes back is asked again`() = runBlocking {
        // Four are asked at once, each on its own thread: counted by an atomic, as kotlinx.coroutines' own tests count.
        // https://raw.githubusercontent.com/Kotlin/kotlinx.coroutines/master/kotlinx-coroutines-core/jvm/test/scheduling/DefaultDispatchersTest.kt#testHardCapOnParallelism
        val lastAsked = AtomicInteger()
        val waiting = CompletableDeferred<Unit>()
        val checks = SensitiveChecks(
            ask = { id ->
                // The pass goes on once every card waits, and the last answer never comes the first time.
                if (id == "0") waiting.await()
                if (id == "2" && lastAsked.incrementAndGet() == 1) delay(60_000)
                MarkCompletion.Answer.Known(false)
            },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        )
        listOf("0", "1", "2").forEach(checks::want)
        waiting.complete(Unit)
        while (lastAsked.get() == 0) delay(5)
        delay(50)
        listOf("0", "1", "2").forEach(checks::release)
        delay(50)
        listOf("0", "1", "2").forEach(checks::want)
        for (id in listOf("0", "1", "2")) assertEquals(SensitiveChecks.Check.CLEAR, checks.awaitSettled(id))
        listOf("0", "1", "2").forEach(checks::release)
    }
}
