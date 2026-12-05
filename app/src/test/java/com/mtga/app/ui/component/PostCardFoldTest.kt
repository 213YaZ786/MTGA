package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.LinkCard
import com.mtga.app.core.model.Post
import com.mtga.app.di.appModule
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Requests.md point 82, two of Frontr's card fixes in MTGA's PostCard:
 * Show more past MAX_POST_LINES (25, Bluesky's feed), only when the text overflows, Show less while opened, never on
 * the post's own page (limitLines false), as Frontr's PostCard and showsMoreAction:
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#showsMoreAction
 * and a link card's host line left out when it is the card's title too, as Frontr's LinkCardText:
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#LinkCardText
 * Set up as PostCardHeaderTapTest (Koin with the app's module, the theme and glass look around the card).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class PostCardFoldTest {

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

    private val post = Post(
        id = "1850000000000000001",
        authorHandle = "NASA",
        authorName = "NASA Official",
        text = "The crew finished their spacewalk today.",
        publishedAtMillis = 0L,
        permalink = "https://x.com/NASA/status/1850000000000000001"
    )

    // A note tweet of 30 short lines, longer than the card's 25.
    private val long = post.copy(text = (1..30).joinToString("\n") { "Line $it of the thread" })

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                MtgaTheme(darkTheme = false, dynamicColor = false) {
                    val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                    CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        content()
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the threshold is Bluesky's 25 lines`() {
        assertEquals(25, MAX_POST_LINES)
    }

    @Test
    fun `folded, the action shows only when the text overflows`() {
        assertTrue(showsMoreAction(expanded = false, lineCount = 25, hasSupportingTextOverflowed = true))
        assertFalse(showsMoreAction(expanded = false, lineCount = 3, hasSupportingTextOverflowed = false))
    }

    @Test
    fun `opened, Show less stays while the text is longer than the limit`() {
        assertTrue(showsMoreAction(expanded = true, lineCount = 26, hasSupportingTextOverflowed = false))
        assertFalse(showsMoreAction(expanded = true, lineCount = 25, hasSupportingTextOverflowed = false))
    }

    @Test
    fun `a long post shows Show more, then Show less once opened`() {
        show { PostCard(post = long, onClick = {}, onOpenLink = {}, onDownload = {}) }
        // The button's own click, as TalkBack does it: Robolectric's window (320 x 470 dp) ends above a card of 25 lines,
        // so a touch at the button's place would land outside the window.
        compose.onNodeWithText("Show more").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onAllNodesWithText("Show less", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("Show more", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `a short post has no Show more`() {
        show { PostCard(post = post, onClick = {}, onOpenLink = {}, onDownload = {}) }
        compose.onAllNodesWithText("Show more", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `the post's own page shows the whole text`() {
        show { PostCard(post = long, onClick = {}, onOpenLink = {}, onDownload = {}, limitLines = false) }
        compose.onAllNodesWithText("Show more", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `a card whose title is its host says the host once`() {
        val card = LinkCard(title = "example.com", description = null, destination = "example.com", imageUrl = null, url = "https://example.com/")
        show { LinkCardBlock(card = card, onClick = {}) }
        compose.onAllNodesWithText("example.com", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `a card with its own title keeps the host line above it`() {
        val card = LinkCard(title = "Spacewalk replay", description = null, destination = "example.com", imageUrl = null, url = "https://example.com/replay")
        show { LinkCardBlock(card = card, onClick = {}) }
        compose.onAllNodesWithText("example.com", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("Spacewalk replay", useUnmergedTree = true).assertCountEquals(1)
    }
}
