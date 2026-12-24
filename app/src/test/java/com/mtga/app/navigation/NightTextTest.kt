package com.mtga.app.navigation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mtga.app.MainActivity
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.core.update.UpdateMode
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.settings.ThemeMode
import com.mtga.app.di.appModule
import com.mtga.app.ui.component.SyncFrequency
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertTrue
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
 * Point 83: a text reaching the page with no colour anywhere above it resolves to LocalContentColor's own default,
 * Color.Black, unreadable by night. The tests hid it while their frames gave the content colour themselves. This runs
 * MainActivity itself with the theme set to dark, walks every place reachable by taps and fails on any text whose
 * drawn colour is Color.Black, read through GetTextLayoutResult. Ported from
 * https://raw.githubusercontent.com/213YaZ786/LinkedOut/main/app/src/test/java/com/linkedout/app/navigation/NightTextTest.kt#NightTextTest
 * MTGA's tabs and Settings sections stand for LinkedOut's (no Jobs tab), its posts' ids, links and source for
 * LinkedIn's, and the guide is also walked from About's tile, so both glass states see it.
 * Added to LinkedOut's: the window in touch mode, and a page that does not open fails the walk.
 * Three cases: glass on, glass off, and the guide's tiles (welcomeSeen false, nobody followed).
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class NightTextTest {

    @get:Rule val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private val failures = mutableListOf<String>()
    private val seen = mutableSetOf<String>()
    private val routes = mutableSetOf<String>()
    private var glassCase = true

    @After
    fun stop() {
        compose.mainClock.autoAdvance = true
        scenario?.close()
        stopKoin()
    }

    @Test
    fun `no text is drawn black by night, glass on`() = walk(glass = true)

    @Test
    fun `no text is drawn black by night, glass off`() = walk(glass = false)

    @Test
    fun `no text of the guide is drawn black by night`() {
        launch(glass = true, welcomeSeen = false, followed = false)
        waitUntil("the guide") { onScreen(hasText("Start")) || onScreen(hasContentDescription("Start")) }
        shown("guide", hasContentDescription("Start"))
        report()
    }

    private fun walk(glass: Boolean) {
        launch(glass, welcomeSeen = true, followed = true)
        waitUntil("Home's posts") { onScreen(hasText("Post p00")) }
        shown("Home", hasText("Post p00"))

        // The post page and the profile, opened from Home's card.
        tap(hasText("Post p00"))
        settle(1_500)
        opened("post page", hasContentDescription("Copy link"))
        back()
        tap(hasText("Member 00"))
        settle(1_500)
        opened("member00's profile", hasContentDescription("Profile picture"))
        back()

        // Search, from Home's field.
        tap(hasText("Search"))
        settle(1_500)
        opened("Search", hasText("Search"))
        back()

        tapTab("Accounts")
        shown("Accounts", hasContentDescription("Paste a link or a handle"))
        tap(hasText("All"), index = 1)
        settle(500)
        shown("Accounts' folder menu", hasText("Manage folders"))
        tap(hasText("Manage folders"))
        settle(1_500)
        opened("Folders", hasText("Folders"))
        back()

        tapTab("Settings")
        shown("Settings", hasText("Appearance"))
        // Every section of Settings with one of its tiles, opened from its row, then the pages its tiles reach.
        listOf(
            "Appearance" to "Pure black", "Media" to "Autoplay", "Sources" to "FxTwitter", "Reading" to "Keep my place",
            "Background updates" to "New posts", "Storage" to "Keep posts", "Accounts file" to "Export",
            "Support" to "Activity log", "About" to "Source code"
        ).forEach { (section, sectionTile) ->
            tap(hasText(section))
            settle(1_000)
            check(onScreen(hasStateDescription("Expanded") and hasAnyDescendant(hasText(section))) && onScreen(hasText(sectionTile))) {
                "Settings, $section did not open, on screen: " + shownTexts()
            }
            collect("Settings, $section")
            listOf(
                "Saved media" to "Saved media",
                "Connection check" to "Connection",
                "Activity log" to "Activity log",
                "Guide" to "guide from About"
            ).filter { onScreen(hasText(it.first)) }.forEach { (tile, route) ->
                tap(hasText(tile))
                settle(1_500)
                // The guide opens over the tabs, the other three are pages of their own.
                if (route == "guide from About") shown(route, hasContentDescription("Done")) else opened(route, hasText(tile))
                back()
            }
            // Back to the sections when the section opened a page of its own.
            if (!onScreen(hasText("Appearance"))) back()
        }
        assertTrue(
            "pages reached: $routes",
            routes.containsAll(listOf("Saved media", "Connection", "Activity log", "guide from About"))
        )
        report()
    }

    // A page of its own took the screen: the dock left with the tabs and the page's own [sign] is there, as
    // FrontrBackTest reads it.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/navigation/FrontrBackTest.kt
    private fun opened(route: String, sign: SemanticsMatcher) {
        check(!onScreen(dockTab)) { "$route did not open, on screen: " + shownTexts() }
        shown(route, sign)
    }

    // The [sign] of [route] is displayed: the tabs share one pager, so one out of sight still has its nodes.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-test/src/commonMain/kotlin/androidx/compose/ui/test/Assertions.kt#isDisplayed
    // not ported: isDisplayed (platform: called from Compose's test library itself)
    private fun shown(route: String, sign: SemanticsMatcher) {
        val nodes = compose.onAllNodes(sign, useUnmergedTree = true)
        check(nodes.fetchSemanticsNodes().indices.any { nodes[it].isDisplayed() }) {
            "$route did not open, on screen: " + shownTexts()
        }
        collect(route)
    }

    private fun launch(glass: Boolean, welcomeSeen: Boolean, followed: Boolean) {
        glassCase = glass
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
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
                                .body("".toResponseBody("text/html".toMediaType()))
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
            it.copy(
                welcomeSeen = welcomeSeen, launchRefresh = SyncFrequency.NEVER, updates = UpdateMode.OFF,
                themeMode = ThemeMode.DARK, glass = glass
            )
        }
        if (followed) {
            val accounts = koin.get<AccountStore>()
            repeat(3) { accounts.add("member%02d".format(it)) }
            val now = System.currentTimeMillis()
            val posts = List(5) { i ->
                Post(
                    id = "18500000000000002%02d".format(i), authorHandle = "member00", authorName = "Member 00",
                    text = "Post p%02d".format(i),
                    publishedAtMillis = now - (i + 1) * 60_000L,
                    permalink = "https://x.com/member00/status/18500000000000002%02d".format(i)
                )
            }
            runBlocking { koin.get<FeedCache>().write(Feed("member00", "Member 00", posts, "api.fxtwitter.com", now)) }
        }
        // A phone under a finger is in touch mode. Robolectric's window starts out of it, where Android gives the first
        // focusable the focus, and a focus taken on another tab moves the pager off Home.
        // https://github.com/robolectric/robolectric/blob/master/shadows/framework/src/main/java/org/robolectric/shadows/ShadowWindowManagerGlobal.java#setInTouchMode
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.mainClock.autoAdvance = false
        if (followed) waitUntil("Home's dock") { onScreen(dockTab) }
    }

    // Every text of the screen drawn in Color.Black, named with its route and the glass state.
    private fun collect(route: String) {
        val nodes = compose.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true
        ).fetchSemanticsNodes()
        assertTrue("$route (glass $glassCase) drew no text", nodes.isNotEmpty())
        routes += route
        nodes.forEach { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
            val result = results.firstOrNull() ?: return@forEach
            val text = result.layoutInput.text.text
            if (text.isNotBlank() && result.layoutInput.style.color == Color.Black) {
                val line = "\"$text\" on $route, glass $glassCase"
                if (seen.add(line)) failures += line
            }
        }
    }

    private fun report() {
        assertTrue("texts drawn black by night:\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    private val dockTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun tapTab(label: String) {
        compose.onNode(dockTab and hasAnyDescendant(hasContentDescription(label)), useUnmergedTree = true).performClick()
        settle(1_500)
    }

    // A tap on the [index]th node matching (the tabs share one pager, so Home's pill comes before Accounts'), scrolled
    // into view when its page scrolls; a missing one fails the walk.
    private fun tap(matcher: SemanticsMatcher, index: Int = 0) {
        check(compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().size > index) {
            "nothing to tap for ${matcher.description}, on screen: " + shownTexts()
        }
        val node = compose.onAllNodes(matcher, useUnmergedTree = true)[index]
        try { node.performScrollTo() } catch (_: AssertionError) { }
        node.performClick()
    }

    // The texts on screen, read from SemanticsProperties.Text as the test framework's own printToString lists them.
    private fun shownTexts(): String = compose.onAllNodes(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true
    ).fetchSemanticsNodes().joinToString(" | ") { it.config[SemanticsProperties.Text].joinToString("") { t -> t.text } }

    private fun back() {
        scenario?.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        settle(1_000)
    }

    private fun onScreen(matcher: SemanticsMatcher): Boolean =
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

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
        const val STEP_MILLIS = 50L
        const val READ_TIMEOUT = 30_000L
    }
}
