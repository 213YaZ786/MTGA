package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Point 78 (1): the fallback letter of an Avatar stays inside its disc at 200 % text: its size comes from the tile
 * (Frontr's Avatar, LetterTileDrawable's 67 %), never from the font scale. Set up as this app's PostCardHeaderTapTest
 * (the theme and glass look around the composable), the Avatar drawn at a fontScale of 2 in discs of 28, 32 and 44 dp,
 * the letter's measured size read from its node.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#Avatar
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class AvatarLetterTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(size: Dp, fontScale: Float) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalDensity provides Density(density.density, fontScale)
            ) {
                MtgaTheme(darkTheme = false, dynamicColor = false) {
                    val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                    CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        Avatar(url = null, name = "Ada Lovelace", size = size)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun letterFitsAt(size: Dp) {
        show(size, fontScale = 2f)
        val disc = with(Density(compose.activity)) { size.toPx() }
        val node = compose.onNodeWithText("A", useUnmergedTree = true).fetchSemanticsNode()
        val letter = node.size
        assertTrue("letter ${letter.height} px in a disc of $disc px", letter.height <= disc)
        assertTrue("letter ${letter.width} px in a disc of $disc px", letter.width <= disc)
        // The node is held to the disc's size by its box: the text's own layout says whether the line overflowed it in
        // height (its width is the paragraph's room, wider than the glyph, so didOverflowWidth says nothing here).
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        assertFalse(
            "the letter overflows its disc of $disc px: laid out ${layout.size}, its line ${layout.multiParagraph.height} px",
            layout.didOverflowHeight
        )
        assertTrue("letter line ${layout.multiParagraph.height} px in a disc of $disc px", layout.multiParagraph.height <= disc)
    }

    @Test
    fun letterWholeIn28dpAt200Percent() = letterFitsAt(28.dp)

    @Test
    fun letterWholeIn32dpAt200Percent() = letterFitsAt(32.dp)

    @Test
    fun letterWholeIn44dpAt200Percent() = letterFitsAt(44.dp)
}
