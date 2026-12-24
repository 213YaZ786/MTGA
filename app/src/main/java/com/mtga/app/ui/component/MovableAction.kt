package com.mtga.app.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.draggable2D
import androidx.compose.foundation.gestures.rememberDraggable2DState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.mtga.app.ui.glass.ElevationTokens
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The glass action of a page, which the finger can move anywhere inside the page's safe area (the bars apart, 16 dp
 * from every edge of the window, whatever its width). Lifted while held (a little larger), on release it glides on a
 * spring to the nearer side, left or right, at the height it was left. Its place is kept as a snap fraction of the
 * movement bounds, so it fits another window size or a turned phone; null is [startFraction], the bottom right corner
 * unless the page asks another. A tap calls [onClick]; TalkBack reads [label] and offers [moveLabel] to send it to the
 * other side. The icon is the app's own, given by the page.
 *
 * Its state and drag follow the DraggableSample (offsetPosition updated by the drag's delta, read in the offset
 * lambda), on both axes at once by draggable2D.
 * not ported: DraggableSample (its 300 dp black track and red square: the glass action is the moving part here)
 * https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/samples/src/main/java/androidx/compose/foundation/samples/DraggableSamples.kt#DraggableSample
 */
@Composable
fun MovableAction(
    icon: ImageVector,
    label: String,
    snapFraction: Float?,
    onSnapFraction: (Float) -> Unit,
    onClick: () -> Unit,
    moveLabel: String = "Move to the other side",
    /** Where it starts while the user never moved it (a snap fraction, see [getSnapFraction]); a saved place wins. */
    startFraction: Float = BOTTOM_RIGHT,
    /**
     * The medium extended FAB in glass (icon, then [label] in titleLarge) instead of the round 48 dp action; the snap
     * places then use its measured size.
     * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#MediumExtendedFloatingActionButton
     * not ported: MediumExtendedFloatingActionButton's two Material overloads as they are, their elevation, ripple and
     * expand animation (the glass pane draws the container and the press, ExtendedAction below lays out its tokens)
     */
    extended: Boolean = false,
    /** The button's measured height in pixels, so a list can leave room under its last row. */
    onHeight: (Int) -> Unit = {}
) {
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    var container by remember { mutableStateOf(IntSize.Zero) }
    // The live place of the button's top left corner: the DraggableSample's offsetPosition, here on both axes.
    val offsetPosition = remember { mutableStateOf(Offset.Zero) }
    var lifted by remember { mutableStateOf(false) }
    var gliding by remember { mutableStateOf<Job?>(null) }
    // The extended button's own size, measured once drawn; until then, and for the round action, TopActionSize.
    var measured by remember { mutableStateOf(IntSize.Zero) }
    val size = if (extended && measured != IntSize.Zero) measured else with(density) { TopActionSize.roundToPx() }.let { IntSize(it, it) }
    val margin = with(density) { 16.dp.roundToPx() }
    val top = WindowInsets.statusBars.getTop(density)
    val bottom = WindowInsets.navigationBars.getBottom(density)
    // The positions the top left of the button may take: 16 dp from every edge, the bars apart.
    val movementBounds = IntRect(
        left = margin,
        top = top + margin,
        right = max(margin, container.width - margin - size.width),
        bottom = max(top + margin, container.height - bottom - margin - size.height)
    )
    val minPx = Offset(movementBounds.left.toFloat(), movementBounds.top.toFloat())
    val maxPx = Offset(movementBounds.right.toFloat(), movementBounds.bottom.toFloat())

    // At rest the place follows the saved fraction and the window; never while a finger or a glide holds it.
    LaunchedEffect(container, movementBounds, snapFraction, size) {
        if (container == IntSize.Zero || lifted) return@LaunchedEffect
        val at = applySnapFraction(IntRect(IntOffset.Zero, size), movementBounds, snapFraction ?: startFraction)
        offsetPosition.value = Offset(at.left.toFloat(), at.top.toFloat())
    }

    fun held() = IntRect(IntOffset(offsetPosition.value.x.roundToInt(), offsetPosition.value.y.roundToInt()), size)

    // The glide and the lift read the theme's expressive spatial springs (Suite U19, 2026-12-03).
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#MotionScheme
    // not ported: standard, expressive (the theme chooses the scheme, this reads the one it holds)
    val motionScheme = MaterialTheme.motionScheme

    // Glides to the nearer side, then keeps the fraction once, on landing.
    fun land(to: IntRect) {
        lifted = true
        gliding?.cancel()
        gliding = scope.launch {
            Animatable(offsetPosition.value, Offset.VectorConverter).animateTo(
                Offset(to.left.toFloat(), to.top.toFloat()),
                motionScheme.defaultSpatialSpec()
            ) { offsetPosition.value = value }
            lifted = false
            haptics.tick()
            onSnapFraction(getSnapFraction(to, movementBounds))
        }
    }

    // The delegated state is read inside the layer's block below, so the lift redraws the layer and never recomposes.
    val lift by animateFloatAsState(if (lifted) 1.12f else 1f, motionScheme.fastSpatialSpec(), label = "lift")
    Box(Modifier.fillMaxSize().onSizeChanged { container = it }) {
        if (container != IntSize.Zero) {
            Box(
                Modifier
                    .offset { IntOffset(offsetPosition.value.x.roundToInt(), offsetPosition.value.y.roundToInt()) }
                    .draggable2D(
                        state = rememberDraggable2DState { delta ->
                            if (!lifted) {
                                gliding?.cancel()
                                lifted = true
                                haptics.tick()
                            }
                            val newValue = offsetPosition.value + delta
                            offsetPosition.value = Offset(newValue.x.coerceIn(minPx.x, maxPx.x), newValue.y.coerceIn(minPx.y, maxPx.y))
                        },
                        onDragStopped = { land(snapRectToClosestEdge(held(), movementBounds, STASH_TYPE_NONE)) }
                    )
                    // Lifted: a little larger; its shadow stays the pane's own Material elevation (no glass shadow, U19).
                    .graphicsLayer {
                        scaleX = lift
                        scaleY = lift
                    }
                    .onSizeChanged {
                        if (extended) measured = it
                        onHeight(it.height)
                    }
                    .semantics(mergeDescendants = true) {
                        customActions = listOf(
                            CustomAccessibilityAction(moveLabel) {
                                val now = held()
                                val other = if (now.left <= (movementBounds.left + movementBounds.right) / 2) STASH_TYPE_RIGHT else STASH_TYPE_LEFT
                                land(snapRectToClosestEdge(now, movementBounds, other))
                                true
                            }
                        )
                    }
            ) {
                if (extended) {
                    ExtendedAction(icon = icon, label = label, onClick = onClick)
                } else {
                    FloatingAction(icon = icon, label = label, onClick = onClick)
                }
            }
        }
    }
}

/**
 * Medium extended FAB in glass. ExtendedFabMediumTokens: ContainerHeight 80, IconSize 28, Leading and TrailingSpace 26,
 * IconLabelSpace 12, LabelText TitleLarge, ContainerShape CornerLargeIncreased (internal in Material 3 1.5.0: the
 * suite's ExtraLarge pane shape instead).
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ExtendedFabMediumTokens.kt#ExtendedFabMediumTokens
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#MediumExtendedFloatingActionButton
 * The primary container FAB over the list: ContainerColor is the pane's accent wash, ContainerElevation its Level3
 * shadow, IconColor and LabelTextColor the content colour the pane reads over its wash.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ExtendedFabPrimaryContainerTokens.kt#ContainerColor
 * not ported: the focus, hover and pressed tokens (the glass pane draws the press)
 */
@Composable
private fun ExtendedAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    FloatingPane(shape = ShapeDefaults.ExtraLarge, accent = true, onClick = onClick, shadowElevation = ElevationTokens.Level3) {
        Row(
            Modifier.heightIn(min = 80.dp).padding(start = 26.dp, end = 26.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp), tint = LocalContentColor.current)
            Spacer(Modifier.width(12.dp))
            Text(label, style = MaterialTheme.typography.titleLarge, color = LocalContentColor.current, maxLines = 1)
        }
    }
}

private const val STASH_TYPE_NONE = 0
private const val STASH_TYPE_LEFT = 1
private const val STASH_TYPE_RIGHT = 2

// Bottom right: the right edge, at its lowest (a fraction of 2 on the clockwise ring below).
private const val BOTTOM_RIGHT = 2f

/**
 * Snaps the stackBounds to the closest side of the movementBounds and returns the new bounds (boundsOut). Only
 * the left and right sides are kept: the top and bottom edges of the original are left out, the height stays.
 * https://github.com/LineageOS/android_frameworks_base/blob/lineage-24.0/libs/WindowManager/Shell/src/com/android/wm/shell/common/pip/PipSnapAlgorithm.java#snapRectToClosestEdge
 */
internal fun snapRectToClosestEdge(stackBounds: IntRect, movementBounds: IntRect, stashType: Int): IntRect {
    var leftEdge = stackBounds.left
    if (stashType == STASH_TYPE_LEFT) {
        leftEdge = movementBounds.left
    } else if (stashType == STASH_TYPE_RIGHT) {
        leftEdge = movementBounds.right
    }
    val boundedLeft = max(movementBounds.left, min(movementBounds.right, leftEdge))
    val boundedTop = max(movementBounds.top, min(movementBounds.bottom, stackBounds.top))
    var boundsOut = stackBounds

    // Otherwise, just find the closest side
    val fromLeft = abs(leftEdge - movementBounds.left)
    val fromRight = abs(movementBounds.right - leftEdge)
    val shortest = min(fromLeft, fromRight)
    boundsOut = if (shortest == fromLeft) {
        IntRect(IntOffset(movementBounds.left, boundedTop), stackBounds.size)
    } else {
        IntRect(IntOffset(movementBounds.right, boundedTop), stackBounds.size)
    }
    return boundsOut
}

/**
 * Returns a fraction that describes where along the movementBounds the stackBounds are, clockwise from the
 * top left: 0 to 1 the top side, 1 to 2 the right side, 2 to 3 the bottom, 3 to 4 the left side.
 * https://github.com/LineageOS/android_frameworks_base/blob/lineage-24.0/libs/WindowManager/Shell/src/com/android/wm/shell/common/pip/PipSnapAlgorithm.java#getSnapFraction
 */
internal fun getSnapFraction(stackBounds: IntRect, movementBounds: IntRect, stashType: Int = STASH_TYPE_NONE): Float {
    val tmpBounds = snapRectToClosestEdge(stackBounds, movementBounds, stashType)
    val widthFraction = (tmpBounds.left - movementBounds.left).toFloat() / movementBounds.width
    val heightFraction = (tmpBounds.top - movementBounds.top).toFloat() / movementBounds.height
    return if (tmpBounds.top == movementBounds.top) {
        widthFraction
    } else if (tmpBounds.left == movementBounds.right) {
        1f + heightFraction
    } else if (tmpBounds.top == movementBounds.bottom) {
        2f + (1f - widthFraction)
    } else {
        3f + (1f - heightFraction)
    }
}

/**
 * Moves the stackBounds along the movementBounds to the given snap fraction (see [getSnapFraction]).
 * https://github.com/LineageOS/android_frameworks_base/blob/lineage-24.0/libs/WindowManager/Shell/src/com/android/wm/shell/common/pip/PipSnapAlgorithm.java#applySnapFraction
 */
internal fun applySnapFraction(stackBounds: IntRect, movementBounds: IntRect, snapFraction: Float): IntRect {
    var fraction = snapFraction
    val at = if (fraction < 1f) {
        IntOffset(movementBounds.left + (fraction * movementBounds.width).toInt(), movementBounds.top)
    } else if (fraction < 2f) {
        fraction -= 1f
        IntOffset(movementBounds.right, movementBounds.top + (fraction * movementBounds.height).toInt())
    } else if (fraction < 3f) {
        fraction -= 2f
        IntOffset(movementBounds.left + ((1f - fraction) * movementBounds.width).toInt(), movementBounds.bottom)
    } else {
        fraction -= 3f
        IntOffset(movementBounds.left, movementBounds.top + ((1f - fraction) * movementBounds.height).toInt())
    }
    return IntRect(at, stackBounds.size)
}
