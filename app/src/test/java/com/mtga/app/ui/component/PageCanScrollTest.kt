package com.mtga.app.ui.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Tests pageCanScroll, the canScroll handed to Material 3's enterAlwaysScrollBehavior: its connection ignores a
 * scroll when canScroll answers false, as AppBar.kt does for its own canScroll.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#enterAlwaysScrollBehavior
 * A page that fits keeps the top row on a drag, a page that scrolls folds it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class PageCanScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var behavior: TopAppBarScrollBehavior
    private lateinit var scroll: ScrollState

    // A 200 dp viewport holding [contentHeight] of content, under the behavior's connection.
    private fun page(contentHeight: Int) {
        compose.setContent {
            scroll = rememberScrollState()
            behavior = TopAppBarDefaults.enterAlwaysScrollBehavior(
                rememberTopAppBarState(initialHeightOffsetLimit = -200f),
                canScroll = { pageCanScroll(scroll) }
            )
            Box(
                Modifier
                    .testTag("page")
                    .fillMaxWidth()
                    .height(200.dp)
                    .nestedScroll(behavior.nestedScrollConnection)
                    .verticalScroll(scroll)
            ) {
                Box(Modifier.fillMaxWidth().height(contentHeight.dp))
            }
        }
        compose.waitForIdle()
    }

    @Test fun pageThatFitsIsNotScrollable() {
        page(contentHeight = 50)
        assertFalse(pageCanScroll(scroll))
    }

    @Test fun pageThatScrollsIsScrollable() {
        page(contentHeight = 1000)
        assertTrue(pageCanScroll(scroll))
    }

    @Test fun dragOnPageThatFitsKeepsTheRow() {
        page(contentHeight = 50)
        compose.onNodeWithTag("page").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertEquals(0f, behavior.state.heightOffset, 0f)
    }

    @Test fun dragOnPageThatScrollsFoldsTheRow() {
        page(contentHeight = 1000)
        compose.onNodeWithTag("page").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue(behavior.state.heightOffset < 0f)
    }
}
