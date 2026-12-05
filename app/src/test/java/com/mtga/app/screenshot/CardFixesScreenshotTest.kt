package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.LinkCard
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.di.appModule
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.navigation.TopDestination
import com.mtga.app.ui.component.DockItem
import com.mtga.app.ui.component.FloatingDock
import com.mtga.app.ui.component.PostCard
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What requests.md point 82 moves on purpose in the card and the dock, as Frontr built it:
 * post_card_show_more (a post of 30 lines folded at 25 with Show more) and post_card_show_less (opened), Frontr's
 * PostCard (its point 82); post_card_letter_avatar (an author without a picture: the letter on primaryContainer in
 * onPrimaryContainer, ListTokens' ItemLeadingAvatarColor, Frontr's point 73; a link card whose title is its host says
 * the host once); floating_dock_plain (Glass effects off: Material's floating toolbar, its ContainerShape and standard
 * colours over the cards, Frontr's point 75).
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/test/java/com/frontr/app/screenshot/PostCardScreenshotTest.kt#PostCardScreenshotTest
 * Set up as HomeTopDraftScreenshotTest (Koin for the card's marks, the posts dated from the fixed clock).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class CardFixesScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private val now = FIXED_NOW

    private val post = Post(
        id = "1850000000000000001",
        authorHandle = "NASA",
        authorName = "NASA",
        text = "The crew finished their spacewalk today. Watch the replay and read what they fixed.",
        publishedAtMillis = now - 2 * 60 * 60 * 1000,
        permalink = "https://x.com/NASA/status/1850000000000000001",
        stats = PostStats(replies = 128, reposts = 412, likes = 9_300)
    )

    // A note tweet of 30 lines, five more than a card shows.
    private val long = post.copy(
        id = "1850000000000000002",
        text = (1..30).joinToString("\n") { "Step $it of the spacewalk, done and checked" }
    )

    // A link to a site's home: X gives its host as the card's title too.
    private val linked = post.copy(
        id = "1850000000000000003",
        authorHandle = "github",
        authorName = "GitHub",
        text = "A good week for the people building in the open.",
        publishedAtMillis = now - 26 * 60 * 60 * 1000,
        card = LinkCard(title = "github.com", description = "Where the world builds software", destination = "github.com", imageUrl = null, url = "https://github.com/")
    )

    @Test
    fun showMore() = capture("post_card_show_more") { Cards(listOf(long)) }

    @Test
    fun showMoreEdge() = captureEdge("post_card_show_more") { Cards(listOf(long)) }

    @Test
    fun showLess() = capture("post_card_show_less", interact = ::open) { Cards(listOf(long)) }

    @Test
    fun letterAvatar() = capture("post_card_letter_avatar") { Cards(listOf(post, linked)) }

    @Test
    fun letterAvatarEdge() = captureEdge("post_card_letter_avatar") { Cards(listOf(post, linked)) }

    @Test
    fun dockPlain() = capture("floating_dock", plain = true) { DockOverCards() }

    private fun open() {
        compose.onNodeWithText("Show more", useUnmergedTree = true).performClick()
        compose.waitForIdle()
    }

    @Composable
    private fun Cards(posts: List<Post>) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = LocalReadableInset.current),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            posts.forEach { PostCard(post = it, onClick = {}, onOpenLink = {}, onDownload = {}) }
        }
    }

    // The dock where MtgaApp puts it, 16 dp over the bottom, the cards running under it.
    @Composable
    private fun DockOverCards() {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = LocalReadableInset.current),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)
            ) {
                listOf(post, linked, post.copy(id = "1850000000000000004")).forEach {
                    PostCard(post = it, onClick = {}, onOpenLink = {}, onDownload = {})
                }
            }
            FloatingDock(
                items = TopDestination.entries.map { DockItem(it.icon, it.label) },
                position = 0f,
                onSelect = {},
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)
            )
        }
    }
}
