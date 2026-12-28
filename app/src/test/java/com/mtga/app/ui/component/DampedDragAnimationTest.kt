package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A value moved by code (updateValue) ends at rest, as one moved by animateToValue does: a velocity left at its last
 * measure keeps the knob stretched.
 * https://raw.githubusercontent.com/Kyant0/AndroidLiquidGlass/kmp/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/utils/DampedDragAnimation.kt#animateToValue
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class DampedDragAnimationTest {

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var drag: DampedDragAnimation

    @Before
    fun setContent() {
        rule.setContent {
            val animationScope = rememberCoroutineScope()
            drag = DampedDragAnimation(
                animationScope = animationScope,
                initialValue = 0f,
                valueRange = 0f..1f,
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 1.5f,
                onDragStarted = {},
                onDragStopped = {},
                onDrag = { _, _ -> }
            )
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    // The velocity is measured on the real clock: real time passes between the frames.
    private fun frames(count: Int) = repeat(count) {
        rule.mainClock.advanceTimeByFrame()
        Thread.sleep(4)
    }

    private fun updateValue(value: Float) = rule.runOnUiThread { drag.updateValue(value) }

    @Test
    fun `moved by code, the value arrives and the velocity comes back to 0`() {
        updateValue(1f)
        frames(8)
        assertNotEquals(0f, drag.velocity)
        frames(150)
        assertEquals(1f, drag.value)
        assertEquals(0f, drag.velocity)
    }

    @Test
    fun `moved again on its way, it ends on the second target at rest`() {
        updateValue(1f)
        frames(5)
        assertTrue(drag.value > 0f && drag.value < 1f)
        updateValue(0.25f)
        frames(150)
        assertEquals(0.25f, drag.value)
        assertEquals(0f, drag.velocity)
    }
}
