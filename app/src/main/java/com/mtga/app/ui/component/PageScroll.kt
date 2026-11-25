package com.mtga.app.ui.component

import androidx.compose.foundation.gestures.ScrollableState

/**
 * The canScroll of Material 3's enterAlwaysScrollBehavior (its connection ignores a scroll when this
 * answers false): a page that fits stays still under a drag, so the top row is not folded away over
 * nothing. [state] is the scroll state the page really scrolls with, read at each drag, never captured.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#enterAlwaysScrollBehavior
 */
internal fun pageCanScroll(state: ScrollableState): Boolean = state.canScrollForward || state.canScrollBackward
