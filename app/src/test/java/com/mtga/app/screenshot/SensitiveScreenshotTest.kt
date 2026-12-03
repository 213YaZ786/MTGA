package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Conversation
import com.mtga.app.core.model.LinkCard
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import com.mtga.app.core.model.PostStats
import com.mtga.app.core.model.QuotedPost
import com.mtga.app.data.repository.MarkCompletion
import com.mtga.app.data.repository.SensitiveChecks
import com.mtga.app.di.appModule
import com.mtga.app.feature.post.PostPage
import com.mtga.app.feature.post.SensitivePost
import com.mtga.app.feature.post.ThreadState
import com.mtga.app.ui.component.LocalSensitiveChecks
import com.mtga.app.ui.component.PostCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Test protocol: Roborazzi (https://github.com/takahirom/roborazzi) on Robolectric, as Now in Android's
// core/screenshot-testing and this app's ScreenshotBase; set up as Frontr's SpoilerScreenshotTest
// (github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SpoilerScreenshotTest.kt).
/**
 * What X's marks change on screen (requests.md point 75), drawn by the real composables over fixed data, neutral words
 * only: a card whose media wait for the mark ("Checking", the mark running, the clock held), a card whose mark could not
 * be read ("Couldn't check" with Try again), the page of a post marked sensitive, a card whose quote is of a marked post
 * ("Hidden post"), and a post's page whose media wait. Each on a phone and a tablet by day and by night, then at 200 %
 * text and on a 360 dp phone.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class SensitiveScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private fun post(id: String, text: String, hoursAgo: Int) = Post(
        id = id,
        authorHandle = "example",
        authorName = "Example Account",
        text = text,
        publishedAtMillis = FIXED_NOW - hoursAgo * 60 * 60 * 1000L,
        permalink = "https://x.com/example/status/$id",
        stats = PostStats(replies = 4, reposts = 2, likes = 31)
    )

    private val photo = MediaItem("https://example.org/a.jpg", "https://example.org/a.jpg", MediaType.PHOTO, width = 1200, height = 800)

    // From a source without the mark (Nitter, RSS): its picture and its card's picture wait.
    private val waiting = post("1850000000000000101", "The new bridge opens to walkers on Saturday morning", 2).copy(
        media = listOf(photo),
        card = LinkCard(title = "Opening day plans", description = null, destination = "example.org", imageUrl = "https://example.org/b.jpg", url = "https://example.org/b")
    )

    // A plain quote of a post marked sensitive: its place says "Hidden post", nothing of it is kept.
    private val quoting = post("1850000000000000102", "Not what I expected to read this morning", 3).copy(
        kind = PostKind.QUOTE,
        sensitive = false,
        quoted = QuotedPost(handle = "", name = "", text = "", permalink = "", sensitive = true)
    )

    // A quote without its mark yet: its text shows, its media wait.
    private val quotingWaiting = post("1850000000000000103", "Worth a look before the weekend", 4).copy(
        kind = PostKind.QUOTE,
        sensitive = false,
        quoted = QuotedPost(handle = "other", name = "Other Account", text = "The market moves to the square from next week", permalink = "https://x.com/other/status/1850000000000000104", media = listOf(photo))
    )

    /** A mark that never answers: the cards stay on "Checking". */
    private val pending = SensitiveChecks(ask = { kotlinx.coroutines.awaitCancellation() }, scope = CoroutineScope(Dispatchers.Unconfined))

    /** A mark whose answer fails at once: the cards say "Couldn't check" with Try again. */
    private val failing = SensitiveChecks(ask = { MarkCompletion.Answer.Unavailable }, scope = CoroutineScope(Dispatchers.Unconfined))

    @Composable
    private fun Cards(checks: SensitiveChecks?, vararg posts: Post) {
        CompositionLocalProvider(LocalSensitiveChecks provides checks) {
            Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                posts.forEach { PostCard(post = it, onClick = {}, onOpenLink = {}, onDownload = {}) }
            }
        }
    }

    @Composable
    private fun WaitingPage() {
        CompositionLocalProvider(LocalSensitiveChecks provides pending) {
            PostPage(
                listState = rememberLazyListState(),
                post = waiting,
                thread = ThreadState.Ready(Conversation(emptyList(), waiting, emptyList(), emptyList(), host = "api.fxtwitter.com")),
                onOpenProfile = {},
                onOpenHashtag = {},
                onOpenPost = {},
                onRetry = {},
                onVerify = {},
                shareLink = waiting.permalink
            )
        }
    }

    /** The running mark never idles: the test clock is held, as PostPageScreenshotTest's loading picture holds it. */
    private fun held(block: () -> Unit) {
        compose.mainClock.autoAdvance = false
        try {
            block()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun checking() = held { capture("sensitive_card_checking") { Cards(pending, waiting, quotingWaiting) } }

    @Test
    fun checkingEdge() = held { captureEdge("sensitive_card_checking") { Cards(pending, waiting, quotingWaiting) } }

    @Test
    fun failed() = capture("sensitive_card_failed") { Cards(failing, waiting) }

    @Test
    fun failedEdge() = captureEdge("sensitive_card_failed") { Cards(failing, waiting) }

    @Test
    fun hiddenQuote() = capture("sensitive_hidden_quote") { Cards(null, quoting) }

    @Test
    fun hiddenQuoteEdge() = captureEdge("sensitive_hidden_quote") { Cards(null, quoting) }

    @Test
    fun page() = capture("sensitive_post_page") { SensitivePost(Modifier.fillMaxSize()) }

    @Test
    fun pageEdge() = captureEdge("sensitive_post_page") { SensitivePost(Modifier.fillMaxSize()) }

    @Test
    fun waitingPage() = held { capture("sensitive_page_checking") { WaitingPage() } }

    @Test
    fun waitingPageEdge() = held { captureEdge("sensitive_page_checking") { WaitingPage() } }
}
