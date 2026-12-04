package com.mtga.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.core.update.UpdateMode
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.di.appModule
import com.mtga.app.ui.component.SyncFrequency
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Point 76 (2): a tap on the dock's tab already shown brings that tab's list to its top, as Jerboa's bottom bar does
 * (https://github.com/LemmyNet/jerboa/blob/main/app/src/main/java/com/jerboa/ui/components/home/BottomNavScreen.kt#BottomNavScreen),
 * on the real MtgaApp, for Home and for Accounts, MainTabs' counts as Frontr's
 * (https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/navigation/FrontrApp.kt#MainTabs).
 * The app is started with Koin's module, an HttpClient whose OkHttp interceptor answers every request (as
 * SensitivePostsTest), the guide seen and the launch's refresh off; the list's place is read from its
 * VerticalScrollAxisRange, 0 at the top. The clock steps as Roborazzi's RoboVideoRecording delays
 * (https://github.com/takahirom/roborazzi/blob/main/roborazzi/src/main/java/com/github/takahirom/roborazzi/RoboVideoRecording.kt#delay).
 * not ported: Jerboa's NavHost, drawer and login check.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class TabTopTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun start() {
        val context = compose.activity.applicationContext
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        // No request leaves the test; with the launch's refresh off, none is made.
        val answered = module {
            single<HttpClient> {
                HttpClient(OkHttp) {
                    expectSuccess = false
                    engine {
                        addInterceptor { chain ->
                            Response.Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(404)
                                .message("Not Found")
                                .body("".toResponseBody("text/plain".toMediaType()))
                                .build()
                        }
                    }
                }
            }
        }
        startKoin {
            androidContext(context)
            modules(appModule, answered)
        }
        val koin = GlobalContext.get()
        koin.get<SettingsStore>().update {
            it.copy(welcomeSeen = true, launchRefresh = SyncFrequency.NEVER, updates = UpdateMode.OFF)
        }
        // Forty accounts followed, forty posts stored for the first: both lists run far past one screen.
        val accounts = koin.get<AccountStore>()
        repeat(ACCOUNTS) { accounts.add("user%02d".format(it)) }
        val now = System.currentTimeMillis()
        val posts = List(POSTS) { i ->
            Post(
                id = "18500000000000002%02d".format(i),
                authorHandle = "user00", authorName = "User 00",
                text = "Post p%02d".format(i),
                publishedAtMillis = now - (i + 1) * 60_000L,
                permalink = "https://x.com/user00/status/18500000000000002%02d".format(i)
            )
        }
        runBlocking { koin.get<FeedCache>().write(Feed("user00", "User 00", posts, "api.fxtwitter.com", now)) }
        compose.setContent {
            MtgaTheme(darkTheme = false, dynamicColor = false) {
                val look = rememberGlassLook(MaterialTheme.colorScheme, false, quiet = true)
                CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                    MtgaApp()
                }
            }
        }
        compose.mainClock.autoAdvance = false
        waitUntil("Home's dock") { onScreen(dockTab) }
    }

    @After
    fun stop() {
        compose.mainClock.autoAdvance = true
        stopKoin()
    }

    @Test
    fun `Home's tab tapped while Home is shown brings its list to the top`() {
        waitUntil("Home's posts") { onScreen(hasText("Post p00")) }
        val list = listHolding(hasText("Post p00"))
        compose.onNode(list, useUnmergedTree = true).performScrollToIndex(POSTS - 5)
        settle(500)
        assertTrue("the list left its top", place(list) > 0f)

        tapTab("Home")
        settle(2_000)
        assertEquals("back at the top", 0f, place(list))
        assertTrue("Home's first post shown again", onScreen(hasText("Post p00")))
    }

    @Test
    fun `Accounts' tab tapped again brings its list to the top, the first tap only opens it`() {
        tapTab("Accounts")
        settle(1_500)
        waitUntil("the followed accounts") { onScreen(hasContentDescription("Paste a link or a handle")) }
        val list = listHolding(hasContentDescription("Paste a link or a handle"))
        assertEquals("opened at its top", 0f, place(list))
        compose.onNode(list, useUnmergedTree = true).performScrollToIndex(ACCOUNTS)
        settle(500)
        assertTrue("the list left its top", place(list) > 0f)

        tapTab("Accounts")
        settle(2_000)
        assertEquals("back at the top", 0f, place(list))
        assertTrue("still on Accounts", onScreen(hasContentDescription("Paste a link or a handle")))
    }

    private val dockTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun tapTab(label: String) {
        compose.onNode(dockTab and hasAnyDescendant(hasContentDescription(label)), useUnmergedTree = true).performClick()
    }

    // The vertical list holding [inside] now, matched afterwards by its node's id, as its rows come and go.
    private fun listHolding(inside: SemanticsMatcher): SemanticsMatcher {
        val node = compose.onNode(
            hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
                hasAnyDescendant(inside),
            useUnmergedTree = true
        ).fetchSemanticsNode()
        val id = node.id
        return SemanticsMatcher("the list $id") { it.id == id }
    }

    private fun place(list: SemanticsMatcher): Float =
        compose.onNode(list, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun onScreen(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // The Compose clock and the main looper stepped together.
    private fun settle(durationMillis: Long) {
        var remainingMillis = durationMillis
        while (remainingMillis > 0) {
            val stepMillis = minOf(STEP_MILLIS, remainingMillis)
            compose.mainClock.advanceTimeBy(stepMillis)
            ShadowLooper.idleMainLooper(stepMillis, TimeUnit.MILLISECONDS)
            compose.waitForIdle()
            remainingMillis -= stepMillis
        }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.nanoTime() + READ_TIMEOUT * 1_000_000
        while (!condition()) {
            check(System.nanoTime() < until) { "Timed out waiting for $what" }
            settle(STEP_MILLIS)
            Thread.sleep(STEP_MILLIS)
        }
        settle(500)
    }

    private companion object {
        const val ACCOUNTS = 40
        const val POSTS = 40
        const val STEP_MILLIS = 50L
        const val READ_TIMEOUT = 30_000L
    }
}
