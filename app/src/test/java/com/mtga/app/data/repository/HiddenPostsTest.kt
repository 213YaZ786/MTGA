package com.mtga.app.data.repository

import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.FollowedAccount
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.accounts.SubscriptionCodec
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.di.appModule
import com.mtga.app.sync.NewPosts
import kotlinx.coroutines.runBlocking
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
import org.koin.java.KoinJavaComponent.get
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

// Test protocol: JUnit 4 on Robolectric, the app's real stores from Koin over an empty files folder, as SensitivePostsTest.
// https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/data/repository/SensitivePostsTest.kt#setUp
/**
 * Reposts and replies hidden for one account (requests.md point 89): gone from Home, its folders and the notifications,
 * kept in the cache, back when the choice is undone, and never written in the exported file.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36])
class HiddenPostsTest {

    private lateinit var accounts: AccountStore
    private lateinit var cache: FeedCache
    private lateinit var timeline: TimelineRepository

    /** An hour ago: inside any retention. */
    private val base = System.currentTimeMillis() - 3_600_000

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        startKoin {
            androidContext(context)
            modules(appModule)
        }
        accounts = get(AccountStore::class.java)
        cache = get(FeedCache::class.java)
        timeline = get(TimelineRepository::class.java)
        accounts.add("example")
        accounts.add("second")
    }

    @After
    fun tearDown() = stopKoin()

    private fun post(id: String, minutes: Int, kind: PostKind = PostKind.ORIGINAL, author: String = "example", related: String? = null) = Post(
        id = id, authorHandle = author, authorName = author, text = "Post $id",
        publishedAtMillis = base + minutes * 60_000L, permalink = "https://x.com/$author/status/$id",
        kind = kind, relatedHandle = related
    )

    private val own = post("1", 5)
    private val repost = post("2", 4, PostKind.REPOST, author = "other", related = "example")
    private val reply = post("3", 3, PostKind.REPLY, related = "other")
    /** The author answering itself is its thread, not a reply to somebody. */
    private val thread = post("4", 2, PostKind.REPLY, related = "Example")
    private val unnamed = post("5", 1, PostKind.REPLY)
    private val all = listOf(own, repost, reply, thread, unnamed)

    private fun home(folder: String? = null) = runBlocking { timeline.cached(folder).posts.map { it.id } }

    @Test
    fun `hidden reposts and replies leave Home and come back`() = runBlocking {
        cache.write(Feed("example", "Example", all, "api.fxtwitter.com", 1))
        assertEquals(listOf("1", "2", "3", "4", "5"), home())

        accounts.setHideReposts("example", true)
        assertEquals(listOf("1", "3", "4", "5"), home())
        accounts.setHideReplies("example", true)
        assertEquals(listOf("1", "4", "5"), home(FollowedAccount.MAIN))

        // The cache keeps everything: the account's own page and automatic saving read it.
        assertEquals(listOf("1", "2", "3", "4", "5"), cache.read("example")!!.posts.map { it.id })
        assertEquals(5, timeline.stored().size)

        accounts.setHideReposts("example", false)
        accounts.setHideReplies("example", false)
        assertEquals(listOf("1", "2", "3", "4", "5"), home())
    }

    @Test
    fun `a post hidden for one account still shows from another that has it`() = runBlocking {
        cache.write(Feed("example", "Example", listOf(repost), "api.fxtwitter.com", 1))
        cache.write(Feed("second", "Second", listOf(repost.copy(relatedHandle = "second")), "api.fxtwitter.com", 1))
        accounts.setHideReposts("example", true)
        assertEquals(listOf("2"), home())
        accounts.setHideReposts("second", true)
        assertEquals(emptyList<String>(), home())
    }

    @Test
    fun `what an account hides is not announced`() {
        val before = mapOf("example" to NewPosts.snapshot(listOf(unnamed)))
        val followed = listOf(FollowedAccount("Example", hideReposts = true, hideReplies = true))
        val after = mapOf("example" to FeedTuner.of(followed, "example").tune(all))
        val announced = NewPosts.detect(before, after, sinceMillis = 0).map { it.id }
        assertTrue("1" in announced)
        assertFalse("2" in announced || "3" in announced)
    }

    @Test
    fun `an accounts file from before the two choices is read, both off`() {
        val folder = RuntimeEnvironment.getApplication().filesDir
        File(folder, "accounts.json").writeText("""[{"handle":"nasa","folder":"Space","addedAtMillis":5}]""")
        val read = AccountStore(RuntimeEnvironment.getApplication())
        assertEquals(listOf(FollowedAccount("nasa", folder = "Space", addedAtMillis = 5)), read.accounts.value)
        // A choice made is kept by the next start.
        read.setHideReposts("NASA", true)
        val again = AccountStore(RuntimeEnvironment.getApplication()).accounts.value.single()
        assertTrue(again.hideReposts)
        assertFalse(again.hideReplies)
    }

    @Test
    fun `the exported file keeps Squawker's fields alone`() {
        val plain = FollowedAccount("nasa", folder = "Space")
        val folders = listOf(FollowedAccount.MAIN, "Space")
        // Our own choices are under "mtga" alone (point 95), the keys Squawker reads are the same without them.
        val files = listOf(plain, plain.copy(hideReposts = true, hideReplies = true))
            .map { SubscriptionCodec.export(listOf(it), folders, nowMillis = 0).substringBefore(",\"mtga\":") }
        assertEquals(files[0], files[1])
    }
}
