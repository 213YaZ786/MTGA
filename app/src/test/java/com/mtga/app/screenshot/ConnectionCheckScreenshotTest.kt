package com.mtga.app.screenshot

import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.common.AppError
import com.mtga.app.data.instances.InstanceHealth
import com.mtga.app.data.instances.InstancePool
import com.mtga.app.data.instances.NitterInstance
import com.mtga.app.feature.diagnostics.DiagnosticsContent
import com.mtga.app.feature.diagnostics.DiagnosticsUiState
import com.mtga.app.feature.diagnostics.InstanceRow
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The real Connection check (requests.md point 74): DiagnosticsContent, the stateless part DiagnosticsScreen calls,
 * with its bare title pinned, no bar and no arrow, Check again and Add a server as the first row. At rest (servers not
 * checked yet, the list read two hours ago) and with results (one working, one slow, one asked to slow down, one
 * down, one turned off, one added by hand). Pictures connection_check_rest and connection_check_results, each on a
 * phone and a tablet by day and by night, then _edge_font200 and _edge_narrow. Neither probes, so the ring stays away
 * and the page idles.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SearchScreenshotTest.kt#SearchScreenshotTest
 * as MTGA's SearchScreenshotTest
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class ConnectionCheckScreenshotTest : ScreenshotBase() {

    // The title's height is measured after the first frame: frames are given before the picture.
    private fun settle() {
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    private fun server(id: String, enabled: Boolean = true, builtIn: Boolean = true, listedWorking: Boolean? = true) =
        NitterInstance(
            id = id, label = id, baseUrl = "https://$id", enabled = enabled, builtIn = builtIn,
            listedWorking = if (builtIn) listedWorking else null
        )

    private val servers = listOf(
        server("nitter.example.net"),
        server("nitter.privacyredirect.example"),
        server("xcancel.example.com"),
        server("nitter.down.example.org", listedWorking = false),
        server("nitter.off.example", enabled = false),
        server("my-own-nitter.example.com", builtIn = false)
    )

    private val listRead = InstancePool.ListStatus(updatedAtMillis = FIXED_NOW - 2 * 60 * 60 * 1000L)

    private val rest = DiagnosticsUiState(rows = servers.map { InstanceRow(it, null) })

    private val checked = FIXED_NOW - 60_000L
    private val results = DiagnosticsUiState(
        rows = listOf(
            InstanceRow(servers[0], InstanceHealth(servers[0].id, lastCheckedAt = checked, lastSuccessAt = checked, latencyMillis = 420, deliveredAt = checked)),
            InstanceRow(servers[1], InstanceHealth(servers[1].id, lastCheckedAt = checked, lastSuccessAt = checked, latencyMillis = 3_900)),
            InstanceRow(servers[2], InstanceHealth(servers[2].id, lastCheckedAt = checked, lastError = AppError.RateLimited(servers[2].host, null), consecutiveFailures = 1)),
            InstanceRow(servers[3], InstanceHealth(servers[3].id, lastCheckedAt = checked, lastError = AppError.Timeout(servers[3].host, 10_000), consecutiveFailures = 5)),
            InstanceRow(servers[4], null),
            InstanceRow(servers[5], InstanceHealth(servers[5].id, lastCheckedAt = checked, lastSuccessAt = checked, latencyMillis = 610))
        ),
        probeStartedAt = checked - 5_000L
    )

    @Composable
    private fun Page(state: DiagnosticsUiState) {
        DiagnosticsContent(
            state = state,
            listStatus = listRead,
            onRefresh = {},
            onAdd = {},
            onUpdateList = {},
            onToggle = { _, _ -> },
            onMove = { _, _ -> },
            onRemove = {},
            onCopyReport = {},
            onResetFromList = {}
        )
    }

    @Test
    fun atRest() = capture("connection_check_rest", interact = ::settle) { Page(rest) }

    @Test
    fun atRestEdge() = captureEdge("connection_check_rest", interact = ::settle) { Page(rest) }

    @Test
    fun withResults() = capture("connection_check_results", interact = ::settle) { Page(results) }

    @Test
    fun withResultsEdge() = captureEdge("connection_check_results", interact = ::settle) { Page(results) }
}
