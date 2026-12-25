package com.mtga.app.screenshot

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Intent
import com.mtga.app.core.link.SignedPackages
import org.robolectric.Shadows.shadowOf
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.di.appModule
import com.mtga.app.feature.welcome.WelcomeContent
import com.mtga.app.feature.welcome.rememberSetupTiles
import com.mtga.app.ui.component.PostCard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A post's hold menu with its two copies (requests.md point 88), each read back from the clipboard, and the guide with
 * the Left-handed tile (point 91): the app's own rememberSetupTiles in WelcomeContent.
 * Set up as FoldersHoldTest, the long press sent as Compose's own longClick:
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/FoldersHoldTest.kt#hold
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class PostHoldMenuScreenshotTest : ScreenshotBase() {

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
        id = "1850000000000000031", authorHandle = "NASA", authorName = "NASA",
        text = "Liftoff! The crew is on its way to the station.",
        publishedAtMillis = FIXED_NOW - 2 * 60 * 60 * 1000, permalink = "https://x.com/NASA/status/1850000000000000031",
        stats = PostStats(replies = 128, reposts = 412, likes = 9_300)
    )

    @Composable
    private fun Card(shown: Post) {
        Column(Modifier.padding(vertical = 160.dp)) { PostCard(post = shown, onClick = {}, onOpenLink = {}, onDownload = {}) }
    }

    private fun hold(text: String) {
        compose.onNodeWithText(text).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun clip(): String =
        compose.activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()

    private fun choose(action: String) {
        hold(post.text)
        compose.onNodeWithText(action).performClick()
        compose.waitForIdle()
    }

    @Test
    fun menuAndItsCopies() = capture("post_hold", interact = {
        choose("Copy text")
        assertEquals(post.text, clip())
        choose("Copy link")
        assertEquals(post.permalink, clip())
        hold(post.text)
    }, window = true, phoneOnly = true) { Card(post) }

    // A post of pictures alone has no words to copy.
    @Test
    fun noWordsNoCopyText() = capture("post_hold_no_words", interact = {
        hold("NASA")
        compose.onAllNodesWithText("Copy text").assertCountEquals(0)
        compose.onNodeWithText("Copy link").assertExists()
    }, window = true, phoneOnly = true) { Card(post.copy(text = "")) }

    // Point 92: Language there, as a debug sister signed as this app is; a post with words offers Translate after Copy
    // link, one without never does, and the words reach Language. Installed as Frontr's OurReadersCheckTest does:
    // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/test/java/com/frontr/app/core/link/OurReadersCheckTest.kt#OurReadersCheckTest
    private fun installLanguage() {
        SignedPackages.signThisApp(compose.activity, SignedPackages.OURS)
        SignedPackages.install("com.yaz.language.debug", SignedPackages.OURS)
        SignedPackages.addProcessText("com.yaz.language.debug")
    }

    @Test
    fun translate() {
        installLanguage()
        capture("post_hold_translate", interact = {
            choose("Translate")
            val sent = shadowOf(compose.activity.application).nextStartedActivity
            assertEquals(Intent.ACTION_PROCESS_TEXT, sent.action)
            assertEquals(post.text, sent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT).toString())
            hold(post.text)
        }, window = true, phoneOnly = true) { Card(post) }
    }

    @Test
    fun noWordsNoTranslate() {
        installLanguage()
        capture("post_hold_no_words", interact = {
            hold("NASA")
            compose.onAllNodesWithText("Translate").assertCountEquals(0)
        }, window = true, phoneOnly = true) { Card(post.copy(text = "")) }
    }

    @Test
    fun guide() = capture("guide_left_handed") {
        WelcomeContent(rememberSetupTiles(onFinish = {}), reopened = false, onStart = {})
    }

    @Test
    fun guideEdge() = captureEdge("guide_left_handed") {
        WelcomeContent(rememberSetupTiles(onFinish = {}), reopened = false, onStart = {})
    }
}
