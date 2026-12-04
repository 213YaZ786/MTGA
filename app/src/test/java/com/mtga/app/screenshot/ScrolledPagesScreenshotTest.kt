package com.mtga.app.screenshot

import androidx.compose.ui.test.hasText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.di.appModule
import com.mtga.app.feature.feed.FeedScreen
import com.mtga.app.feature.timeline.TimelineScreen
import com.mtga.app.ui.component.SyncFrequency
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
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
 * Point 78: Home and a profile's page as the app draws them (TimelineScreen and FeedScreen with their own view models
 * from the app's Koin module), each drawn once scrolled by a swipe under a 48 dp status bar, phone by day and by night.
 * Fifteen posts of each account are stored first; Home reads them from the disk (the launch's refresh off), the
 * profile reads them and asks FxTwitter, the only source left on, whose answer the app's own HttpClient gets from an
 * OkHttp interceptor as SensitivePostsTest answers it: no request leaves the test. The scroll as the post page's
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#scrolled
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class ScrolledPagesScreenshotTest : ScreenshotBase() {

    // FxTwitter's timeline of an account: fifteen statuses, no media, marked not sensitive; anything else a 404.
    private val answers = module {
        single<HttpClient> {
            HttpClient(OkHttp) {
                expectSuccess = false
                engine {
                    addInterceptor { chain ->
                        val path = chain.request().url.encodedPath
                        val handle = path.removePrefix("/2/profile/").substringBefore('/')
                        val (code, body) = when {
                            path.endsWith("/statuses") && chain.request().url.queryParameter("cursor") == null ->
                                200 to """{"code":200,"results":[${(1..POSTS).joinToString(",") { status(handle, it) }}],"cursor":{"bottom":null}}"""
                            else -> 404 to ""
                        }
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message(if (code == 200) "OK" else "Not Found")
                            .body(body.toResponseBody("application/json".toMediaType()))
                            .build()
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
            modules(appModule, answers)
        }
        val koin = GlobalContext.get()
        // FxTwitter alone: the other sources would ask hosts the test does not answer. Home opens at its top for each
        // picture (keepPlace off), not where the day's swipe left it.
        koin.get<SettingsStore>().update {
            it.copy(
                useXcomDirect = false, useNitter = false, olderFromArchives = false, useDuckDuckGo = false,
                launchRefresh = SyncFrequency.NEVER, welcomeSeen = true, keepPlace = false
            )
        }
        val accounts = koin.get<AccountStore>()
        val cache = koin.get<FeedCache>()
        listOf("NASA", "aljazeera").forEach { handle ->
            accounts.add(handle)
            runBlocking { cache.write(Feed(handle, nameOf(handle), (1..POSTS).map { stored(handle, it) }, "api.fxtwitter.com", FIXED_NOW)) }
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    // The page is read, then swiped.
    private fun readThenSwipe(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        statusBarThenSwipe()
    }

    @Test
    fun home() = capture("home_scrolled", interact = { readThenSwipe("number 1.") }, phoneOnly = true) {
        TimelineScreen(onOpenDiagnostics = {}, onOpenAccounts = {}, onOpenPost = {}, onOpenSearch = {}, onOpenFolders = {}, onOpenProfile = {})
    }

    @Test
    fun profile() = capture("profile_scrolled", interact = { readThenSwipe("number 1.") }, phoneOnly = true) {
        FeedScreen(handle = "NASA", onBack = {}, onOpenDiagnostics = {}, onOpenPost = {}, onOpenProfile = {})
    }

    // [n] times 40 minutes back from FIXED_NOW, so the cards read past times, newest first.
    private fun textOf(handle: String, n: Int) =
        if (handle == "aljazeera") "تغطية مباشرة من غزة والضفة الغربية، الحلقة رقم $n." else "The crew is on its way to the station, update number $n."

    private fun stored(handle: String, n: Int) = Post(
        id = idOf(handle, n), authorHandle = handle, authorName = nameOf(handle), text = textOf(handle, n),
        publishedAtMillis = FIXED_NOW - n * 40L * 60_000, permalink = "https://x.com/$handle/status/${idOf(handle, n)}",
        stats = PostStats(replies = 2, reposts = 5, likes = 40), sensitive = false
    )

    // FxTwitter's APIStatus as SensitivePostsTest writes it, without media.
    private fun status(handle: String, n: Int) =
        """{"id":"${idOf(handle, n)}","url":"https://x.com/$handle/status/${idOf(handle, n)}","text":"${textOf(handle, n)}",""" +
            """"created_timestamp":${(FIXED_NOW - n * 40L * 60_000) / 1000},"author":{"screen_name":"$handle","name":"${nameOf(handle)}"},""" +
            """"replies":2,"retweets":5,"likes":40,"media":{"all":[]},"possibly_sensitive":false}"""

    private fun idOf(handle: String, n: Int) = ((if (handle == "NASA") 1_850_000_000_000_000_100L else 1_850_000_000_000_000_200L) + n).toString()

    private fun nameOf(handle: String) = if (handle == "aljazeera") "الجزيرة" else "NASA"

    private companion object {
        const val POSTS = 15
    }
}
