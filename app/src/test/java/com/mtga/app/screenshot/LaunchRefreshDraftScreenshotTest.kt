package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.feature.settings.RefreshDialog
import com.mtga.app.feature.settings.SettingsIcons
import com.mtga.app.ui.component.SettingsActionTile
import com.mtga.app.ui.component.SettingsSectionTitle
import com.mtga.app.ui.component.SettingsSwitchTile
import com.mtga.app.ui.component.SettingsTileGrid
import com.mtga.app.ui.component.SyncFrequency
import com.mtga.app.ui.icon.MtgaIcons
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The setting "Refresh at launch" as a tile of Settings' Reading section, the same TileFace and size as Start on, X links
 * and Share as Nitter, its value the tile's state ("1 h", "Every launch", "Never"). A tap opens the app's own dialog,
 * SettingsScreen.kt's RefreshDialog (requests.md point 71: the real composable, no copy), holding the GlassSlider with
 * nine stops of the reader kit's SyncFrequency.
 * Pictures: launch_refresh_draft_tile (the section at the default 1 h), launch_refresh_draft_dialog_1h and
 * launch_refresh_draft_dialog_never (the dialog over the section), and the tile at 200 % text and on a 360 dp phone.
 * As Frontr's dialogs drawn by the app's own composables:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/DialogLinesScreenshotTest.kt#DialogLinesScreenshotTest
 * not ported: DialogLinesScreenshotTest's onPhone, drawn and shot (ScreenshotBase's capture draws these on every size)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class LaunchRefreshDraftScreenshotTest : ScreenshotBase() {

    // The Reading section's tiles, as SettingsScreen builds them (fixed values), the new one among them.
    private fun tiles(stop: SyncFrequency) = listOf(
        SettingsActionTile(
            id = "startTab", name = "Start on", title = "Start on", icon = MtgaIcons.Home,
            value = "Home", summary = "Home"
        ),
        SettingsActionTile(
            id = "refreshLaunch", name = "Refresh at launch", title = "Refresh at launch", icon = SettingsIcons.Timer,
            value = stop.tile, summary = stop.line
        ),
        SettingsActionTile(
            id = "xLinks", name = "X links", title = "Open X links in MTGA", icon = SettingsIcons.Link,
            value = "Off", summary = "Turn on Open supported links"
        ),
        SettingsSwitchTile(
            id = "nitter", name = "Share as Nitter", title = "Share links as Nitter", icon = MtgaIcons.Share,
            summary = "Links that open without X",
            checked = false, onChange = {}
        )
    )

    @Test
    fun tile() = capture("launch_refresh_draft_tile") { Reading(SyncFrequency.EVERY_1_HOURS, open = false) }

    @Test
    fun dialogOneHour() = capture("launch_refresh_draft_dialog_1h", window = true) { Reading(SyncFrequency.EVERY_1_HOURS, open = true) }

    @Test
    fun dialogNever() = capture("launch_refresh_draft_dialog_never", window = true) { Reading(SyncFrequency.NEVER, open = true) }

    @Test
    fun edge() = captureEdge("launch_refresh_draft_tile") { Reading(SyncFrequency.EVERY_1_HOURS, open = false) }

    // The Reading section, and over it the dialog a tap on the tile opens: SettingsScreen's own RefreshDialog.
    @Composable
    private fun Reading(stop: SyncFrequency, open: Boolean) {
        Column(Modifier.fillMaxWidth().statusBarsPadding()) {
            SettingsSectionTitle("Reading")
            SettingsTileGrid(tiles(stop))
        }
        if (open) RefreshDialog(selected = stop, onPick = {}, onDismiss = {})
    }
}
