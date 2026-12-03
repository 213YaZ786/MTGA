package com.mtga.app.screenshot

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.glassGround
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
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
            MtgaTheme(darkTheme = false, dynamicColor = false) {
                val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                    Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                        ReadableScroll { Page() }
                    }
                }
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
