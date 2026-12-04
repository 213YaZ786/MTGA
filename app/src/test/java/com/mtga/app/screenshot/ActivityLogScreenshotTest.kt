package com.mtga.app.screenshot

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.di.appModule
import com.mtga.app.feature.debug.DebugLogScreen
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
 * The real Activity log (requests.md point 74): DebugLogScreen with its bare title pinned, no bar and no arrow, its
 * Copy all, Save to Downloads and Clear as the first row, then the entries recorded in the app's RequestLog; and the
 * log with nothing recorded. Pictures activity_log_entries and activity_log_empty, each on a phone and a tablet by day
 * and by night, then _edge_font200 and _edge_narrow. Koin is started with the app's module, as the screen asks it
 * for the log and the exporter.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SearchScreenshotTest.kt#SearchScreenshotTest
 * as MTGA's SearchScreenshotTest
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class ActivityLogScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    // The title's height is measured after the first frame: frames are given before the picture.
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

    // The log is the app's own singleton: each picture records the entries once, after the log is emptied.
    @Composable
    private fun Log(recorded: List<RequestLog.Entry>) {
        val log: RequestLog = koinInject()
        remember {
            log.clear()
            recorded.forEach(log::record)
        }
        DebugLogScreen(onBack = {})
    }

    @Test
    fun withEntries() = capture("activity_log_entries", interact = ::settle) { Log(entries) }

    @Test
    fun withEntriesEdge() = captureEdge("activity_log_entries", interact = ::settle) { Log(entries) }

    // Point 78: a long log, drawn once scrolled by a swipe under a 48 dp status bar (ScreenshotBase's
    // statusBarThenSwipe, after the post page's `scrolled`).
    // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#scrolled
    private val manyEntries = entries + (1..20).map { n ->
        RequestLog.Entry(
            FIXED_NOW - 11_000 + n * 500L, RequestLog.Kind.PROFILE, "https://api.fxtwitter.com/2/profile/reader$n/statuses",
            httpStatus = 200, bodyBytes = 2_000 + n, durationMillis = 200L + n, outcome = "ok", detail = "profile read"
        )
    }

    @Test
    fun scrolled() = capture("activity_log_scrolled", interact = {
        settle()
        statusBarThenSwipe()
    }, phoneOnly = true) { Log(manyEntries) }

    @Test
    fun empty() = capture("activity_log_empty", interact = ::settle) { Log(emptyList()) }

    @Test
    fun emptyEdge() = captureEdge("activity_log_empty", interact = ::settle) { Log(emptyList()) }
}
