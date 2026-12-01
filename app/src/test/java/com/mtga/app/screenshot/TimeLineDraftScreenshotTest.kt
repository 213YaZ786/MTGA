package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Post
import com.mtga.app.di.appModule
import com.mtga.app.navigation.LocalReadableInset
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
 * Requests.md point 59: a long handle must not cut a post's time. The handle shrinks and is cut on one line, the time
 * never shrinks nor wraps, as Bluesky's PostMeta lays it:
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/view/com/util/PostMeta.tsx#PostMeta
 * time_line_draft_* is the real PostCard with that line. time_line_now_* was the old look (one Text "@handle, time",
 * its end cut) and is kept as the card now draws it.
 * not ported: PostMeta's display name, verification badge, moderation and label handling, its avatar and its
 * profile-hover and tap handlers, its accessibility hint.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class TimeLineDraftScreenshotTest : ScreenshotBase() {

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

    private val posts = listOf(
        Post(
            id = "1850000000000000021", authorHandle = "ana", authorName = "Ana",
            text = "Short handle, short time.",
            publishedAtMillis = now - 2 * 60 * 60 * 1000,
            permalink = "https://x.com/ana/status/1850000000000000021"
        ),
        Post(
            id = "1850000000000000022", authorHandle = "the.longest.handle.anyone.ever.picked_on_x", authorName = "The Longest",
            text = "A handle that is much too long for the line.",
            publishedAtMillis = now - 40 * 60 * 1000,
            permalink = "https://x.com/the.longest/status/1850000000000000022"
        ),
        Post(
            id = "1850000000000000023", authorHandle = "reporter_desk_international", authorName = "Reporter Desk",
            text = "An edited post under a long handle.",
            publishedAtMillis = now - 3 * 60 * 60 * 1000, edited = true,
            permalink = "https://x.com/reporter_desk_international/status/1850000000000000023"
        )
    )

    @Test
    fun now() = capture("time_line_now") { Feed() }

    @Test
    fun draft() = capture("time_line_draft") { Feed() }

    @Test
    fun nowEdge() = captureEdge("time_line_now") { Feed() }

    @Test
    fun draftEdge() = captureEdge("time_line_draft") { Feed() }

    @Composable
    private fun Feed() {
        Column(
            Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = LocalReadableInset.current),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            posts.forEach { post ->
                PostCard(post = post, onClick = {}, onOpenLink = {}, onDownload = {}, showStats = false)
            }
        }
    }
}
