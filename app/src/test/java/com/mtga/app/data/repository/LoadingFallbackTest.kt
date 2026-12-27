package com.mtga.app.data.repository

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.Outcome
import com.mtga.app.core.network.HostThrottle
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.FxCursor
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.SearchCursor
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.archive.ArchiveSource
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.fxtwitter.FxTwitterSource
import com.mtga.app.data.instances.InstanceStore
import com.mtga.app.data.instances.NitterInstance
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.xcom.SyndicationSource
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
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.Locale

// Test protocol: JUnit 4 (https://github.com/junit-team/junit4) on Robolectric
// (https://github.com/robolectric/robolectric), set up as SensitivePostsTest: the app's real classes over an HttpClient
// whose OkHttp interceptor answers every request, so none leaves the test. The answers are those of 2026-12-27, reduced:
// FxTwitter's profile routes in 404 while its post routes answer, X's embed in 403, x.com's page an empty shell,
// Nitter servers behind a bot check, one of them giving its RSS. The servers' names and the words are neutral.
/** An account and a post still load when the first sources refuse (requests.md points 101 and 102). */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36])
class LoadingFallbackTest {

    /** The status and body of an address; what it throws is a request that never arrived. */
    @Volatile
    private var answer: (String) -> Pair<Int, String> = { 404 to "" }
    private val requested = Collections.synchronizedList(mutableListOf<String>())

    private lateinit var feeds: FeedRepository

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        // The server list, read just now: the pool does not ask for it.
        InstanceStore(context).apply {
            save(listOf("one.example", "two.example").map { NitterInstance(id = it, label = it, baseUrl = "https://$it", builtIn = true) })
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
            // The requests' spacing and FxTwitter's pause between two tries taken out: nothing here sleeps.
            modules(
                appModule,
                module {
                    single<HttpClient> { client }
                    single { HostThrottle(minIntervalMs = 0) }
                    single { FxTwitterSource(get(), get(), get(), retryDelayMs = 0) }
                }
            )
        }
        feeds = get(FeedRepository::class.java)
    }

    @After
    fun tearDown() = stopKoin()

    private fun sources(xcom: Boolean = false, fxtwitter: Boolean = false, nitter: Boolean = false, archive: Boolean = false, duck: Boolean = false) =
        get<SettingsStore>(SettingsStore::class.java).update {
            it.copy(useXcomDirect = xcom, useFxTwitter = fxtwitter, useNitter = nitter, olderFromArchives = archive, useDuckDuckGo = duck)
        }

    private fun asked(part: String) = requested.count { part in it }

    /** The account an address of [host] names. */
    private fun handleIn(url: String, host: String) = url.substringAfter("$host/").substringBefore('/')

    private fun nitterPage(handle: String, id: String) =
        """<div class="timeline-item " data-username="$handle"><a class="tweet-link" href="/$handle/status/$id#m"></a>
        <div class="tweet-body"><div><div class="tweet-header"><a class="tweet-avatar" href="/$handle"><img src="/pic/a.jpg"></a>
        <div class="tweet-name-row"><div class="fullname-and-username"><a class="fullname" href="/$handle" title="Name">Name</a>
        <a class="username" href="/$handle" title="@$handle">@$handle</a></div>
        <span class="tweet-date"><a href="/$handle/status/$id#m" title="${dated(id, "MMM d, yyyy '&#183;' h:mm a 'UTC'")}">1h</a></span></div></div>
        <div class="tweet-content media-body" dir="auto">Post $id</div></div></div></div>"""

    private fun rss(handle: String, vararg ids: String) =
        """<?xml version="1.0" encoding="UTF-8"?><rss xmlns:dc="http://purl.org/dc/elements/1.1/" version="2.0"><channel>
        <title>Name / @$handle</title>""" + ids.joinToString("") { id ->
            """<item><title>Post $id</title><dc:creator>@$handle</dc:creator><description><![CDATA[<p>Post $id</p>]]></description>
            <pubDate>${dated(id, "EEE, dd MMM yyyy HH:mm:ss 'GMT'")}</pubDate><guid>https://two.example/$handle/status/$id#m</guid>
            <link>https://two.example/$handle/status/$id#m</link></item>"""
        } + "</channel></rss>"

    private val now = System.currentTimeMillis()

    // A post's number holds its time: https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/data/xcom/SyndicationSource.kt#snowflakeToMillis
    /** The number of a post published [days] ago. */
    private fun idAt(days: Long) = ((now - Duration.ofDays(days).toMillis() - 1_288_834_974_657L) shl 22).toString()

    /** When the post [id] was published, a short number being of 2026-11-06. */
    private fun millisOf(id: String) = if (id.length < 10) 1_793_959_200_000L else (id.toLong() shr 22) + 1_288_834_974_657L

    private fun dated(id: String, pattern: String): String =
        DateTimeFormatter.ofPattern(pattern, Locale.US).withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(millisOf(id)))

    private fun post(id: String) = Post(
        id = id, authorHandle = "example", authorName = "Example", text = "Post $id", publishedAtMillis = millisOf(id),
        permalink = "https://x.com/example/status/$id"
    )

    private val check = "<html><head><title>Making sure you're not a bot!</title></head><body></body></html>"

    private fun status(id: String, mark: String = "") =
        """{"code":200,"status":{"id":"$id","url":"https://x.com/example/status/$id","text":"Post $id, whole","created_timestamp":${millisOf(id) / 1000},
        "author":{"screen_name":"example","name":"Example"},
        "media":{"all":[{"type":"photo","url":"https://pbs.twimg.com/media/$id.jpg","width":10,"height":10}]}$mark}}"""

    @Test
    fun `FxTwitter's profile routes are left after 4 failed tries, every account loads from Nitter, its post routes still asked`() = runBlocking {
        sources(fxtwitter = true, nitter = true)
        answer = { url ->
            when {
                "/2/profile/" in url -> 404 to """{"code":404,"results":[]}"""
                "/2/status/" in url -> 200 to status("900")
                "/2/conversation/" in url -> 200 to status("900")
                "//one.example/" in url -> 200 to nitterPage(handleIn(url, "one.example"), "100")
                else -> 404 to ""
            }
        }
        for (handle in listOf("alice", "bob", "carol", "dan", "erin")) {
            val feed = (feeds.loadFeed(handle) as Outcome.Success).value
            assertEquals(listOf("100" to handle), feed.posts.map { it.id to it.authorHandle })
            assertEquals("one.example", feed.fetchedFromHost)
        }
        assertEquals(4, asked("/2/profile/"))
        assertEquals(3, asked("/2/profile/alice/"))

        val whole = get<FxTwitterSource>(FxTwitterSource::class.java).wholeText("900")
        assertEquals("Post 900, whole", (whole as FxTwitterSource.Whole.Text).text)
        assertEquals("900", (feeds.loadConversation("example", "900") as Outcome.Success).value.main!!.id)
        assertEquals(1, asked("/2/status/900"))
        assertEquals(1, asked("/2/conversation/900"))
        assertEquals(4, asked("/2/profile/"))
    }

    @Test
    fun `FxTwitter is asked once after a minute, then after two, and is back with its first answer`() = runBlocking {
        sources(fxtwitter = true, nitter = true)
        val down: (String) -> Pair<Int, String> = { url ->
            if ("//one.example/" in url) 200 to nitterPage(handleIn(url, "one.example"), "100") else 500 to """{"code":500}"""
        }
        answer = down
        feeds.loadFeed("alice")
        feeds.loadFeed("bob")
        assertEquals(4, asked("/2/profile/"))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        feeds.loadFeed("carol")
        assertEquals(5, asked("/2/profile/"))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        feeds.loadFeed("dan")
        assertEquals(5, asked("/2/profile/"))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        answer = { url ->
            if ("/2/profile/" in url) 200 to """{"code":200,"results":[{"id":"500","text":"Post 500","author":{"screen_name":"example","name":"Example"}}],"cursor":{"bottom":null}}""" else down(url)
        }
        val back = (feeds.loadFeed("example") as Outcome.Success).value
        assertEquals(listOf("500"), back.posts.map { it.id })
        assertEquals(FxTwitterSource.HOST, back.fetchedFromHost)
    }

    @Test
    fun `without a network FxTwitter's tries say nothing of it, it is asked as soon as the network is back`() = runBlocking {
        sources(fxtwitter = true)
        answer = { throw UnknownHostException("no network") }
        feeds.loadFeed("alice")
        val failed = feeds.loadFeed("bob") as Outcome.Failure
        assertTrue(failed.error is AppError.DnsFailure)
        assertEquals(6, asked("/2/profile/"))
        answer = { 404 to "" }
        assertEquals(AppError.InstanceError(FxTwitterSource.HOST, 404), (feeds.loadFeed("carol") as Outcome.Failure).error)
        assertEquals(9, asked("/2/profile/"))
        // Left alone from here: the last real error is told again, without a request.
        feeds.loadFeed("dan")
        assertEquals(AppError.InstanceError(FxTwitterSource.HOST, 404), (feeds.loadFeed("erin") as Outcome.Failure).error)
        assertEquals(10, asked("/2/profile/"))
    }

    @Test
    fun `a bot check on the page and a good RSS, the feed has the RSS posts, its server is asked first next time`() = runBlocking {
        sources(nitter = true)
        answer = { url ->
            when {
                "//one.example/" in url -> if (url.endsWith("/rss")) 403 to "refused" else 200 to check
                url.endsWith("/rss") -> 200 to rss(handleIn(url, "two.example"), "201", "202", "203")
                else -> 403 to "refused"
            }
        }
        val feed = (feeds.loadFeed("alice") as Outcome.Success).value
        assertEquals(listOf("201", "202", "203"), feed.posts.map { it.id })
        assertEquals("two.example", feed.fetchedFromHost)
        assertEquals(1, asked("one.example/alice/rss"))

        // Its page refused again and it is backed off, yet its feed comes first: the other's is not asked.
        val next = (feeds.loadFeed("bob") as Outcome.Success).value
        assertEquals(listOf("201", "202", "203"), next.posts.map { it.id })
        assertEquals(0, asked("one.example/bob/rss"))
    }

    @Test
    fun `a page refused and another server gone, the RSS is still asked`() = runBlocking {
        sources(nitter = true)
        answer = { url ->
            when {
                "//two.example/" in url -> throw UnknownHostException("gone")
                url.endsWith("/rss") -> 200 to rss(handleIn(url, "one.example"), "204")
                else -> 403 to "refused"
            }
        }
        val feed = (feeds.loadFeed("alice") as Outcome.Success).value
        assertEquals(listOf("204"), feed.posts.map { it.id })
    }

    @Test
    fun `a bot check on the page and no RSS, the check is told`() = runBlocking {
        sources(nitter = true)
        answer = { url -> if (url.endsWith("/rss")) 500 to "" else 200 to check }
        val error = (feeds.loadFeed("alice") as Outcome.Failure).error
        assertEquals("https://one.example/alice", (error as AppError.ChallengeRequired).url)
        assertEquals(2, asked("/rss"))
    }

    @Test
    fun `a server that limits its pages is not asked for its RSS while it cools down`() = runBlocking {
        sources(nitter = true)
        answer = { 429 to "" }
        assertTrue((feeds.loadFeed("alice") as Outcome.Failure).error is AppError.RateLimited)
        assertEquals(2, asked(".example/alice"))
        assertEquals(0, asked("/rss"))
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above; point 103, seen on the real network on 2026-12-27.
    @Test
    fun `a server that waits after a failure is asked for its page only once the RSS gave nothing`() = runBlocking {
        sources(nitter = true)
        // one.example fails and waits half a minute; two.example gives the page.
        answer = { url ->
            when {
                "//one.example/" in url -> 502 to ""
                url.endsWith("/rss") -> 404 to ""
                else -> 200 to nitterPage(handleIn(url, "two.example"), "100")
            }
        }
        assertEquals("two.example", (feeds.loadFeed("alice") as Outcome.Success).value.fetchedFromHost)

        // Its page checked, its RSS answers: the one that waits is not asked for its page.
        answer = { url ->
            when {
                url.endsWith("/rss") && "//two.example/" in url -> 200 to rss("bob", "201", "202")
                "//two.example/" in url -> 200 to check
                else -> 502 to ""
            }
        }
        requested.clear()
        assertEquals(listOf("201", "202"), (feeds.loadFeed("bob") as Outcome.Success).value.posts.map { it.id })
        assertEquals(listOf("https://two.example/bob", "https://two.example/bob/rss"), requested.toList())

        // No RSS either: then the one that waits, whose page is back.
        answer = { url ->
            when {
                url.endsWith("/rss") -> 502 to ""
                "//one.example/" in url -> 200 to nitterPage("carol", "300")
                else -> 200 to check
            }
        }
        requested.clear()
        assertEquals(listOf("300"), (feeds.loadFeed("carol") as Outcome.Success).value.posts.map { it.id })
        assertEquals("https://two.example/carol", requested.first())
        assertEquals("https://one.example/carol", requested.last())
        assertEquals(2, asked("/carol/rss"))
    }

    @Test
    fun `with every source refusing, each page and each RSS is asked once and the check is told`() = runBlocking {
        sources(nitter = true)
        answer = { url -> if ("//one.example/" in url || url.endsWith("/rss")) 502 to "" else 200 to check }
        feeds.loadFeed("alice")
        requested.clear()
        val error = (feeds.loadFeed("bob") as Outcome.Failure).error
        assertEquals("https://two.example/bob", (error as AppError.ChallengeRequired).url)
        assertEquals(4, requested.size)
        assertEquals(4, requested.toSet().size)
        // An account no server knows: the one that waits has its say too, the RSS is not asked.
        answer = { 404 to "" }
        requested.clear()
        assertTrue((feeds.loadFeed("nobody") as Outcome.Failure).error is AppError.AccountNotFound)
        assertEquals(setOf("https://one.example/nobody", "https://two.example/nobody"), requested.toSet())
    }

    /** Twelve days with a post, then three posts of years before, as a server gave them for a busy account. */
    private val recent = (0L until 12L).map(::idAt)
    private val strays = listOf(600L, 1300L, 3000L).map(::idAt)

    @Test
    fun `old posts a server mixes into its first page are left out, paging goes on below the recent ones`() = runBlocking {
        sources(nitter = true, archive = true)
        answer = { url ->
            when {
                url.endsWith("/rss") -> 200 to rss("example", *(recent + strays).toTypedArray())
                "/example" in url -> 200 to check
                else -> 200 to (recent + strays).joinToString("") { nitterPage("other", it) }
            }
        }
        val fromRss = (feeds.loadFeed("example") as Outcome.Success).value
        assertEquals(recent, fromRss.posts.map { it.id })
        assertEquals("archive|${recent.last()}", fromRss.nextCursor)
        val fromPage = (feeds.loadFeed("other") as Outcome.Success).value
        assertEquals(recent, fromPage.posts.map { it.id })
        assertEquals("archive|${recent.last()}", fromPage.nextCursor)
    }

    /** What an earlier version left: the strays stored, and the paging cursor below them. */
    private suspend fun storedWithStrays(cache: FeedCache) = cache.write(
        Feed(
            handle = "example", displayName = "Example", posts = (recent + strays).map(::post), fetchedFromHost = "one.example",
            fetchedAtMillis = now, nextCursor = "archive|${strays.last()}"
        )
    )

    /** The list of ids kept from a lookup [daysAgo]. */
    private fun archived(handle: String, ids: List<String>, daysAgo: Long = 0) =
        File(RuntimeEnvironment.getApplication().filesDir, "archive").apply { mkdirs() }.resolve("$handle.txt")
            .writeText("${now - Duration.ofDays(daysAgo).toMillis()}|archive\n" + ids.joinToString("\n"))

    @Test
    fun `old posts stored by an earlier version, scrolling fills from below the recent ones and nothing stored goes`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        answer = { url -> if ("/2/status/" in url) 200 to status(url.substringAfterLast('/')) else 403 to "" }
        val hole = (12L until 30L).map(::idAt)
        val older = listOf(3100L, 3200L).map(::idAt)
        archived("example", recent + hole + strays + older)
        val cache = get<FeedCache>(FeedCache::class.java)
        storedWithStrays(cache)

        val read = mutableListOf<String>()
        repeat(2) {
            val page = (feeds.loadFeed("example", cache.read("example")!!.nextCursor) as Outcome.Success).value
            read += page.posts.map { it.id }
            cache.append(page, isPagedFetch = true)
        }
        // The hole first, whole and once, then what is older still.
        assertEquals(hole + older, read)
        assertEquals((recent + hole + strays + older).toSet(), cache.read("example")!!.posts.map { it.id }.toSet())
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above; point 103, a page read on the real network on 2026-12-27.
    private fun idAtHours(hours: Long) = ((now - Duration.ofHours(hours).toMillis() - 1_288_834_974_657L) shl 22).toString()

    /** Two days with 29 posts, then three posts 9, 24 and 11 days apart. */
    private val busy = (0L until 29L).map { idAtHours(it * 5 / 3) }
    private val scatter = listOf(11L, 35L, 46L).map(::idAt)

    private suspend fun store(cache: FeedCache, handle: String, ids: List<String>, cursor: String? = "archive|${ids.last()}") = cache.write(
        Feed(handle, handle, posts = ids.map { post(it).copy(authorHandle = handle) }, fetchedFromHost = "one.example", fetchedAtMillis = now, nextCursor = cursor)
    )

    /** The pages further down as a reader scrolls through them, each given to the cache, until it has no further one. */
    private suspend fun scrollToTheEnd(cache: FeedCache, handle: String = "example"): List<List<String>> {
        val pages = mutableListOf<List<String>>()
        while (true) {
            val cursor = cache.read(handle)!!.nextCursor ?: return pages
            assertTrue("never ends: $pages", pages.size < 10)
            val page = (feeds.loadFeed(handle, cursor) as Outcome.Success).value
            pages += page.posts.map { it.id }
            cache.append(page, isPagedFetch = true)
        }
    }

    @Test
    fun `a first page with a 9 day hole is shown whole, the next page asks right below the hole`() = runBlocking {
        sources(fxtwitter = true, nitter = true, archive = true)
        answer = { url ->
            when {
                "/2/status/" in url -> 200 to status(url.substringAfterLast('/'))
                "//one.example/" in url -> 200 to (busy + scatter).joinToString("") { nitterPage("example", it) }
                else -> 403 to ""
            }
        }
        val hole = (3L until 11L).map(::idAt)
        val below = (12L until 20L).map(::idAt)
        archived("example", (busy + hole + scatter + below).sortedByDescending { it.toLong() })
        val cache = get<FeedCache>(FeedCache::class.java)

        val first = (feeds.loadFeed("example") as Outcome.Success).value
        assertEquals(busy + scatter, first.posts.map { it.id })
        assertEquals("archive|${busy.last()}", first.nextCursor)
        cache.append(first)

        val pages = scrollToTheEnd(cache)
        assertEquals(hole + below.take(4), pages.first())
        assertEquals(hole + below, pages.flatten())
        assertEquals((busy + hole + scatter + below).toSet(), cache.read("example")!!.posts.map { it.id }.toSet())
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above; a server's page of 2026-12-27.
    @Test
    fun `a first page of five posts of twenty minutes, then years before, the next page asks right below the fifth`() = runBlocking {
        sources(fxtwitter = true, nitter = true, archive = true)
        val fresh = (10L..30L step 5).map { ((now - Duration.ofMinutes(it).toMillis() - 1_288_834_974_657L) shl 22).toString() }
        // 2025-08-03, 2023-06-29, 2023-06-15 and 2021-11-05, from 2026-12-27.
        val old = listOf(511L, 1277L, 1291L, 1878L).map(::idAt)
        answer = { url ->
            when {
                "/2/status/" in url -> 200 to status(url.substringAfterLast('/'))
                "//one.example/" in url -> 200 to (fresh + old).joinToString("") { nitterPage("example", it) }
                else -> 403 to ""
            }
        }
        val hole = (1L until 9L).map(::idAt)
        val below = (1900L until 1904L).map(::idAt)
        archived("example", fresh + hole + old + below)
        val cache = get<FeedCache>(FeedCache::class.java)

        val first = (feeds.loadFeed("example") as Outcome.Success).value
        assertEquals(fresh + old, first.posts.map { it.id })
        assertEquals("archive|${fresh.last()}", first.nextCursor)
        cache.append(first)

        assertEquals(hole + below, scrollToTheEnd(cache).flatten())
        for (id in fresh + old) assertEquals(0, asked("/2/status/$id"))
    }

    @Test
    fun `a stored account with a 9 day hole, its cursor far below, the next page asks right below the hole`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        answer = { url -> if ("/2/status/" in url) 200 to status(url.substringAfterLast('/')) else 403 to "" }
        val hole = (3L until 11L).map(::idAt)
        val older = (60L until 70L).map(::idAt)
        archived("example", busy + hole + scatter + older)
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", busy + scatter)
        val pages = scrollToTheEnd(cache)
        assertEquals(hole + older.take(4), pages.first())
        assertEquals(hole + older, pages.flatten())
    }

    @Test
    fun `a 9 day hole that is a real silence, the pages go on below it, each post asked once, and end`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        answer = { url -> if ("/2/status/" in url) 200 to status(url.substringAfterLast('/')) else 403 to "" }
        val older = (60L until 90L).map(::idAt)
        archived("example", busy + scatter + older)
        val cache = get<FeedCache>(FeedCache::class.java)
        // The cursor right below the busy days, as a first page leaves it.
        store(cache, "example", busy + scatter, cursor = "archive|${busy.last()}")
        assertEquals(older, scrollToTheEnd(cache).flatten())
        for (id in older) assertEquals(1, asked("/2/status/$id"))
        assertEquals(older.size, asked("/2/status/"))
    }

    @Test
    fun `a hole of posts left out as sensitive does not stop the pages below it`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        val shown = (52L..80L step 7).map(::idAtHours)
        val sensitive = (0L until 15L).map { idAtHours(96 + it * 10) }
        answer = { url ->
            val id = url.substringAfterLast('/')
            if ("/2/status/" in url) 200 to status(id, if (id in sensitive) ""","possibly_sensitive":true""" else "") else 403 to ""
        }
        val older = (60L until 74L).map(::idAt)
        archived("example", busy + shown + sensitive + scatter + older)
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", busy + scatter)
        assertEquals(shown + older, scrollToTheEnd(cache).flatten())
        for (id in sensitive) assertEquals(1, asked("/2/status/$id"))
    }

    @Test
    fun `without the archives, a hole does not send Nitter's search over posts already stored`() = runBlocking {
        sources(nitter = true)
        answer = { url -> if (url.endsWith("/rss")) 200 to rss("example", *(busy + scatter).toTypedArray()) else 200 to check }
        val first = (feeds.loadFeed("example") as Outcome.Success).value
        assertEquals(scatter.last().toLong() - 1, SearchCursor.parse(first.nextCursor)!!.maxId)
    }

    /** What web.archive.org's index answers for an account it knows [ids] of. */
    private fun index(handle: String, ids: List<String>) =
        (listOf("""["original"]""") + ids.map { """["https://x.com/$handle/status/$it"]""" }).joinToString(",\n", "[", "]")

    private val down = AppError.InstanceError("web.archive.org", 503)

    @Test
    fun `the archive in 503 is a failure and not the end, and once it answers the page comes`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        answer = { url -> if ("web.archive.org" in url) 503 to "busy" else 403 to "" }
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        val cursor = "archive|${idAt(1)}"
        assertEquals(Outcome.Failure(down), feeds.loadFeed("example", cursor))
        // Two lists, each tried twice; then left alone a quarter of an hour, the same failure told at once.
        assertEquals(4, asked("web.archive.org"))
        assertEquals(Outcome.Failure(down), feeds.loadFeed("example", cursor))
        assertEquals(0, feeds.fillGaps("example"))
        assertEquals(4, asked("web.archive.org"))
        assertEquals(cursor, cache.read("example")!!.nextCursor)

        answer = { url ->
            when {
                "web.archive.org" in url -> 200 to index("example", listOf(idAt(2), idAt(3)))
                "/2/status/" in url -> 200 to status(url.substringAfterLast('/'))
                else -> 403 to ""
            }
        }
        ShadowSystemClock.advanceBy(Duration.ofMinutes(16))
        assertEquals(listOf(idAt(2), idAt(3)), scrollToTheEnd(cache).flatten())
    }

    @Test
    fun `an archive too slow to answer is told as such`() = runBlocking {
        sources(archive = true)
        answer = { throw SocketTimeoutException("slow") }
        val error = (feeds.loadFeed("example", "archive|${idAt(1)}") as Outcome.Failure).error
        assertEquals("web.archive.org", (error as AppError.Timeout).host)
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above.
    @Test
    fun `an archive that answers and knows no post is the end, DuckDuckGo down included`() = runBlocking {
        sources(archive = true, duck = true)
        answer = { url -> if ("duckduckgo" in url) 202 to "" else 200 to "[]" }
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        repeat(2) {
            val page = (feeds.loadFeed("example", "archive|${idAt(1)}") as Outcome.Success).value
            assertEquals(emptyList<Post>(), page.posts)
            assertEquals(null, page.nextCursor)
        }
        assertEquals(2, asked("web.archive.org"))
        assertEquals(listOf(emptyList<String>()), scrollToTheEnd(cache))
    }

    @Test
    fun `one of the archive's two lists down, what the other knows comes and is not the end`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        answer = { url ->
            when {
                "url=twitter.com" in url -> 503 to ""
                "web.archive.org" in url -> 200 to index("example", listOf(idAt(2)))
                "/2/status/" in url -> 200 to status(url.substringAfterLast('/'))
                else -> 403 to ""
            }
        }
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        val page = (feeds.loadFeed("example", "archive|${idAt(1)}") as Outcome.Success).value
        assertEquals(listOf(idAt(2)), page.posts.map { it.id })
        assertEquals(Outcome.Failure(down), feeds.loadFeed("example", cache.append(page, isPagedFetch = true).nextCursor))
    }

    @Test
    fun `the archive down and DuckDuckGo up, its few posts come, then a failure, and the archive is asked again later`() = runBlocking {
        sources(fxtwitter = true, archive = true, duck = true)
        var known: Pair<Int, String> = 503 to ""
        answer = { url ->
            when {
                "web.archive.org" in url -> known
                "duckduckgo" in url -> 200 to listOf(2L, 3L).joinToString { "https%3A%2F%2Fx.com%2Fexample%2Fstatus%2F${idAt(it)}" }
                "/2/status/" in url -> 200 to status(url.substringAfterLast('/'))
                else -> 403 to ""
            }
        }
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        val page = (feeds.loadFeed("example", "archive|${idAt(1)}") as Outcome.Success).value
        assertEquals(listOf(idAt(2), idAt(3)), page.posts.map { it.id })
        val next = cache.append(page, isPagedFetch = true).nextCursor
        repeat(2) { assertEquals(Outcome.Failure(down), feeds.loadFeed("example", next)) }
        assertEquals(4, asked("web.archive.org"))
        assertEquals(1, asked("duckduckgo"))
        // The short list is not the one kept for a day.
        assertFalse(File(RuntimeEnvironment.getApplication().filesDir, "archive/example.txt").exists())

        known = 200 to index("example", (2L..5L).map(::idAt))
        ShadowSystemClock.advanceBy(Duration.ofMinutes(16))
        assertEquals(listOf(idAt(4), idAt(5)), scrollToTheEnd(cache).flatten())
        assertTrue(File(RuntimeEnvironment.getApplication().filesDir, "archive/example.txt").exists())
    }

    @Test
    fun `DuckDuckGo alone switched on knows no post, the archive switched on since is asked at once`() = runBlocking {
        sources(fxtwitter = true, duck = true)
        answer = { url -> if ("web.archive.org" in url) 200 to index("example", listOf(idAt(2))) else if ("/2/status/" in url) 200 to status(idAt(2)) else 200 to "" }
        val cursor = "archive|${idAt(1)}"
        assertEquals(null, (feeds.loadFeed("example", cursor) as Outcome.Success).value.nextCursor)
        sources(fxtwitter = true, archive = true, duck = true)
        assertEquals(listOf(idAt(2)), (feeds.loadFeed("example", cursor) as Outcome.Success).value.posts.map { it.id })
    }

    /** The posts read by their id: [sensitive] ones marked so, [unread] ones failing, the rest plain. */
    private fun readings(sensitive: List<String> = emptyList(), unread: () -> List<String> = { emptyList() }): (String) -> Pair<Int, String> = { url ->
        val id = url.substringAfterLast('/')
        when {
            "/2/status/" !in url -> 403 to ""
            id in unread() -> 500 to ""
            else -> 200 to status(id, if (id in sensitive) ""","possibly_sensitive":true""" else "")
        }
    }

    @Test
    fun `a page of sensitive posts alone goes on in the same call`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        val sensitive = (2L..21L).map(::idAt)
        val plain = listOf(22L, 23L).map(::idAt)
        answer = readings(sensitive)
        archived("example", listOf(idAt(1)) + sensitive + plain)
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        val page = (feeds.loadFeed("example", "archive|${idAt(1)}") as Outcome.Success).value
        assertEquals(plain, page.posts.map { it.id })
        assertEquals(sensitive.toSet(), page.leftOut)
    }

    @Test
    fun `three pages of sensitive posts are not the end, the next call goes on below them`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        val sensitive = (2L..41L).map(::idAt)
        val plain = listOf(42L, 43L).map(::idAt)
        answer = readings(sensitive)
        archived("example", listOf(idAt(1)) + sensitive + plain)
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        val pages = scrollToTheEnd(cache)
        assertEquals(emptyList<String>(), pages.first())
        assertEquals(plain, pages.flatten())
        for (id in sensitive) assertEquals(1, asked("/2/status/$id"))
    }

    @Test
    fun `posts that all fail to be read are a failure after three pages, and come once they can be read`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        val older = (2L..51L).map(::idAt)
        var unread = older
        answer = readings { unread }
        archived("example", listOf(idAt(1)) + older)
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        val cursor = "archive|${idAt(1)}"
        assertEquals(Outcome.Failure(AppError.InstanceError(SyndicationSource.HOST, 0)), feeds.loadFeed("example", cursor))
        assertEquals(36, requested.filter { "/2/status/" in it }.distinct().size)
        assertEquals(cursor, cache.read("example")!!.nextCursor)
        unread = emptyList()
        assertEquals(older, scrollToTheEnd(cache).flatten())
    }

    @Test
    fun `the last posts of a list, some sensitive and the others unread, are not the end`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        val sensitive = (2L..6L).map(::idAt)
        val last = (7L..9L).map(::idAt)
        var unread = last
        answer = readings(sensitive) { unread }
        archived("example", listOf(idAt(1)) + sensitive + last)
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        val page = (feeds.loadFeed("example", "archive|${idAt(1)}") as Outcome.Success).value
        assertEquals(emptyList<Post>(), page.posts)
        val next = cache.append(page, isPagedFetch = true).nextCursor
        assertEquals(Outcome.Failure(AppError.InstanceError(SyndicationSource.HOST, 0)), feeds.loadFeed("example", next))
        unread = emptyList()
        assertEquals(last, scrollToTheEnd(cache).flatten())
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above.
    @Test
    fun `a list of three pages just, its last posts unread, is not at its end`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        val sensitive = (2L..34L).map(::idAt)
        val last = (35L..37L).map(::idAt)
        var unread = last
        answer = readings(sensitive) { unread }
        archived("example", listOf(idAt(1)) + sensitive + last)
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        val page = (feeds.loadFeed("example", "archive|${idAt(1)}") as Outcome.Success).value
        val next = cache.append(page, isPagedFetch = true).nextCursor
        assertEquals(Outcome.Failure(AppError.InstanceError(SyndicationSource.HOST, 0)), feeds.loadFeed("example", next))
        unread = emptyList()
        assertEquals(last, scrollToTheEnd(cache).flatten())
    }

    @Test
    fun `a page of FxTwitter with sensitive posts alone keeps its way further down`() = runBlocking {
        sources(fxtwitter = true)
        answer = { url ->
            if ("/2/profile/" !in url) 404 to ""
            else 200 to """{"code":200,"results":[{"id":"${idAt(2)}","text":"Post","possibly_sensitive":true,"author":{"screen_name":"example","name":"Example"}}],"cursor":{"bottom":"c3"}}"""
        }
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)), cursor = FxCursor.of("c2"))
        val page = (feeds.loadFeed("example", FxCursor.of("c2")) as Outcome.Success).value
        assertEquals(setOf(idAt(2)), page.leftOut)
        assertEquals(FxCursor.of("c3"), cache.append(page, isPagedFetch = true).nextCursor)
    }

    @Test
    fun `an archive down, the list of two days ago still gives its posts and its last one is not the end`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        answer = { url ->
            when {
                "web.archive.org" in url -> 503 to ""
                "/2/status/" in url -> 200 to status(url.substringAfterLast('/'))
                else -> 403 to ""
            }
        }
        archived("example", listOf(idAt(1), idAt(5), idAt(6)), daysAgo = 2)
        val cache = get<FeedCache>(FeedCache::class.java)
        store(cache, "example", listOf(idAt(1)))
        val page = (feeds.loadFeed("example", "archive|${idAt(1)}") as Outcome.Success).value
        assertEquals(listOf(idAt(5), idAt(6)), page.posts.map { it.id })
        val next = cache.append(page, isPagedFetch = true).nextCursor
        assertEquals(Outcome.Failure(down), feeds.loadFeed("example", next))
    }

    /** Followed accounts, each with one stored post some days old and one the archive knows a day below, or no list at all. */
    private suspend fun follow(cache: FeedCache, vararg accounts: Triple<String, Long, Boolean>) {
        val store = get<AccountStore>(AccountStore::class.java)
        for ((handle, days, listed) in accounts) {
            store.add(handle)
            store(cache, handle, listOf(idAt(days)))
            if (listed) archived(handle, listOf(idAt(days), idAt(days + 1)))
        }
    }

    /** The archive down, every post read by its id, as its account's. */
    private fun postsOnly(vararg accounts: Triple<String, Long, Boolean>): (String) -> Pair<Int, String> = { url ->
        val id = url.substringAfterLast('/')
        val handle = accounts.firstOrNull { (_, days, _) -> id == idAt(days + 1) }?.first
        when {
            "web.archive.org" in url -> 503 to ""
            "/2/status/" in url && handle != null -> 200 to status(id).replace("\"example\"", "\"$handle\"")
            else -> 403 to ""
        }
    }

    @Test
    fun `in Home an account whose page failed is passed over a while, the others are paged`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        val accounts = arrayOf(Triple("alice", 40L, false), Triple("bob", 50L, true), Triple("carol", 60L, true), Triple("dave", 70L, true))
        answer = postsOnly(*accounts)
        val cache = get<FeedCache>(FeedCache::class.java)
        follow(cache, *accounts)
        val timeline = get<TimelineRepository>(TimelineRepository::class.java)
        val first = timeline.loadMore()
        assertEquals(mapOf<String, AppError>("alice" to down), first.errors)
        assertEquals(1, first.added)
        repeat(2) { assertEquals(emptyMap<String, AppError>(), timeline.loadMore().errors) }
        for (days in listOf(51L, 61L, 71L)) assertEquals(1, asked("/2/status/${idAt(days)}"))
        assertEquals("archive|${idAt(40)}", cache.read("alice")!!.nextCursor)
        assertEquals(4, asked("web.archive.org"))
    }

    @Test
    fun `in Home the accounts asked first all fail, the next ones have their turn at once`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        val accounts = arrayOf(Triple("alice", 40L, false), Triple("bob", 50L, false), Triple("carol", 60L, true))
        answer = postsOnly(*accounts)
        val cache = get<FeedCache>(FeedCache::class.java)
        follow(cache, *accounts)
        val page = get<TimelineRepository>(TimelineRepository::class.java).loadMore()
        assertEquals(1, page.added)
        assertEquals(setOf("alice", "bob"), page.errors.keys)
        assertTrue(page.canLoadMore)
    }

    @Test
    fun `X's embed refuses, the mark, an archived post and an opened post come from FxTwitter`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        answer = { url ->
            when {
                "tweet-result" in url -> 403 to ""
                "/2/status/301" in url -> 200 to status("301", ""","possibly_sensitive":true""")
                "/2/status/" in url -> 200 to status(url.substringAfterLast('/'), ""","possibly_sensitive":false""")
                else -> 404 to ""
            }
        }
        val syndication = get<SyndicationSource>(SyndicationSource::class.java)
        val ask = SensitiveChecks.fromSyndication(syndication)
        assertEquals(MarkCompletion.Answer.Known(true), ask("301"))
        assertEquals(MarkCompletion.Answer.Known(false), ask("302"))

        val archive = get<ArchiveSource>(ArchiveSource::class.java)
        File(RuntimeEnvironment.getApplication().filesDir, "archive/example.txt").writeText("${System.currentTimeMillis()}|archive\n303")
        val page = (archive.page("example", below = 400) as Outcome.Success).value
        assertEquals(listOf("303"), page.posts.map { it.id })
        assertEquals("Post 303, whole", page.posts.single().text)

        val opened = syndication.fetchPost("304", completeLongText = true)!!
        assertEquals("Post 304, whole", opened.text)
        assertFalse(opened.textCut)
        // Refused 3 times, the embed is left; the posts came whole, no text asked beside.
        assertEquals(3, asked("tweet-result"))
        assertEquals(4, asked("/2/status/"))
        assertEquals(4, asked("api.fxtwitter.com"))
    }

    @Test
    fun `with FxTwitter off a refused embed stays a failure and FxTwitter is not asked`() = runBlocking {
        sources(archive = true)
        answer = { 403 to "" }
        val syndication = get<SyndicationSource>(SyndicationSource::class.java)
        assertEquals(SyndicationSource.Read.Failed, syndication.read("301"))
        assertEquals(MarkCompletion.Answer.Unavailable, SensitiveChecks.fromSyndication(syndication)("302"))
        assertEquals(0, asked("fxtwitter"))
    }

    @Test
    fun `a post the embed says is gone is an answer, FxTwitter is not asked`() = runBlocking {
        sources(fxtwitter = true)
        val syndication = get<SyndicationSource>(SyndicationSource::class.java)
        answer = { url -> if ("id=302&" in url) 200 to """{"__typename":"TweetTombstone"}""" else 404 to "" }
        for (id in listOf("301", "302", "303", "304", "305")) assertEquals(SyndicationSource.Read.Gone, syndication.read(id))
        assertEquals(5, asked("tweet-result"))
        assertEquals(0, asked("fxtwitter"))
        // Neither gave a definitive answer: worth asking again.
        answer = { 503 to "" }
        assertEquals(SyndicationSource.Read.Failed, syndication.read("306"))
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests above.
    @Test
    fun `a post in 404 at FxTwitter while the embed refuses is left for this session, never written as gone`() = runBlocking {
        sources(fxtwitter = true, archive = true)
        answer = { url ->
            when {
                "tweet-result?id=302&" in url -> 404 to ""
                "tweet-result" in url -> 403 to ""
                "/2/status/303" in url -> 200 to status("303", ""","possibly_sensitive":false""")
                else -> 404 to ""
            }
        }
        val folder = File(RuntimeEnvironment.getApplication().filesDir, "archive")
        val archive = get<ArchiveSource>(ArchiveSource::class.java)
        File(folder, "example.txt").writeText("${System.currentTimeMillis()}|archive\n303\n302\n301")

        val first = (archive.page("example", below = 400) as Outcome.Success).value
        assertEquals(listOf("303"), first.posts.map { it.id })
        assertEquals(3, asked("/2/status/301"))
        // Only what the embed itself said is gone is kept.
        assertEquals(listOf("302"), File(folder, "example.gone").readLines())

        requested.clear()
        val second = (archive.page("example", below = 400) as Outcome.Success).value
        assertEquals(listOf("303"), second.posts.map { it.id })
        assertEquals(0, asked("301"))
        assertEquals(0, asked("302"))
        // Its mark waits as that of a post the embed no longer serves.
        val syndication = get<SyndicationSource>(SyndicationSource::class.java)
        assertEquals(SyndicationSource.Read.Missing, syndication.read("301"))
        assertEquals(MarkCompletion.Answer.Gone, SensitiveChecks.fromSyndication(syndication)("301"))
    }

    @Test
    fun `x com's empty shell is read for three accounts, then left a quarter of an hour`() = runBlocking {
        sources(xcom = true)
        answer = { 200 to "<html><body>" + "x".repeat(17_000) + "</body></html>" }
        val errors = listOf("alice", "bob", "carol", "dan", "erin").map { (feeds.loadHead(it) as Outcome.Failure).error }
        assertEquals(3, asked("https://x.com/"))
        assertEquals(1, errors.distinct().size)
        assertTrue(errors.first() is AppError.ParseFailure)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(16))
        feeds.loadHead("alice")
        feeds.loadHead("bob")
        assertEquals(4, asked("https://x.com/"))
    }

    @Test
    fun `x com out of reach is no empty page`() = runBlocking {
        sources(xcom = true)
        answer = { throw UnknownHostException("no network") }
        repeat(5) { feeds.loadHead("alice") }
        assertEquals(5, asked("https://x.com/"))
    }
}
