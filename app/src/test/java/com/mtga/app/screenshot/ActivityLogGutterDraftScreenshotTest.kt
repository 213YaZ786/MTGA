package com.mtga.app.screenshot

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.di.appModule
import com.mtga.app.feature.debug.DebugLogScreen
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.BarTitle
import com.mtga.app.ui.component.FloatingTopBar
import com.mtga.app.ui.component.GlassSearchField
import com.mtga.app.ui.icon.MtgaIcons
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.compose.koinInject
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * requests.md point 63: one 16 dp gutter for every pane of a screen. The Activity log is the real DebugLogScreen (since
 * point 74 its bare title pinned, the Copy all, Save to Downloads and Clear row and the entries on PageGutter, set once on
 * the list's contentPadding) with fixed entries recorded in the app's RequestLog; Search's top stays a draft of its capsule
 * "Search" with its field pane under it on the same gutter (the real SearchScreen needs its view model).
 * Pictures: activity_log_gutter_draft, search_gutter_draft (phone and tablet, light and dark), with _edge_font200 and
 * _edge_narrow.
 * Ported from DebugLogScreen:
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/debug/DebugLogScreen.kt#DebugLogScreen
 * not ported: SearchScreen's results and view model (a draft)
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class ActivityLogGutterDraftScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    // The bar's height is measured after the first frame: frames are given before the picture.
    private fun settle() {
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    private val entries = listOf(
        RequestLog.Entry(
            FIXED_NOW - 95_000, RequestLog.Kind.PAGE, "https://x.com/NASA",
            httpStatus = 200, bodyBytes = 412_880, durationMillis = 2_140, outcome = "ok", detail = "20 posts read"
        ),
        RequestLog.Entry(
            FIXED_NOW - 62_000, RequestLog.Kind.PROFILE, "https://api.fxtwitter.com/2/profile/NASA/statuses",
            httpStatus = 200, bodyBytes = 388_015, durationMillis = 1_870, outcome = "ok", detail = "profile read"
        ),
        RequestLog.Entry(
            FIXED_NOW - 12_000, RequestLog.Kind.RSS, "https://nitter.example.net/BBCWorld/rss",
            httpStatus = 429, durationMillis = 310, outcome = "failed", detail = "the server asked to slow down"
        )
    )

    @Test
    fun gutter() = capture("activity_log_gutter_draft", interact = ::settle) { DebugLog() }

    @Test
    fun gutterEdge() = captureEdge("activity_log_gutter_draft", interact = ::settle) { DebugLog() }

    @Test
    fun search() = capture("search_gutter_draft", interact = ::settle) { SearchTop() }

    @Test
    fun searchEdge() = captureEdge("search_gutter_draft", interact = ::settle) { SearchTop() }

    // The one side gutter of the screen: the capsule's own, FloatingTopBar's 16 dp.
    private val gutter = 16.dp

    @Composable
    private fun BackBox() {
        Box(Modifier.size(48.dp).clickable(onClick = {}), contentAlignment = Alignment.Center) {
            Icon(MtgaIcons.ArrowBack, contentDescription = "Back")
        }
    }

    @Composable
    private fun DebugLog() {
        val log: RequestLog = koinInject()
        remember { entries.forEach(log::record) }
        DebugLogScreen(onBack = {})
    }

    // Search's top as a capsule, the field pane under it on the same gutter.
    @Composable
    private fun SearchTop() {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            FloatingTopBar(title = { BarTitle("Search") }, navigationIcon = { BackBox() })
            GlassSearchField(
                value = "",
                onValueChange = {},
                placeholder = "Search 1,204 saved posts",
                onCard = false,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().padding(horizontal = LocalReadableInset.current + gutter)
            )
        }
    }
}
