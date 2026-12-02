package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The floating top's scroll behaviour, driven through its nestedScrollConnection as androidx drives it in
 * AppBarTest (the connection's onPreScroll and onPostScroll with the offsets a list gives):
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#exitUntilCollapsedScrollBehavior
 * The top leaves on the way down, stays away on the way up in the middle of the list and returns at its top.
 * not ported: the other behaviours of AppBar.kt and its layout tests (only the scroll connection is driven)
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36])
class TopBarScrollTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val limit = -100f
    private var canScroll = true
    private lateinit var behavior: TopAppBarScrollBehavior

    private fun show() {
        val state = TopAppBarState(limit, 0f, 0f)
        compose.setContent {
            behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(state = state, canScroll = { canScroll })
        }
        compose.waitForIdle()
    }

    private fun drag(dy: Float, listTakes: Float = dy) {
        val connection = behavior.nestedScrollConnection
        val available = Offset(0f, dy)
        val consumed = connection.onPreScroll(available, NestedScrollSource.UserInput)
        val listConsumed = Offset(0f, listTakes)
        connection.onPostScroll(listConsumed, available - consumed - listConsumed, NestedScrollSource.UserInput)
    }

    @Test
    fun `600 px down then 200 px up in mid list leave the top away`() {
        show()
        drag(-600f)
        assertEquals(limit, behavior.state.heightOffset, 0f)
        drag(200f)
        assertEquals(limit, behavior.state.heightOffset, 0f)
    }

    @Test
    fun `back at the top the bar is back`() {
        show()
        drag(-600f)
        // The list is at its top: it takes nothing of the drag down, all of it is left over.
        drag(300f, listTakes = 0f)
        assertEquals(0f, behavior.state.heightOffset, 0f)
    }

    @Test
    fun `a page that fits never moves its bar`() {
        canScroll = false
        show()
        drag(-600f)
        assertEquals(0f, behavior.state.heightOffset, 0f)
    }
}
