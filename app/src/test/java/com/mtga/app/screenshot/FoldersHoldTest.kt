package com.mtga.app.screenshot

import androidx.activity.compose.setContent
import com.mtga.app.MtgaSurface
import com.mtga.app.data.settings.Settings
import com.mtga.app.data.settings.ThemeMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.feature.accounts.AccountRow
import com.mtga.app.feature.accounts.DeleteFolderDialog
import com.mtga.app.feature.accounts.FoldersContent
import com.mtga.app.feature.accounts.NameDialog
import com.mtga.app.navigation.ReadableScroll
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The long press on the real Folders page (point 73): a folder's long press opens HoldMenu with Rename and Delete, each
 * reaches its dialog; Main's long press opens nothing and its open zone has no Rename or Delete. The page is
 * FoldersContent with FoldersScreen's own dialogs and state, the view model and store left out.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/FoldersScreenshotTest.kt#holdTech
 * with Compose's own longClick and its finders across windows (a Dialog is a root of its own):
 * https://developer.android.com/develop/ui/compose/testing/interactions
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class FoldersHoldTest : ScreenshotBase() {

    private val rows = listOf(
        AccountRow("NASA", "NASA", null, FIXED_NOW),
        AccountRow("GrapheneOS", "GrapheneOS", null, FIXED_NOW, folder = "Tech")
    )

    private fun show() {
        compose.activity.setContent {
            MtgaSurface(Settings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                ReadableScroll { Page() }
            }
        }
        compose.waitForIdle()
    }

    // FoldersScreen's state and dialogs as it holds them, over FoldersContent.
    @Composable
    private fun Page() {
        var open by remember { mutableStateOf<String?>(null) }
        var renaming by remember { mutableStateOf<String?>(null) }
        var deleting by remember { mutableStateOf<String?>(null) }
        renaming?.let { from ->
            NameDialog(title = "Rename $from", initial = from, confirm = "Rename", onConfirm = { renaming = null }, onDismiss = { renaming = null })
        }
        deleting?.let { name ->
            DeleteFolderDialog(name = name, count = rows.count { it.folder == name }, onDelete = { deleting = null }, onDismiss = { deleting = null })
        }
        FoldersContent(
            rows = rows,
            folders = listOf("Main", "Tech"),
            open = open,
            snapFraction = null,
            onSnapFraction = {},
            onToggle = { name -> open = if (open == name) null else name },
            onRename = { renaming = it },
            onDelete = { deleting = it },
            onFile = { _, _ -> },
            onCreate = {}
        )
    }

    private fun hold(name: String) {
        compose.onNodeWithContentDescription("$name, closed").performTouchInput { longClick() }
        compose.waitForIdle()
    }

    @Test
    fun renameReachesItsDialog() {
        show()
        hold("Tech")
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Rename Tech").assertExists()
        compose.onNodeWithText("Folder name").assertExists()
    }

    @Test
    fun deleteReachesItsDialog() {
        show()
        hold("Tech")
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Delete Tech?").assertExists()
        compose.onNodeWithText("1 account goes back to Main").assertExists()
    }

    @Test
    fun mainHasNoRenameOrDelete() {
        show()
        hold("Main")
        compose.onNodeWithText("Rename").assertDoesNotExist()
        compose.onNodeWithText("Delete").assertDoesNotExist()
        compose.onNodeWithContentDescription("Main, closed").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Main, open").assertExists()
        compose.onNodeWithText("Rename").assertDoesNotExist()
        compose.onNodeWithText("Delete").assertDoesNotExist()
    }
}
