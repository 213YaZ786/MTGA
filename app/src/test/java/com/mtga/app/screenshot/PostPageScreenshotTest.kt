package com.mtga.app.screenshot

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.feature.post.RepliesUiState
import org.koin.core.context.GlobalContext
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import org.junit.Assert.assertTrue
import com.mtga.app.core.model.Conversation
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import com.mtga.app.core.model.PostStats
import com.mtga.app.core.model.VerifiedType
import com.mtga.app.di.appModule
import com.mtga.app.feature.post.PostPage
import com.mtga.app.feature.post.ThreadState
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
 * A post's own page as PostDetailScreen draws it (requests.md point 72): the real PostPage over fixed data, with no top
 * capsule, the post straight on the page, its counts (the replies' among them, no heading over the replies since point
 * 82) and three round actions in one row, then the replies. Four states, each on a phone and a tablet by day and by night, then at 200 % text and on a 360 dp
 * phone: post_page_short (a short post and two replies), post_page_thread (what it answers, the author's thread, a long
 * text and three chains), post_page_none ("No replies yet"), post_page_loading, and post_page_scrolled (point 76: a
 * long thread swiped up under a 48 dp status bar). Koin is started with the app's module, since the page asks for the
 * downloader and the settings.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#PostPageScreenshotTest
 * not ported: Frontr's comment tree (CommentLine, loadingMore, failedMore: X's replies come as chains of cards here),
 * withCommentsPlain (PagesPlainScreenshotTest draws the page with glass off), wrapEdge (captureEdge's 360 dp at 200 %
 * is not drawn; the 360 dp and the 200 % pictures show the row wrapping)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class PostPageScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private fun post(id: String, handle: String, name: String, text: String, hoursAgo: Int, stats: PostStats?, kind: PostKind = PostKind.ORIGINAL) = Post(
        id = id,
        authorHandle = handle,
        authorName = name,
        text = text,
        publishedAtMillis = FIXED_NOW - hoursAgo * 60 * 60 * 1000L,
        permalink = "https://x.com/$handle/status/$id",
        kind = kind,
        relatedHandle = if (kind == PostKind.REPLY) "NASA" else null,
        stats = stats
    )

    private val short = post(
        "1850000000000000031", "NASA", "NASA",
        "Liftoff! The crew is on its way to the station.", 2,
        PostStats(replies = 128, reposts = 412, likes = 9_300, views = 58_000)
    ).copy(verified = VerifiedType.BLUE)

    private val long = post(
        "1850000000000000032", "NASA", "NASA",
        "Today two astronauts stepped outside the station for six hours and twelve minutes. They replaced the pump on the " +
            "cooling loop that failed in March, routed two new cables to the science platform, and photographed the " +
            "radiator panels for the engineers on the ground. The new pump was switched on before they came back inside, " +
            "and the loop held its pressure through the night. Thank you to every team that made the day possible.",
        3, PostStats(replies = 2_431, reposts = 18_200, likes = 145_000, views = 4_100_000)
    ).copy(verified = VerifiedType.BLUE)

    private val before = post("1850000000000000030", "NASA", "NASA", "Tomorrow at 13:00 UTC: two astronauts step outside to replace a pump.", 26, PostStats(replies = 41, reposts = 97, likes = 2_100))
    private val after = post("1850000000000000033", "NASA", "NASA", "The replay is up on our page, with every step explained.", 2, PostStats(replies = 12, reposts = 40, likes = 800))

    private fun reply(id: String, handle: String, name: String, text: String, hoursAgo: Int, likes: Int) =
        post(id, handle, name, text, hoursAgo, PostStats(replies = 1, reposts = 0, likes = likes), PostKind.REPLY)

    private val replies = listOf(
        listOf(reply("1850000000000000041", "marie_k", "Marie K", "Watched it live with my class, they loved every minute.", 1, 30)),
        listOf(
            reply("1850000000000000042", "ada_l", "Ada L", "How long did the pump swap itself take?", 1, 12),
            reply("1850000000000000043", "NASA", "NASA", "About two hours of the six, the rest was cables and photos.", 1, 64)
        ),
        listOf(reply("1850000000000000044", "a_very_long_handle", "Somebody With A Very Long Display Name Indeed", "Incredible work from everyone involved.", 2, 5))
    )

    private fun ready(main: Post, ancestors: List<Post>, continuation: List<Post>, chains: List<List<Post>>) = ThreadState.Ready(
        Conversation(ancestors = ancestors, main = main, continuation = continuation, replies = chains, host = "api.fxtwitter.com")
    )

    private val shortReady = ready(short, emptyList(), emptyList(), replies.take(2))
    private val threadReady = ready(long, listOf(before), listOf(after), replies)
    // The "none" page's post carries 0 replies, so its counts agree with the line where the replies would be.
    private val noneShown = short.copy(stats = PostStats(replies = 0, reposts = 3, likes = 40))
    private val noneReady = ready(noneShown, emptyList(), emptyList(), emptyList())

    // Point 86: the same short page with a further page of replies waiting, being read or refused.
    private val pagedReady = ThreadState.Ready(shortReady.conversation.copy(cursor = "c2"))

    @Composable
    private fun Page(thread: ThreadState, shown: Post, replies: RepliesUiState = RepliesUiState()) {
        PostPage(
            replies = replies,
            listState = rememberLazyListState(),
            post = shown,
            thread = thread,
            onOpenProfile = {},
            onOpenHashtag = {},
            onOpenPost = {},
            onRetry = {},
            onVerify = {},
            shareLink = shown.permalink
        )
    }

    @Test
    fun shortPost() = capture("post_page_short") { Page(shortReady, short) }

    @Test
    fun thread() = capture("post_page_thread") { Page(threadReady, long) }

    @Test
    fun none() = capture("post_page_none") { Page(noneReady, noneShown) }

    // The feathers fall for ever while the replies load, so the page never idles: the test clock is held, as
    // HoldMenuCloseDraftScreenshotTest holds it (mainClock.autoAdvance = false), and the mark drawn at its first frame.
    // https://developer.android.com/develop/ui/compose/testing/synchronization#disable-autosync
    @Test
    fun loading() {
        compose.mainClock.autoAdvance = false
        try {
            capture("post_page_loading") { Page(ThreadState.Loading, short) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    // Scrolled by a real swipe up under a 48 dp status bar (point 76, Frontr's point 78): every row shows up to the
    // window's top, no band under the status bar. Beyond the picture, the swipe's frame is read: pixels of the text's
    // own colour lie above the status bar's bottom, where the soft edge left only the ground.
    // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#scrolled
    // (statusBarThenSwipe, sendInsets and swipe are ScreenshotBase's, for every page's test).
    // not ported: Frontr's longLines of comments (X's replies come as chains here, longThread below)
    @Test
    fun scrolled() = capture("post_page_scrolled", interact = { statusBarThenSwipe(); assertTextInBand() }) {
        textColour = MaterialTheme.colorScheme.onSurface
        Page(longThread, long)
    }

    // Enough replies for the page to scroll on the tablet too.
    private val longThread = ready(
        long, listOf(before), listOf(after),
        replies + (1..12).map { n ->
            listOf(reply("18500000000000001%02d".format(n), "reader$n", "Reader $n", "Watched the replay twice, the pump swap was clear from start to end.", n, 40 - n))
        }
    )

    // The colour the page's text is drawn in, read inside the theme of the picture being drawn.
    private var textColour = Color.Unspecified

    // The band from the window's top to the status bar's bottom holds pixels of the text's colour (a few steps of
    // anti-aliasing allowed), read from the root's image as the draft filmstrips read theirs (captureToImage).
    private fun assertTextInBand() {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val band = minOf(statusBarPixels(), pixels.height)
        var textPixels = 0
        for (y in 0 until band) for (x in 0 until pixels.width) {
            val c = pixels[x, y]
            if (abs(c.red - textColour.red) < 0.08f && abs(c.green - textColour.green) < 0.08f && abs(c.blue - textColour.blue) < 0.08f) textPixels++
        }
        assertTrue("text pixels above the status bar's bottom ($textPixels)", textPixels > 0)
    }

    // Point 86, the page's own states drawn as shortPost and loading above are.
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/PostPageScreenshotTest.kt#PostPageScreenshotTest
    @Test
    fun repliesMore() = capture("post_replies_more", phoneOnly = true) { Page(pagedReady, short) }

    @Test
    fun repliesMoreEdge() = captureEdge("post_replies_more") { Page(pagedReady, short) }

    @Test
    fun repliesFailed() = capture("post_replies_failed", phoneOnly = true) {
        Page(pagedReady, short, RepliesUiState(pagingFailed = true))
    }

    @Test
    fun repliesLoading() {
        compose.mainClock.autoAdvance = false
        try {
            capture("post_replies_loading", phoneOnly = true) { Page(pagedReady, short, RepliesUiState(loadingMore = true)) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    // The menu of the order is a window of its own, so the screen is captured.
    @Test
    fun repliesMenu() = capture("post_replies_menu", interact = {
        compose.onNodeWithText("Most liked").performClick()
        compose.waitForIdle()
    }, window = true, phoneOnly = true) { Page(pagedReady, short) }

    // Point 87: a muted reply folds with Show, the post opened never does although it holds the word.
    @Test
    fun replyFolded() {
        GlobalContext.get().get<MutedWordStore>().addMutedWord("live")
        GlobalContext.get().get<MutedWordStore>().addMutedWord("liftoff")
        capture("post_reply_folded", phoneOnly = true, interact = {
            compose.onAllNodesWithText("Muted word: live").assertCountEquals(1)
            compose.onAllNodesWithText("Muted word: liftoff").assertCountEquals(0)
        }) { Page(pagedReady, short) }
        compose.onNodeWithText("Show").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Muted word: live").assertCountEquals(0)
        compose.onNodeWithText("Watched it live with my class, they loved every minute.").assertExists()
    }

    // Nitter gives no order and no further page: neither the row nor the footer, the way to X instead.
    @Test
    fun nitterRepliesKeepTheWayToX() {
        capture("post_replies_nitter", phoneOnly = true, interact = {
            compose.onAllNodesWithText("Most liked").assertCountEquals(0)
            compose.onNodeWithText("See all replies on X").assertExists()
        }) { Page(ThreadState.Ready(shortReady.conversation.copy(host = "nitter.example")), short) }
    }

    @Test
    fun shortEdge() = captureEdge("post_page_short") { Page(shortReady, short) }

    @Test
    fun threadEdge() = captureEdge("post_page_thread") { Page(threadReady, long) }

    @Test
    fun noneEdge() = captureEdge("post_page_none") { Page(noneReady, noneShown) }
}
