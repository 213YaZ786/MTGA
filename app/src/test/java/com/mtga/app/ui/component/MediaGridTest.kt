package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A film's tile: its word never lies over the play disc. Where the square has no room for both the word goes, the disc
 * and what TalkBack says stay. The boxes are read on the laid out screen, as BoundsAssertions reads them:
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui-test/src/commonMain/kotlin/androidx/compose/ui/test/BoundsAssertions.kt#getUnclippedBoundsInRoot
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaGridTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var side by mutableFloatStateOf(94f)
    private var fontScale by mutableFloatStateOf(1f)
    private var direction by mutableStateOf(LayoutDirection.Ltr)

    // Held, so nothing is asked of the network: the disc and the word are drawn all the same.
    private fun showTile() = compose.setContent {
        MaterialTheme {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalLayoutDirection provides direction
            ) {
                Box(Modifier.width(side.dp)) {
                    MediaGridTile(thumbnailUrl = null, semanticLabel = "Fog in the valley", typeLabel = "Video", held = true, onTap = {})
                }
            }
        }
    }

    private fun wordShown() = compose.onNodeWithText("Video", useUnmergedTree = true).isDisplayed()

    @Test
    fun theWordNeverLiesOverTheDisc() {
        showTile()
        listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { layoutDirection ->
            listOf(1f, 1.5f, 2f).forEach { scale ->
                listOf(70f, 82f, 94f, 110f, 130f, 160f, 210f).forEach { width ->
                    direction = layoutDirection
                    fontScale = scale
                    side = width
                    compose.waitForIdle()
                    val tile = compose.onNodeWithContentDescription("Fog in the valley").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                    if (!wordShown()) return@forEach
                    val word = compose.onNodeWithText("Video", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    // The disc: 24 dp and its 8 dp of ground, in the middle.
                    val disc = Rect(tile.center, 20f * compose.density.density)
                    assertFalse("$layoutDirection, $width dp at $scale: the word $word over the disc $disc", word.overlaps(disc))
                    assertEquals("the word starts where the tile does", layoutDirection == LayoutDirection.Ltr, word.center.x < tile.center.x)
                }
            }
        }
    }

    @Test
    fun theWordGoesOnlyWhereItDoesNotFit() {
        showTile()
        compose.waitForIdle()
        assertTrue("a phone's tile at the usual size", wordShown())
        fontScale = 2f
        compose.waitForIdle()
        assertFalse("the narrowest phone's tile at 200 %", wordShown())
        // TalkBack still says the description and the kind.
        compose.onNodeWithContentDescription("Fog in the valley").assertIsDisplayed()
        compose.onNodeWithText("Video").assertExists()
        side = 160f
        compose.waitForIdle()
        assertTrue("a tablet's tile at 200 %", wordShown())
    }
}
