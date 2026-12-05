package com.mtga.app.screenshot

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.mtga.app.R
import com.mtga.app.feature.timeline.HideReadGroup
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.navigation.ReadableScroll
import com.mtga.app.ui.component.AppBarWithSearch
import com.mtga.app.ui.component.BoldIconButton
import com.mtga.app.ui.component.CapsuleMenuOffset
import com.mtga.app.ui.component.DropdownMenuGroup
import com.mtga.app.ui.component.DropdownMenuItem
import com.mtga.app.ui.component.FolderSwitch
import com.mtga.app.ui.component.GlassMenu
import com.mtga.app.ui.component.PageGutter
import com.mtga.app.ui.component.SearchCapsuleField
import com.mtga.app.ui.component.SearchCapsuleHint
import com.mtga.app.ui.component.SelectableDropdownMenuItem
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.glassGround
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.icon.MtgaIcons
import com.mtga.app.ui.theme.MtgaTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Home's feed menu and Accounts' folder menu open, each 8 dp under its capsule (requests.md point 82). The capsule is
 * built as TimelineScreen's banner and AccountsScreen's banner build it (AppBarWithSearch, FolderSwitch, the search
 * words or the search field), the menu is the app's own GlassMenu given contentOffset = CapsuleMenuOffset, as Frontr's
 * TimelineScreen.kt:261 and AccountsScreen.kt:304-307 pass it. GlassMenu is a Popup, a window of its own: the picture is
 * the screen's (window = true), so the real menu is drawn, where the older drafts drew MenuOverScreen in its place.
 * Pictures: home_menu and accounts_menu on a phone and a tablet, by day and by night; _plain, Glass effects off; _rtl, an
 * Arabic phone (right to left, a folder named in Arabic); _edge_font200 and _edge_narrow.
 * Ported from Frontr's menu draft, the feed menu with its three groups over Home's capsule:
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/test/java/com/frontr/app/screenshot/HideReadDraftScreenshotTest.kt#FeedMenu
 * and the window's edges from
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/test/java/com/frontr/app/screenshot/FoldersScreenshotTest.kt#menuEdge
 * not ported: MenuOverScreen and its anchor (the real GlassMenu is drawn in its window), HomeScreen's cards (only the
 * capsule and the menu are judged), AllRead (HideReadDraftScreenshotTest draws it), holdTech (the menu is open from the
 * first frame)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class CapsuleMenuScreenshotTest : ScreenshotBase() {

    // The folders as AccountStore keeps them, with their counts of accounts (the badge of each row).
    private val folders = listOf("Friends" to 4, "News" to 3)
    private val arabicFolders = listOf("Friends" to 4, "أخبار" to 3)

    @Test
    fun homeMenu() = capture("home_menu", window = true) { HomeCapsule(folders) }

    @Test
    fun homeMenuPlain() = capture("home_menu", window = true, plain = true) { HomeCapsule(folders) }

    @Test
    fun homeMenuRtl() = capture("home_menu_rtl", window = true, phoneOnly = true) { RightToLeft { HomeCapsule(arabicFolders) } }

    @Test
    fun homeMenuEdge() = menuEdge("home_menu") { HomeCapsule(folders) }

    @Test
    fun accountsMenu() = capture("accounts_menu", window = true) { AccountsCapsule(folders) }

    @Test
    fun accountsMenuPlain() = capture("accounts_menu", window = true, plain = true) { AccountsCapsule(folders) }

    @Test
    fun accountsMenuRtl() = capture("accounts_menu_rtl", window = true, phoneOnly = true) { RightToLeft { AccountsCapsule(arabicFolders) } }

    @Test
    fun accountsMenuEdge() = menuEdge("accounts_menu") { AccountsCapsule(folders) }

    // Home's capsule as TimelineScreen's banner: the folder switch leading, "Search" in the middle, no alert; the feed menu
    // composed beside the switch, All and the folders, then Liked and Archived, then Hide read.
    @Composable
    private fun HomeCapsule(names: List<Pair<String, Int>>) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = LocalReadableInset.current)) {
            Box(Modifier.padding(horizontal = PageGutter, vertical = 8.dp)) {
                AppBarWithSearch(
                    inputField = { SearchCapsuleHint(MtgaIcons.Search, listOf("Search"), onClick = {}) },
                    navigationIcon = {
                        Box {
                            FolderSwitch(
                                icon = MtgaIcons.Folder,
                                trailingIcon = MtgaIcons.ExpandMore,
                                label = "All",
                                expanded = true,
                                onClick = {}
                            )
                            GlassMenu(expanded = true, onDismissRequest = {}, contentOffset = CapsuleMenuOffset) {
                                DropdownMenuGroup(index = 0, count = 3) {
                                    SelectableDropdownMenuItem(selected = true, onClick = {}, text = "All", count = names.sumOf { it.second })
                                    names.forEach { (name, n) ->
                                        SelectableDropdownMenuItem(selected = false, onClick = {}, text = name, count = n)
                                    }
                                }
                                DropdownMenuGroup(index = 1, count = 3) {
                                    listOf("Liked", "Archived").forEach { SelectableDropdownMenuItem(selected = false, onClick = {}, text = it) }
                                }
                                HideReadGroup(checked = false, onCheckedChange = {})
                            }
                        }
                    },
                    actions = {}
                )
            }
        }
    }

    // Accounts' capsule as AccountsScreen's banner: the folder switch, the search field with its counted words, Paste; the
    // folder menu beside the switch, All and the folders, then Manage folders.
    @Composable
    private fun AccountsCapsule(names: List<Pair<String, Int>>) {
        val total = names.sumOf { it.second }
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = LocalReadableInset.current)) {
            Box(Modifier.padding(horizontal = PageGutter, vertical = 8.dp)) {
                AppBarWithSearch(
                    inputField = {
                        SearchCapsuleField(
                            searchIcon = MtgaIcons.Search,
                            value = "",
                            onValueChange = {},
                            hints = listOf(
                                pluralStringResource(R.plurals.search_accounts_or_handle, total, total),
                                pluralStringResource(R.plurals.search_accounts, total, total)
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions()
                        )
                    },
                    actions = {
                        BoldIconButton(onClick = {}) {
                            Icon(MtgaIcons.Paste, contentDescription = "Paste a link or a handle")
                        }
                    },
                    navigationIcon = {
                        Box {
                            FolderSwitch(
                                icon = MtgaIcons.Folder,
                                trailingIcon = MtgaIcons.ExpandMore,
                                label = "All",
                                expanded = true,
                                onClick = {}
                            )
                            GlassMenu(expanded = true, onDismissRequest = {}, contentOffset = CapsuleMenuOffset) {
                                DropdownMenuGroup(index = 0, count = 2) {
                                    SelectableDropdownMenuItem(selected = true, onClick = {}, text = "All", count = total)
                                    names.forEach { (name, n) ->
                                        SelectableDropdownMenuItem(selected = false, onClick = {}, text = name, count = n)
                                    }
                                }
                                DropdownMenuGroup(index = 1, count = 2) {
                                    DropdownMenuItem(
                                        text = "Manage folders",
                                        onClick = {},
                                        leadingIcon = {
                                            Icon(MtgaIcons.Tune, contentDescription = null, modifier = Modifier.size(24.dp))
                                        },
                                        trailingIcon = {
                                            Icon(
                                                MtgaIcons.ChevronRight,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            }
        }
    }

    // An Arabic phone lays the window out from the right, as ArabicQuoteScreenshotTest's RightToLeft provides it.
    @Composable
    private fun RightToLeft(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { content() }
    }

    // The menu at 200 % text and on a 360 dp phone: ScreenshotBase's captureEdge, the window captured since the menu is a
    // window of its own, as Frontr's FoldersScreenshotTest menuEdge.
    private fun menuEdge(name: String, body: @Composable () -> Unit) {
        val savedQualifiers = RuntimeEnvironment.getQualifiers()
        val savedFontScale = RuntimeEnvironment.getFontScale()
        try {
            listOf(
                Triple("font200", "w411dp-h914dp-420dpi", 2f),
                Triple("narrow", "w360dp-h760dp-xhdpi", 1f)
            ).forEach { (edge, qualifiers, fontScale) ->
                RuntimeEnvironment.setQualifiers(qualifiers)
                RuntimeEnvironment.setFontScale(fontScale)
                compose.activity.setContent {
                    CompositionLocalProvider(LocalInspectionMode provides true) {
                        MtgaTheme(darkTheme = false, dynamicColor = false) {
                            val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                            CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                                key(edge) {
                                    Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                                        ReadableScroll { body() }
                                    }
                                }
                            }
                        }
                    }
                }
                compose.waitForIdle()
                captureScreenRoboImage("src/test/screenshots/${name}_edge_${edge}.png", roborazziOptions = edgeOptions)
            }
        } finally {
            RuntimeEnvironment.setQualifiers(savedQualifiers)
            if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
        }
    }

    // ScreenshotBase's options: pixel-perfect, recorded at half size.
    private val edgeOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f),
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5)
    )
}
