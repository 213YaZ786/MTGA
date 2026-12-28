package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * UndoPane's words and action, on two rows then on one, right-handed and Left-handed, measured as Material measures its
 * snackbar: the message, the button and the pane read by their unclipped bounds.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/androidDeviceTest/kotlin/androidx/compose/material3/SnackbarTest.kt#snackbar_textAndButtonOnSeparateLine_alignment
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/androidDeviceTest/kotlin/androidx/compose/material3/SnackbarTest.kt#snackbar_shortTextAndButton_alignment
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UndoPaneTest {

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val longText =
        "Message is very long and long and long and long and long " +
            "and long and long and long and long and long and long"

    private fun setContent(parentMaxWidth: Dp, text: String, leftHanded: Boolean) = rule.setContent {
        MaterialTheme {
            CompositionLocalProvider(LocalLeftHanded provides leftHanded) {
                Box(Modifier.width(parentMaxWidth)) {
                    UndoPane(
                        offer = UndoOffer(text, "Undo") {},
                        bottom = 0.dp,
                        modifier = Modifier.testTag("snackbar")
                    )
                }
            }
        }
    }

    private fun assertTextAndButtonOnSeparateLine(leftHanded: Boolean) {
        setContent(parentMaxWidth = 300.dp, longText, leftHanded)
        val snackBounds = rule.onNodeWithTag("snackbar").getUnclippedBoundsInRoot()
        val messageBounds = rule.onNodeWithText(longText).getUnclippedBoundsInRoot()
        val buttonBounds = rule.onNodeWithText("Undo").getUnclippedBoundsInRoot()
        assertTrue(
            "two rows: the words $messageBounds, the action $buttonBounds",
            messageBounds.bottom <= buttonBounds.top || buttonBounds.bottom <= messageBounds.top
        )
        // The tag's bounds hold the page's gutter on each side of the pane.
        val left = messageBounds.left - (snackBounds.left + PageGutter)
        val right = (snackBounds.right - PageGutter) - messageBounds.right
        assertTrue("the words stand $left and $right inside the pane", left >= 14.dp && right >= 14.dp)
    }

    @Test
    fun textAndButtonOnSeparateLine_alignment() = assertTextAndButtonOnSeparateLine(leftHanded = false)

    @Test
    fun textAndButtonOnSeparateLine_alignment_leftHanded() = assertTextAndButtonOnSeparateLine(leftHanded = true)

    private fun assertShortTextAndButton(leftHanded: Boolean) {
        setContent(parentMaxWidth = 400.dp, "Message", leftHanded)
        val textBounds = rule.onNodeWithText("Message").getUnclippedBoundsInRoot()
        val buttonBounds = rule.onNodeWithText("Undo").getUnclippedBoundsInRoot()
        assertTrue(
            "one row: the words $textBounds, the action $buttonBounds",
            textBounds.top < buttonBounds.bottom && buttonBounds.top < textBounds.bottom
        )
        val between = if (leftHanded) textBounds.left - buttonBounds.right else buttonBounds.left - textBounds.right
        val tolerance = maxOf(0.5.dp, with(rule.density) { 1.toDp() })
        assertEquals("between the words and the action", 8.dp.value, between.value, tolerance.value)
    }

    @Test
    fun shortTextAndButton_alignment() = assertShortTextAndButton(leftHanded = false)

    @Test
    fun shortTextAndButton_alignment_leftHanded() = assertShortTextAndButton(leftHanded = true)
}
