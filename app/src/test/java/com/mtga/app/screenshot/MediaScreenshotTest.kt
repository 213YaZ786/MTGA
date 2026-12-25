package com.mtga.app.screenshot

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ColorImage
import coil3.annotation.ExperimentalCoilApi
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.di.appModule
import com.mtga.app.feature.feed.FeedScreen
import com.mtga.app.feature.media.MediaViewer
import com.mtga.app.ui.component.LocalLeftHanded
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Points 93, 94 and 96: the viewer with its description, over a white picture, folded and whole; an account's page with
 * its Search action and its Media grid. The real MediaViewer and FeedScreen, the page's posts read from the disk and its
 * sources answered by an OkHttp interceptor, as
 * https://github.com/213YaZ786/MTGA/blob/main/app/src/test/java/com/mtga/app/screenshot/ScrolledPagesScreenshotTest.kt#startKoinOnce
 * Every picture is a flat colour, Coil's own way of drawing a preview without the network:
 * https://coil-kt.github.io/coil/compose/#previews
 */
@OptIn(ExperimentalCoilApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class MediaScreenshotTest : ScreenshotBase() {

    private val noAnswer = module {
        single<HttpClient> {
            HttpClient(OkHttp) {
                expectSuccess = false
                engine {
                    addInterceptor { chain ->
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                            .body("".toResponseBody("application/json".toMediaType())).build()
                    }
                }
            }
        }
    }

    @Before
    fun startKoinOnce() {
        RuntimeEnvironment.getApplication().filesDir.listFiles()?.forEach { it.deleteRecursively() }
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule, noAnswer)
        }
        val koin = GlobalContext.get()
        koin.get<SettingsStore>().update { it.copy(useXcomDirect = false, useNitter = false, olderFromArchives = false, useDuckDuckGo = false) }
        runBlocking {
            koin.get<FeedCache>().write(Feed("NASA", "NASA", posts, "api.fxtwitter.com", FIXED_NOW))
            koin.get<FeedCache>().write(Feed("esa", "ESA", listOf(posts.first().copy(id = "9", authorHandle = "esa", media = emptyList())), "api.fxtwitter.com", FIXED_NOW))
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private fun photo(n: Int) = MediaItem("https://pbs.twimg.com/$n", "https://pbs.twimg.com/$n?name=orig", MediaType.PHOTO)
    private val film = MediaItem("https://pbs.twimg.com/still", "https://video.twimg.com/film.mp4", MediaType.VIDEO, durationLabel = "1:24")
    private val gif = MediaItem("https://pbs.twimg.com/gif", "https://video.twimg.com/gif.mp4", MediaType.GIF)

    private val posts = listOf(
        listOf(photo(1), photo(2)), listOf(film), listOf(photo(3)), listOf(gif), listOf(photo(4), photo(5), photo(6))
    ).mapIndexed { n, media ->
        Post(
            id = "185000000000000010$n", authorHandle = "NASA", authorName = "NASA", text = "The rover's day $n in pictures.",
            publishedAtMillis = FIXED_NOW - (n + 1) * 60L * 60_000, permalink = "https://x.com/NASA/status/185000000000000010$n",
            media = media, stats = PostStats(replies = 2, reposts = 5, likes = 40), sensitive = false
        )
    } + Post(
        id = "1850000000000000109", authorHandle = "NASA", authorName = "NASA", text = "Hidden", publishedAtMillis = FIXED_NOW - 9 * 60L * 60_000,
        permalink = "https://x.com/NASA/status/1850000000000000109", media = listOf(photo(9)), sensitive = true
    )

    @Composable
    private fun Coloured(colour: Color, body: @Composable () -> Unit) =
        CompositionLocalProvider(LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { ColorImage(colour.toArgb()) }, content = body)

    @Composable
    private fun Page(handle: String = "NASA") = Coloured(Color.Gray) {
        FeedScreen(handle = handle, onBack = {}, onOpenDiagnostics = {}, onOpenPost = {}, onOpenProfile = {})
    }

    private fun waitFor(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) { compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun openMedia() {
        waitFor("Media")
        compose.onNodeWithText("Media").performClick()
        compose.waitForIdle()
    }

    @Test
    fun grid() = capture("account_media", interact = {
        openMedia()
        // A film says its length, a GIF its kind, and the post marked sensitive has no cell.
        compose.onNodeWithText("1:24", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("GIF", useUnmergedTree = true).assertExists()
        assertEquals(6, compose.onAllNodesWithContentDescription("Photo").fetchSemanticsNodes().size)
    }) { Page() }

    @Test
    fun gridEdge() = captureEdge("account_media", interact = ::openMedia) { Page() }

    @Test
    fun gridEmpty() = capture("account_media_empty", phoneOnly = true, interact = {
        openMedia()
        waitFor("No media yet")
    }) { Page("esa") }

    // A tap opens the viewer on that media, which leads to its post.
    @Test
    fun aCellOpensTheViewer() {
        capture("account_media_viewer", window = true, phoneOnly = true, interact = {
            openMedia()
            compose.onAllNodesWithContentDescription("Photo")[1].performClick()
            compose.waitForIdle()
            compose.onNodeWithText("2 / 2").assertExists()
            compose.onNodeWithContentDescription("Open post").assertExists()
        }) { Page() }
    }

    // Search sits beside Follow, on the thumb's side when left-handed as the page's other actions.
    @Test
    fun searchSwapsWithTheHand() {
        listOf(false, true).forEach { left ->
            capture("account_search_action" + if (left) "_left" else "", phoneOnly = true, interact = {
                waitFor("Follow")
                val search = compose.onNodeWithContentDescription("Search").fetchSemanticsNode().boundsInRoot.left
                val follow = compose.onAllNodesWithText("Follow").onFirst().fetchSemanticsNode().boundsInRoot.left
                assertEquals(left, follow < search)
            }) { CompositionLocalProvider(LocalLeftHanded provides left) { Page() } }
        }
    }

    private val altText = "A white rocket on its pad under a clear sky, the access arms folded back along the red tower. " +
        "Steam drifts from the base of the first stage. In front, a row of floodlights, a water tank and the empty road the crew " +
        "took an hour before. Far behind, the sea and two ships that keep the area closed until the launch is over."

    @Composable
    private fun Viewer(text: String?) = Coloured(Color.White) {
        MediaViewer(postId = "1", media = listOf(photo(1).copy(altText = text), photo(2)), startIndex = 0, onDownload = {}, onDismiss = {})
    }

    @Test
    fun viewer() = capture("viewer_description", window = true, phoneOnly = true, interact = {
        listOf("Close", "Share", "Save to Downloads").forEach { compose.onNodeWithContentDescription(it).assertExists() }
        compose.onNodeWithText(altText).assertExists()
    }) { Viewer(altText) }

    @Test
    fun viewerWhole() = capture("viewer_description_whole", window = true, phoneOnly = true, interact = {
        compose.onNodeWithText(altText).performClick()
        compose.waitForIdle()
        assertEquals("Show less", compose.onNode(hasText(altText)).fetchSemanticsNode().config[SemanticsActions.OnClick].label)
    }) { Viewer(altText) }

    @Test
    fun viewerEdge() = captureEdge("viewer_description", window = true) { Viewer(altText) }

    @Test
    fun viewerWholeEdge() = captureEdge("viewer_description_whole", window = true, interact = {
        compose.onNodeWithText(altText).performClick()
        compose.waitForIdle()
    }) { Viewer(altText) }

    // The words leave and come back with the buttons, a tap on them folds, and few words take no tap.
    @Test
    fun wordsLeaveWithTheControls() = capture("viewer_description_short", window = true, phoneOnly = true, interact = {
        compose.onAllNodes(hasText("A white rocket")).assertCountEquals(1)
        assertTrue(SemanticsActions.OnClick !in compose.onNode(hasText("A white rocket")).fetchSemanticsNode().config || compose.onNode(hasText("A white rocket")).fetchSemanticsNode().config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled))
        compose.onNode(hasContentDescription("Close")).assertExists()
    }) { Viewer("A white rocket") }
}
