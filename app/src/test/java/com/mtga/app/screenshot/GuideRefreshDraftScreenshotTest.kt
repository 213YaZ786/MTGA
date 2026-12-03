package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.feature.settings.RefreshDialog
import com.mtga.app.feature.settings.SettingsIcons
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.ui.component.LoadingMark
import com.mtga.app.ui.component.SetupTile
import com.mtga.app.ui.component.SetupTileGrid
import com.mtga.app.ui.component.SyncFrequency
import com.mtga.app.ui.icon.MtgaIcons
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * DRAFT for the user's yes (requests.md point 46), nothing of app/src/main changes: the welcome guide as the app draws
 * it today (WelcomeGuideDraftScreenshotTest's layout and tiles) with one more tile after Sources, "Refresh at launch",
 * the Settings tile's icon (SettingsIcons.Timer), its state the stop's tile label ("1 h"), a preset so done, not
 * required. guide_refresh_draft_dialog shows the dialog the tile opens, the app's own (SettingsScreen.kt's RefreshDialog,
 * no copy since requests.md point 71) over the guide, at 1 h.
 * The stops are Feeder's SyncFrequency (the app holds it as ui/component/LaunchRefresh.kt SyncFrequency):
 * https://github.com/spacecowboy/Feeder/blob/master/app/src/main/java/com/nononsenseapps/feeder/archmodel/SettingsStore.kt#SyncFrequency
 * not ported: SyncFrequency's stringId (plain text here), setSyncFrequency's storage and schedulePeriodicRssSync
 * (a draft keeps nothing, nothing runs in the background)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class GuideRefreshDraftScreenshotTest : ScreenshotBase() {

    private fun tile(
        id: String, name: String, icon: ImageVector, state: String, summary: String,
        done: Boolean, error: Boolean = false, onClick: () -> Unit = {}
    ) = SetupTile(
        id = id, name = name, title = name, icon = icon, state = state, summary = summary, done = done,
        required = false, error = error, onClick = onClick
    )

    private val tiles = listOf(
        // WelcomeScreen.kt's summaries, one short fact each (requests.md point 71).
        tile("media", "Save media", MtgaIcons.Download, "Images and videos", "Saved to Pictures and Movies", done = true),
        tile("source", "Sources", SettingsIcons.Dns, "4 of 5", "Where posts are read from", done = true),
        tile("refresh", "Refresh at launch", SettingsIcons.Timer, SyncFrequency.EVERY_1_HOURS.tile,
            "Feeds older than this are read again", done = true),
        tile("notify", "New posts", MtgaIcons.Bell, "Off", "Checks in the background, uses battery", done = false),
        tile("links", "X links", SettingsIcons.Link, "Off", "Open x.com links in MTGA", done = false)
    )

    @Test
    fun draft() = capture("guide_refresh_draft") { Guide(open = false) }

    @Test
    fun dialog() = capture("guide_refresh_draft_dialog", window = true) { Guide(open = true) }

    @Test
    fun edge() = captureEdge("guide_refresh_draft") { Guide(open = false) }

    @Composable
    private fun Guide(open: Boolean) {
        GuideContent(tiles)
        // The app's own dialog, SettingsScreen.kt's RefreshDialog, the one the guide's tile opens (point 71: no copy).
        if (open) RefreshDialog(selected = SyncFrequency.EVERY_1_HOURS, onPick = {}, onDismiss = {})
    }
}

/** The guide's layout as WelcomeGuideDraftScreenshotTest draws it (WhatsNewView's body). */
@Composable
private fun GuideContent(tiles: List<SetupTile>) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = maxHeight
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .widthIn(max = 720.dp).fillMaxWidth().heightIn(min = screen)
                    .windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 8.dp)
            ) {
                LoadingMark(size = 160.dp)
                Spacer(Modifier.height(16.dp))
                Text(
                    "X reader",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(24.dp))
                SetupTileGrid(tiles)
                Spacer(Modifier.height(88.dp))
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
            BoldButton(filled = true, onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("Start") }
            Spacer(Modifier.height(16.dp))
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}
