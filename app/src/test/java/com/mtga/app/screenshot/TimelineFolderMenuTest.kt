package com.mtga.app.screenshot

import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.MtgaSurface
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.Settings
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.settings.ThemeMode
import com.mtga.app.di.appModule
import com.mtga.app.feature.accounts.AccountsScreen
import com.mtga.app.feature.timeline.TimelineScreen
import com.mtga.app.navigation.ReadableScroll
import com.mtga.app.ui.component.SyncFrequency
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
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
 * The folder menus of Home and Accounts on the real TimelineScreen and AccountsScreen: with Main alone its row would
 * repeat All, so the folder rows come with the first folder the reader makes. The pages and their stores are set up as
 * ScrolledPagesScreenshotTest sets them, no picture taken; no request leaves the test.
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/ScrolledPagesScreenshotTest.kt#startKoinOnce
 * The menu is opened by its button, then its rows are looked for, as Material's own menu test does.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/androidDeviceTest/kotlin/androidx/compose/material3/MenuTest.kt#menu_canBeTriggered
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class TimelineFolderMenuTest : ScreenshotBase() {

    private val answers = module {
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
                            .body("".toResponseBody())
                            .build()
                    }
                }
            }
        }
    }

    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/ScrolledPagesScreenshotTest.kt#startKoinOnce
    @Before
    fun startKoinOnce() {
        RuntimeEnvironment.getApplication().filesDir.listFiles()?.forEach { it.deleteRecursively() }
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule, answers)
        }
        val koin = GlobalContext.get()
        koin.get<SettingsStore>().update {
            it.copy(
                useXcomDirect = false, useNitter = false, olderFromArchives = false, useDuckDuckGo = false,
                launchRefresh = SyncFrequency.NEVER, welcomeSeen = true, keepPlace = false
            )
        }
        koin.get<AccountStore>().add("NASA")
        val post = Post(
            id = "1850000000000000101", authorHandle = "NASA", authorName = "NASA", text = "The crew is on its way to the station.",
            publishedAtMillis = FIXED_NOW - 40L * 60_000, permalink = "https://x.com/NASA/status/1850000000000000101", sensitive = false
        )
        runBlocking { koin.get<FeedCache>().write(Feed("NASA", "NASA", listOf(post), "api.fxtwitter.com", FIXED_NOW)) }
    }

    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/ScrolledPagesScreenshotTest.kt#stopKoinAgain
    @After
    fun stopKoinAgain() = stopKoin()

    private fun shown(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().size

    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/androidDeviceTest/kotlin/androidx/compose/material3/MenuTest.kt#menu_canBeTriggered
    /** Home drawn, its post read, the folder switch tapped: Liked's row says the menu is open. */
    private fun openMenu() {
        compose.activity.setContent {
            MtgaSurface(Settings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                ReadableScroll {
                    TimelineScreen(onOpenDiagnostics = {}, onOpenAccounts = {}, onOpenPost = {}, onOpenSearch = {}, onOpenFolders = {}, onOpenProfile = {})
                }
            }
        }
        compose.waitUntil(timeoutMillis = 15_000) { shown("The crew is on its way to the station.") > 0 }
        assertEquals(0, shown("Liked"))
        compose.onNodeWithContentDescription("All").performClick()
        compose.waitForIdle()
        assertEquals(1, shown("Liked"))
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests of FoldersHoldTest.
    @Test
    fun `Main alone has no row under All`() {
        openMenu()
        assertEquals(0, shown("Main"))
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests of FoldersHoldTest.
    @Test
    fun `a second folder brings both rows`() {
        GlobalContext.get().get<AccountStore>().createFolder("News")
        openMenu()
        assertEquals(1, shown("Main"))
        assertEquals(1, shown("News"))
    }

    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/androidDeviceTest/kotlin/androidx/compose/material3/MenuTest.kt#menu_canBeTriggered
    /** Accounts drawn, its folder switch tapped: Manage folders says the menu is open. How many "Main" the page had before. */
    private fun openAccountsMenu(): Int {
        compose.activity.setContent {
            MtgaSurface(Settings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                ReadableScroll { AccountsScreen(onOpenFeed = {}, onOpenFolders = {}) }
            }
        }
        compose.waitUntil(timeoutMillis = 15_000) { shown("All") > 0 }
        compose.waitForIdle()
        assertEquals(0, shown("Manage folders"))
        val before = shown("Main")
        compose.onNodeWithContentDescription("All").performClick()
        compose.waitForIdle()
        assertEquals(1, shown("Manage folders"))
        return before
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests of FoldersHoldTest.
    @Test
    fun `Accounts, Main alone has no row under All`() {
        assertEquals(0, openAccountsMenu())
        assertEquals(0, shown("Main"))
    }

    // JUnit 4 (https://github.com/junit-team/junit4), as the tests of FoldersHoldTest.
    @Test
    fun `Accounts, a second folder brings both rows`() {
        GlobalContext.get().get<AccountStore>().createFolder("News")
        // The account's own chip names its folder too, as soon as there are two.
        assertEquals(1, openAccountsMenu())
        assertEquals(2, shown("Main"))
        assertEquals(1, shown("News"))
    }
}
