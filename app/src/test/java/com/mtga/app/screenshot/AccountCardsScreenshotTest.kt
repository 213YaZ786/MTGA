package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.feature.accounts.AccountCard
import com.mtga.app.feature.accounts.AccountRow
import com.mtga.app.feature.accounts.CandidateCard
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The real cards of Accounts (requests.md points 85 and 89): a long name, an Arabic one, a name alone, a handle not
 * followed yet, then the hold menu of an account, each of its actions told.
 * Set up as FoldersHoldTest, the long press sent as Compose's own longClick:
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/FoldersHoldTest.kt#hold
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class AccountCardsScreenshotTest : ScreenshotBase() {

    private val hour = 60 * 60 * 1000L
    private val rows = listOf(
        AccountRow("NASA", "NASA", null, FIXED_NOW - hour, folder = "Space"),
        AccountRow("a_very_long_handle", "Somebody With A Very Long Display Name Indeed", null, FIXED_NOW - 26 * hour, folder = "Friends and family"),
        AccountRow("noura", "نورة من محطة الفضاء الدولية", null, FIXED_NOW - 3 * hour, folder = "أخبار"),
        AccountRow("esa", null, null, null)
    )

    private val done = mutableListOf<String>()

    @Composable
    private fun Cards(shown: List<AccountRow> = rows) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(vertical = 48.dp, horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CandidateCard("another_long_handle", onOpen = {}, onFollow = {})
            shown.forEach { row ->
                AccountCard(
                    row = row,
                    onClick = { done += "open" },
                    onFile = { done += "file" },
                    onUnfollow = { done += "unfollow" },
                    onHideReposts = { done += "reposts" },
                    onHideReplies = { done += "replies" }
                )
            }
        }
    }

    private fun hold(name: String) {
        compose.onNodeWithText(name).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    @Test
    fun cards() = capture("accounts_cards") { Cards() }

    @Test
    fun cardsPlain() = capture("accounts_cards", plain = true) { Cards() }

    @Test
    fun cardsEdge() = captureEdge("accounts_cards") { Cards() }

    @Test
    fun held() = capture("accounts_hold", interact = { hold("NASA") }, window = true, phoneOnly = true) { Cards() }

    @Test
    fun everyActionOfTheHoldMenuIsTold() {
        capture("accounts_hold_hidden", interact = {
            done.clear()
            listOf("Open", "File", "Show reposts", "Hide replies", "Unfollow").forEach { action ->
                hold("NASA")
                compose.onNodeWithText(action).performClick()
                compose.waitForIdle()
            }
            assertEquals(listOf("open", "file", "reposts", "replies", "unfollow"), done)
            hold("NASA")
        }, window = true, phoneOnly = true) { Cards(listOf(rows.first().copy(hideReposts = true))) }
    }
}
