package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The shared player's double tap (requests.md point 83), through GlassVideo with a real ExoPlayer from SafePlayer.build,
 * no media: its duration is unknown, so a forward is allowed and the position is the one seeked to.
 * The mode of DoubleTapPlayerView (a window of 650 ms restarted by each seek), the zones of YouTubeOverlay (35 % and 65 %),
 * the refusal of a rewind under 500 ms, the count reset on a change of side. The clock is held, as
 * NameFieldDraftScreenshotTest holds its own, so each wait is the one the test advances. Ported from
 * https://raw.githubusercontent.com/213YaZ786/LinkedOut/main/app/src/test/java/com/linkedout/app/ui/component/GlassVideoSeekTest.kt#GlassVideoSeekTest
 * which tests
 * https://github.com/vkay94/DoubleTapPlayerView/blob/master/doubletapplayerview/src/main/java/com/github/vkay94/dtpv/youtube/YouTubeOverlay.kt#shouldForward
 * https://github.com/vkay94/DoubleTapPlayerView/blob/master/doubletapplayerview/src/main/java/com/github/vkay94/dtpv/DoubleTapPlayerView.kt#DoubleTapGestureListener
 * not ported: YouTubeOverlay's own tests (platform: the library has none)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class GlassVideoSeekTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var player: androidx.media3.exoplayer.ExoPlayer

    @Before
    fun setUp() {
        compose.mainClock.autoAdvance = false
        player = SafePlayer.build(compose.activity)
        compose.activity.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    GlassVideo(player = player, muted = false, onMutedChange = {})
                }
            }
        }
        advance(0)
    }

    @After
    fun tearDown() {
        player.release()
        compose.mainClock.autoAdvance = true
    }

    private fun advance(ms: Long) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    // A tap at [fraction] of the width, a fifth down the height: the play buttons are in the middle, and a tap on one
    // is theirs.
    private fun tap(fraction: Float, twice: Boolean = false) {
        compose.onRoot().performTouchInput {
            val at = Offset(width * fraction, height * 0.2f)
            if (twice) doubleClick(at) else click(at)
        }
        advance(0)
    }

    private fun controlsShown() = compose.onNodeWithContentDescription("Play").assertExists()

    // The controls leave by a fade: a little time for it, inside the 650 ms window.
    private fun controlsHidden() {
        advance(250)
        compose.onNodeWithContentDescription("Play").assertDoesNotExist()
    }

    @Test
    fun doubleTapRightSeeksTenSecondsAndHidesControls() {
        controlsShown()
        tap(0.8f, twice = true)
        advance(100)
        assertEquals(10_000L, player.currentPosition)
        compose.onNodeWithContentDescription("10 seconds forward").assertExists()
        controlsHidden()
    }

    @Test
    fun thirdTapInTheWindowSeeksAgainAndTheMarkReadsTwenty() {
        tap(0.8f, twice = true)
        advance(100)
        tap(0.8f)
        advance(100)
        assertEquals(20_000L, player.currentPosition)
        compose.onNodeWithContentDescription("20 seconds forward").assertExists()
    }

    @Test
    fun middleTapInTheModeDoesNothing() {
        tap(0.8f, twice = true)
        advance(100)
        tap(0.5f)
        advance(100)
        assertEquals(10_000L, player.currentPosition)
        compose.onNodeWithContentDescription("10 seconds forward").assertExists()
        controlsHidden()
    }

    // GestureDetector's onSingleTapUp is a tap, never a drag: a vertical drag on the right half (the volume) in the mode
    // seeks nothing and adds nothing to the count.
    // https://github.com/vkay94/DoubleTapPlayerView/blob/master/doubletapplayerview/src/main/java/com/github/vkay94/dtpv/DoubleTapPlayerView.kt#DoubleTapGestureListener
    @Test
    fun aDragInTheModeSeeksNothing() {
        tap(0.8f, twice = true)
        advance(100)
        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.8f, height * 0.3f), Offset(width * 0.8f, height * 0.6f), 100)
        }
        advance(100)
        assertEquals(10_000L, player.currentPosition)
        compose.onNodeWithContentDescription("10 seconds forward").assertExists()
    }

    @Test
    fun singleTapAfterTheWindowTogglesTheControls() {
        tap(0.8f, twice = true)
        // 650 ms without a tap: the mode ends, the mark leaves.
        advance(700)
        advance(400)
        controlsHidden()
        tap(0.5f)
        // Past the double tap timeout, the tap is confirmed.
        advance(500)
        controlsShown()
    }

    @Test
    fun rewindAtTheStartIsRefused() {
        tap(0.2f, twice = true)
        advance(100)
        assertEquals(0L, player.currentPosition)
        compose.onNodeWithContentDescription("10 seconds back").assertDoesNotExist()
        controlsShown()
    }

    @Test
    fun aChangeOfSideResetsTheCount() {
        tap(0.8f, twice = true)
        advance(100)
        tap(0.8f)
        advance(100)
        compose.onNodeWithContentDescription("20 seconds forward").assertExists()
        tap(0.2f)
        advance(100)
        compose.onNodeWithContentDescription("10 seconds back").assertExists()
        assertEquals(10_000L, player.currentPosition)
    }
}
