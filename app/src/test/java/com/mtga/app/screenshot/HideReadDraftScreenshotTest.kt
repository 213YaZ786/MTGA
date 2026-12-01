package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.feature.timeline.AllReadState
import com.mtga.app.feature.timeline.HideReadGroup
import com.mtga.app.ui.component.DropdownMenuGroup
import com.mtga.app.ui.component.FeedBanner
import com.mtga.app.ui.component.MenuPill
import com.mtga.app.ui.component.SelectableDropdownMenuItem
import com.mtga.app.ui.icon.MtgaIcons
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * DRAFT for the user's yes (requests.md point 56), nothing of app/src/main changes: "Hide read" in Home's feed menu.
 * hide_read_menu_now is today's menu as TimelineScreen.kt builds it (All with its count and the folders, then Liked and
 * Archived); hide_read_menu_draft adds a third group with the setting, on, as the checkable row of GlassMenu.kt;
 * hide_read_empty_draft is Home when every post is read and the filter hides them: the screen's EmptyZone with a way back.
 * The setting is a checkable menu item, as NetNewsWire keeps "Hide Read" a toggle of the feed (readFiltered):
 * https://raw.githubusercontent.com/Ranchero-Software/NetNewsWire/main/Modules/Account/Sources/Account/SidebarItem.swift#readFiltered
 * and the row is the app's own:
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/ui/component/GlassMenu.kt#CheckableDropdownMenuItem
 * The menu is drawn open by MenuOverScreen (HomeTopDraftScreenshotTest.kt), Robolectric not drawing a Popup.
 * not ported: SidebarItem's other protocol members (the unread count, the feed tree, the sidebar), TimelineScreen's view
 * model, the pull to refresh, the posts list
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class HideReadDraftScreenshotTest : ScreenshotBase() {

    private val folders = listOf("Friends" to 4, "News" to 3)

    @Test
    fun now() = capture("hide_read_menu_now") { MenuScreen(hideRead = false) }

    @Test
    fun draft() = capture("hide_read_menu_draft") { MenuScreen(hideRead = true) }

    @Test
    fun draftEdge() = captureEdge("hide_read_menu_draft") { MenuScreen(hideRead = true) }

    @Test
    fun empty() = capture("hide_read_empty_draft") { EmptyScreen() }

    @Test
    fun emptyEdge() = captureEdge("hide_read_empty_draft") { EmptyScreen() }

    @Composable
    private fun MenuScreen(hideRead: Boolean) {
        var anchor by remember { mutableStateOf(IntOffset.Zero) }
        val groups = if (hideRead) 3 else 2
        MenuOverScreen(
            open = true,
            anchor = anchor,
            screen = {
                Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = LocalReadableInset.current)) {
                    Banner(onFeedPill = { anchor = it })
                }
            }
        ) {
            DropdownMenuGroup(index = 0, count = groups) {
                SelectableDropdownMenuItem(selected = true, onClick = {}, text = "All", count = 7)
                folders.forEach { (name, n) -> SelectableDropdownMenuItem(selected = false, onClick = {}, text = name, count = n) }
            }
            DropdownMenuGroup(index = 1, count = groups) {
                listOf("Liked", "Archived").forEach { SelectableDropdownMenuItem(selected = false, onClick = {}, text = it) }
            }
            if (hideRead) {
                HideReadGroup(checked = true, onCheckedChange = {})
            }
        }
    }

    // Home's feed area with nothing left to show, as TimelineScreen's EmptyState calls EmptyZone.
    @Composable
    private fun EmptyScreen() {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = LocalReadableInset.current)) {
            Banner(onFeedPill = {})
            AllReadState(onShowRead = {}, modifier = Modifier.weight(1f))
        }
    }

    @Composable
    private fun Banner(onFeedPill: (IntOffset) -> Unit) {
        FeedBanner(
            centre = {
                MenuPill(
                    icon = MtgaIcons.Folder,
                    label = "All",
                    expanded = false,
                    trailingIcon = ExpandMore,
                    modifier = Modifier.onGloballyPositioned {
                        val at = it.positionInRoot()
                        onFeedPill(IntOffset((at.x + it.size.width / 2).toInt(), (at.y + it.size.height).toInt()))
                    },
                    onClick = {}
                )
            },
            subtitle = null
        )
    }
}
