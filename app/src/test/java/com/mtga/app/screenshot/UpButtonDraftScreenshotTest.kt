package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.di.appModule
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.LocalDockPadding
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.component.ScrollUpButton
import com.mtga.app.ui.icon.MtgaIcons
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
 * DRAFT for the user's yes (requests.md point 65), nothing of app/src/main changes: the back to the top button centred
 * at the bottom, above the dock, for either hand. Home scrolled into its posts (the capsule is out of sight, the first
 * card cut at the top), the real ScrollUpButton (TimelineScreen.kt:529) with its arrow alone, then in its extended form
 * "12 new". Today the button is aligned BottomEnd; the draft aligns it BottomCenter, 16 dp over the dock's room. The dock
 * is not drawn (it needs the app's navigation): LocalDockPadding is 0 here, so a 72 dp stand-in is added.
 * Pictures: up_button_arrow_draft, up_button_new_draft (phone and tablet, light and dark), with _edge_font200 and
 * _edge_narrow.
 * Ported from HomeTopDraftScreenshotTest (its Koin start, its sample cards, its capture and captureEdge pairs):
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/HomeTopDraftScreenshotTest.kt#HomeTopDraftScreenshotTest
 * not ported: the banner, its pill and menu, the alert (not part of this point), HomeHeader
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class UpButtonDraftScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private val posts = listOf(
        Post(
            id = "1850000000000000001", authorHandle = "NASA", authorName = "NASA",
            text = "The crew finished their spacewalk today. Watch the replay and read what they fixed.",
            publishedAtMillis = FIXED_NOW - 2 * 60 * 60 * 1000,
            permalink = "https://x.com/NASA/status/1850000000000000001",
            stats = PostStats(replies = 128, reposts = 412, likes = 9_300)
        ),
        Post(
            id = "1850000000000000002", authorHandle = "BBCWorld", authorName = "BBC News (World)",
            text = "Talks resume on Monday, officials say, after a week of delays.",
            publishedAtMillis = FIXED_NOW - 26 * 60 * 60 * 1000,
            permalink = "https://x.com/BBCWorld/status/1850000000000000002",
            stats = PostStats(replies = 41, reposts = 97, likes = 2_100)
        ),
        Post(
            id = "1850000000000000003", authorHandle = "github", authorName = "GitHub",
            text = "A good week for the people building in the open. Thank you to every maintainer.",
            publishedAtMillis = FIXED_NOW - 3 * 24 * 60 * 60 * 1000,
            permalink = "https://x.com/github/status/1850000000000000003",
            stats = PostStats(replies = 20, reposts = 64, likes = 1_450)
        )
    )

    @Test
    fun arrow() = capture("up_button_arrow_draft") { Scrolled(text = null) }

    @Test
    fun arrowEdge() = captureEdge("up_button_arrow_draft") { Scrolled(text = null) }

    @Test
    fun newPosts() = capture("up_button_new_draft") { Scrolled(text = "12 new") }

    @Test
    fun newPostsEdge() = captureEdge("up_button_new_draft") { Scrolled(text = "12 new") }

    // Home inside its posts, the button over them at the bottom centre.
    @Composable
    private fun Scrolled(text: String?) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.systemBarsPadding().padding(horizontal = 16.dp + LocalReadableInset.current).offset(y = (-96).dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                posts.forEach { PostCard(post = it, onClick = {}, onOpenLink = {}, onDownload = {}) }
            }
            ScrollUpButton(
                visible = true,
                icon = MtgaIcons.ArrowUp,
                text = text,
                label = if (text != null) "12 new posts above, back to the top" else "Back to the top",
                onClick = {},
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .systemBarsPadding()
                    .padding(bottom = LocalDockPadding.current + 72.dp + 16.dp)
            )
        }
    }
}
