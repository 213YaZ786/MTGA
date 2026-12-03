package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Conversation
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.core.model.ProfileStats
import com.mtga.app.core.model.VerifiedType
import com.mtga.app.di.appModule
import com.mtga.app.feature.feed.ProfileHeader
import com.mtga.app.feature.post.ConversationView
import com.mtga.app.feature.post.ThreadState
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
 * A profile and a post page with "Glass effects" off, stock Material 3 (Suite U19), through the app's own composables:
 * ProfileHeader (followed, so Follow wears Material's outlined button border) over PostCards, and the post page's
 * ConversationView with a ready conversation. As Frontr's plain pictures of a sub's page and a post page
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/UserPageScreenshotTest.kt#subPagePlain
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#withCommentsPlain
 * Koin is started with the app's own module: PostCard reads the post marks, ConversationView the settings and the
 * downloader through it.
 * not ported: Frontr's UserPage and Page frames (FeedScreen and PostScreen's own layouts there; here the header over the
 * cards, and ConversationView whole)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class PagesPlainScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private val main = Post(
        id = "1850000000000000021",
        authorHandle = "NASA",
        authorName = "NASA",
        text = "The crew finished their spacewalk today. Watch the replay and read what they fixed.",
        publishedAtMillis = FIXED_NOW - 2 * 60 * 60 * 1000,
        permalink = "https://x.com/NASA/status/1850000000000000021",
        stats = PostStats(replies = 128, reposts = 412, likes = 9_300, views = 58_000),
        verified = VerifiedType.BLUE
    )

    private val older = Post(
        id = "1850000000000000022",
        authorHandle = "NASA",
        authorName = "NASA",
        text = "Tomorrow at 13:00 UTC: two astronauts step outside to replace a pump on the station's cooling loop.",
        publishedAtMillis = FIXED_NOW - 26 * 60 * 60 * 1000,
        permalink = "https://x.com/NASA/status/1850000000000000022",
        stats = PostStats(replies = 41, reposts = 97, likes = 2_100),
        verified = VerifiedType.BLUE
    )

    private val reply = Post(
        id = "1850000000000000023",
        authorHandle = "marie_k",
        authorName = "Marie K",
        text = "Watched it live with my class, they loved every minute.",
        publishedAtMillis = FIXED_NOW - 60 * 60 * 1000,
        permalink = "https://x.com/marie_k/status/1850000000000000023",
        stats = PostStats(replies = 2, reposts = 1, likes = 30)
    )

    private val feed = Feed(
        handle = "NASA",
        displayName = "NASA",
        posts = listOf(main, older),
        fetchedFromHost = "api.fxtwitter.com",
        fetchedAtMillis = FIXED_NOW,
        bio = "Exploring the universe and our home planet.",
        location = "Pale Blue Dot",
        website = "nasa.gov",
        joined = "Joined December 2007",
        stats = ProfileStats(posts = 72_000, following = 180, followers = 89_000_000)
    )

    @Test
    fun profilePlain() = capture("profile_page", plain = true) { Profile() }

    @Test
    fun postPagePlain() = capture("post_page", plain = true) { PostPage() }

    @Composable
    private fun Profile() {
        Column(Modifier.fillMaxSize()) {
            ProfileHeader(
                handle = "NASA",
                name = "NASA",
                feed = feed,
                isFollowing = true,
                onToggleFollow = {},
                onOpenAvatar = {},
                onOpenBanner = {},
                verified = VerifiedType.BLUE
            )
            Column(
                Modifier.padding(horizontal = LocalReadableInset.current),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                feed.posts.forEach { PostCard(post = it, onClick = {}, onOpenLink = {}, onDownload = {}) }
            }
        }
    }

    @Composable
    private fun PostPage() {
        ConversationView(
            listState = rememberLazyListState(),
            contentPadding = PaddingValues(top = 72.dp),
            post = main,
            thread = ThreadState.Ready(
                Conversation(ancestors = emptyList(), main = main, continuation = emptyList(), replies = listOf(listOf(reply)), host = "api.fxtwitter.com")
            ),
            onOpenProfile = {},
            onOpenHashtag = {},
            onOpenPost = {},
            onRetry = {},
            onVerify = {},
            shareLink = main.permalink
        )
    }
}
