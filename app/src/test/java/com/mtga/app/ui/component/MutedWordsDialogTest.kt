package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.mtga.app.data.mute.MutedWord
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A muted word's cross stands on the thumb's side of its row: after the word, before it when Left-handed is on, in both
 * layout directions. The two boxes are read on the laid out screen, as BoundsAssertions reads them:
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui-test/src/commonMain/kotlin/androidx/compose/ui/test/BoundsAssertions.kt#getUnclippedBoundsInRoot
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MutedWordsDialogTest {

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var left by mutableStateOf(false)
    private var direction by mutableStateOf(LayoutDirection.Ltr)

    @Test
    fun aMutedWordsCrossStandsOnTheThumbsSide() {
        val timer = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).build()
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalLeftHanded provides left, LocalLayoutDirection provides direction) {
                    MutedWordsPane(
                        words = listOf(MutedWord("football")),
                        now = 0L,
                        timerIcon = timer,
                        onAdd = { _, _ -> false },
                        onRemove = {},
                        onDone = {}
                    )
                }
            }
        }
        listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { layoutDirection ->
            listOf(false, true).forEach { leftHanded ->
                direction = layoutDirection
                left = leftHanded
                compose.waitForIdle()
                val cross = compose.onNodeWithContentDescription("Remove football").fetchSemanticsNode().boundsInRoot
                val word = compose.onNodeWithText("football").fetchSemanticsNode().boundsInRoot
                assertEquals(
                    "$layoutDirection, left-handed $leftHanded: the cross $cross, the word $word",
                    leftHanded == (layoutDirection == LayoutDirection.Ltr),
                    cross.center.x < word.center.x
                )
            }
        }
    }
}
