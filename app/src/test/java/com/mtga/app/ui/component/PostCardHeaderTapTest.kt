package com.mtga.app.ui.component

import androidx.activity.ComponentActivity
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import com.mtga.app.di.appModule
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
import org.junit.After
import org.junit.Assert.assertEquals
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
 * A tap on a post card's name or avatar opens its author's profile, the rest of the card opens the post. Set up as
 * the screenshot tests are (Koin with the app's module, the theme and glass look around the card), then one click on
 * the name or the text, what was called counted. Behaviour of
 * https://github.com/tuskyapp/Tusky/blob/develop/app/src/main/java/com/keylesspalace/tusky/adapter/StatusBaseViewHolder.java#setupWithStatus
 * and of the same test in Frontr:
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/ui/component/PostCard.kt#PostCard
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class PostCardHeaderTapTest {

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

    private val repost = post.copy(
        id = "1850000000000000002",
        authorHandle = "BBCWorld",
        authorName = "BBC News (World)",
        text = "Talks resume on Monday.",
        kind = PostKind.REPOST,
        relatedHandle = "NASA"
    )

    private val opened = mutableListOf<String>()
    private var clicks = 0

    private fun show(card: Post, withProfile: Boolean) {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                MtgaTheme(darkTheme = false, dynamicColor = false) {
                    val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                    CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        PostCard(
                            post = card,
                            onClick = { clicks++ },
                            onOpenLink = {},
                            onDownload = {},
                            onOpenProfile = if (withProfile) { handle -> opened += handle } else null
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text, useUnmergedTree = true).performClick()
        compose.waitForIdle()
    }

    @Test
    fun nameTapOpensTheProfileAndNotThePost() {
        show(post, withProfile = true)
        tap("NASA Official")
        assertEquals(listOf("NASA"), opened)
        assertEquals(0, clicks)
    }

    @Test
    fun avatarTapOpensTheProfileAndNotThePost() {
        show(post.copy(avatarUrl = null), withProfile = true)
        // Without a picture the avatar shows the name's first letter.
        tap("N")
        assertEquals(listOf("NASA"), opened)
        assertEquals(0, clicks)
    }

    @Test
    fun aRepostsNameOpensTheAuthorOfTheRepostedPost() {
        show(repost, withProfile = true)
        tap("BBC News (World)")
        assertEquals(listOf("BBCWorld"), opened)
        assertEquals(0, clicks)
    }

    @Test
    fun textTapOpensThePost() {
        show(post, withProfile = true)
        tap("The crew finished their spacewalk today.")
        assertEquals(emptyList<String>(), opened)
        assertEquals(1, clicks)
    }

    @Test
    fun withoutProfileTheNameOpensThePost() {
        show(post, withProfile = false)
        tap("NASA Official")
        assertEquals(emptyList<String>(), opened)
        assertEquals(1, clicks)
    }
}
