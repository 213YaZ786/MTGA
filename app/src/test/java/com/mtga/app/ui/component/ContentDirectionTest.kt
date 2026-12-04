package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Post
import com.mtga.app.di.appModule
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Point 80: a post's text and its author's name take the direction of their first strong letter, so an Arabic post is
 * laid out from the right in a left-to-right app and a Latin one from the left.
 * https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#Content
 * not ported: Ltr, Rtl, ContentOrLtr, ContentOrRtl, Unspecified (the app needs Content only).
 * Set up as this app's PostCardHeaderTapTest (Koin with the app's module, the theme and glass look around the card),
 * each text's TextLayoutResult read through its node's GetTextLayoutResult action, as AvatarLetterTest reads the letter.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class ContentDirectionTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private val arabic = Post(
        id = "1850000000000000011",
        authorHandle = "aljazeera",
        authorName = "الجزيرة",
        text = "تغطية مباشرة من غزة.",
        publishedAtMillis = 0L,
        permalink = "https://x.com/aljazeera/status/1850000000000000011"
    )

    private val latin = Post(
        id = "1850000000000000012",
        authorHandle = "NASA",
        authorName = "NASA",
        text = "The crew is on its way.",
        publishedAtMillis = 0L,
        permalink = "https://x.com/NASA/status/1850000000000000012"
    )

    private fun show(card: Post) {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                MtgaTheme(darkTheme = false, dynamicColor = false) {
                    val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                    CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        PostCard(post = card, onClick = {}, onOpenLink = {}, onDownload = {})
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    @Test
    fun anArabicPostIsLaidOutFromTheRight() {
        show(arabic)
        val body = layoutOf(arabic.text)
        assertEquals(ResolvedTextDirection.Rtl, body.getParagraphDirection(0))
        // One short line on the card's width: it ends at the right edge and leaves room on the left.
        assertEquals(1, body.lineCount)
        assertEquals(body.size.width.toFloat(), body.getLineRight(0), 1f)
        assertTrue("the line starts at ${body.getLineLeft(0)} px", body.getLineLeft(0) > 0f)
        assertEquals(ResolvedTextDirection.Rtl, layoutOf(arabic.authorName).getParagraphDirection(0))
    }

    @Test
    fun aLatinPostIsLaidOutFromTheLeft() {
        show(latin)
        val body = layoutOf(latin.text)
        assertEquals(ResolvedTextDirection.Ltr, body.getParagraphDirection(0))
        assertEquals(1, body.lineCount)
        assertEquals(0f, body.getLineLeft(0), 1f)
        assertTrue("the line ends at ${body.getLineRight(0)} px", body.getLineRight(0) < body.size.width)
        assertEquals(ResolvedTextDirection.Ltr, layoutOf(latin.authorName).getParagraphDirection(0))
    }
}
