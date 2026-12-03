package com.mtga.app.screenshot

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.common.AppError
import com.mtga.app.core.common.ChallengeKind
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.di.appModule
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.navigation.ReadableScroll
import com.mtga.app.ui.component.BannerAction
import com.mtga.app.ui.component.FailureDialog
import com.mtga.app.ui.component.FeedBanner
import com.mtga.app.ui.component.MenuPill
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.glassGround
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.icon.MtgaIcons
import com.mtga.app.ui.theme.MtgaTheme
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Home after a tap on the red triangle, drawn by the app's own dialog: the reader kit's FailureDialog
 * (ui/component/FailureDialog.kt), as TimelineScreen.kt calls it, site = "X", item = "account", items = "accounts"
 * (requests.md point 71). One pane centred over Home blurred behind it (ZoneAlertDialog's BlurBehind), its title from
 * the blame most failed accounts share (core/common/AppError.kt, Blame), the count alone, Close and Try again; no
 * account listed. The dialog is a real window, so every picture is the window's, as Roborazzi's WindowCaptureTest takes
 * it (ScreenshotBase's capture with window = true).
 * https://github.com/takahirom/roborazzi/blob/main/sample-android/src/test/java/com/github/takahirom/roborazzi/sample/WindowCaptureTest.kt#WindowCaptureTest
 *
 * Pictures: alert_now (three of twelve followed failed, Blame.INSTANCE, over the Home it drew before), alert_draft_host
 * (the same blame over the banner's Home, "X is blocking guests") and alert_draft_offline (Blame.DEVICE, "You are
 * offline", no text), each on a phone and a tablet by day and by night, then the last two at 200 % text and on a
 * 360 dp phone. The banner behind them, with the alert as a BannerAction tinted colorScheme.error, is the one of
 * HomeTopDraftScreenshotTest.
 * Ports:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/AlertDraftScreenshotTest.kt#AlertDraftScreenshotTest
 * not ported: Frontr's A2Capsule and HomeScreen (MTGA's banner is its FeedBanner, drawn in Screen)
 * not ported: NowDialog and FAILURES_SHOWN (a copy of the old dialog listing each account: the real FailureDialog is
 * drawn), AlertOverScreen, AlertPane, blurBackdrop, blur, DialogMargin, DialogMinWidth, DialogMaxWidth (a copy of the
 * pane, its blur and dim drawn by hand: the real dialog's window and BlurBehind draw them), failedHandles (no account
 * is named)
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class AlertDraftScreenshotTest : ScreenshotBase() {

    // PostCard reads the post marks through Koin.
    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    // The card writes the age against the clock, so the posts are dated from it.
    private val now = FIXED_NOW

    private val unread = Post(
        id = "1850000000000000001",
        authorHandle = "NASA",
        authorName = "NASA",
        text = "The crew finished their spacewalk today. Watch the replay and read what they fixed.",
        publishedAtMillis = now - 2 * 60 * 60 * 1000,
        permalink = "https://x.com/NASA/status/1850000000000000001",
        stats = PostStats(replies = 128, reposts = 412, likes = 9_300)
    )

    private val read = Post(
        id = "1850000000000000002",
        authorHandle = "BBCWorld",
        authorName = "BBC News (World)",
        text = "Talks resume on Monday, officials say, after a week of delays.",
        publishedAtMillis = now - 26 * 60 * 60 * 1000,
        permalink = "https://x.com/BBCWorld/status/1850000000000000002",
        stats = PostStats(replies = 41, reposts = 97, likes = 2_100)
    )

    // Three of the twelve followed accounts failed. Blame.INSTANCE: the servers refused or timed out.
    private val hostErrors = listOf(
        AppError.RateLimited(host = "nitter.net", retryAfterSeconds = 60),
        AppError.ChallengeRequired(
            host = "xcancel.com",
            url = "https://xcancel.com/github",
            kind = ChallengeKind.JS_INTERSTITIAL,
            status = 200
        ),
        AppError.Timeout(host = "nitter.net", millis = 15_000)
    )

    // Blame.DEVICE: no network at all, no account is to blame.
    private val offlineErrors = listOf(AppError.Offline, AppError.Offline, AppError.Offline)

    // The dialog as the app shows it, in its own window, over the Home drawn before.
    @Test
    fun now() = capture("alert_now", window = true) {
        HomeBehind()
        Failure(hostErrors)
    }

    @Test
    fun host() = capture("alert_draft_host", window = true) {
        Screen()
        Failure(hostErrors)
    }

    @Test
    fun offline() = capture("alert_draft_offline", window = true) {
        Screen()
        Failure(offlineErrors)
    }

    @Test
    fun edgeHost() = captureEdgeWindow("alert_draft_host") {
        Screen()
        Failure(hostErrors)
    }

    @Test
    fun edgeOffline() = captureEdgeWindow("alert_draft_offline") {
        Screen()
        Failure(offlineErrors)
    }

    // TimelineScreen.kt's call: twelve accounts followed, no silent downloads state shown here.
    @Composable
    private fun Failure(failed: List<AppError>) {
        FailureDialog(
            failed = failed,
            followed = 12,
            silentDownloads = false,
            site = "X",
            onRetry = {},
            onDismiss = {},
            item = "account",
            items = "accounts"
        )
    }

    // The header, then the posts (the first of them is the list's first item): HomeTopDraftScreenshotTest's banner.
    @Composable
    private fun Screen() {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Column(Modifier.padding(horizontal = LocalReadableInset.current)) {
                FeedBanner(
                    centre = {
                        MenuPill(
                            icon = MtgaIcons.Folder,
                            label = "All",
                            expanded = false,
                            trailingIcon = ExpandMore,
                            onClick = {}
                        )
                    },
                    subtitle = "Updated 5m ago",
                    leading = {
                        BannerAction(
                            icon = WarningRounded,
                            label = "What went wrong",
                            onClick = {},
                            container = MaterialTheme.colorScheme.errorContainer,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    trailing = {
                        BannerAction(icon = MtgaIcons.Search, label = "Search saved posts", onClick = {})
                    }
                )
            }
            Column(
                Modifier.padding(horizontal = 16.dp + LocalReadableInset.current),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PostCard(post = unread, onClick = {}, onOpenLink = {}, onDownload = {}, unread = true)
                PostCard(post = read, onClick = {}, onOpenLink = {}, onDownload = {})
            }
        }
    }

    // What lies behind alert_now: Home's title and two cards, as it was drawn before.
    @Composable
    private fun HomeBehind() {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text("Home", style = MaterialTheme.typography.titleLarge)
            }
            Column(
                Modifier.padding(horizontal = 16.dp + LocalReadableInset.current),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PostCard(post = unread, onClick = {}, onOpenLink = {}, onDownload = {}, unread = true)
                PostCard(post = read, onClick = {}, onOpenLink = {}, onDownload = {})
            }
        }
    }

    // ScreenshotBase's captureEdge with the window's capture, since the dialog is a window of its own (onRoot finds two
    // roots): the screen at 200 % text and on a 360 dp phone, by day, the font scale and the qualifiers put back after.
    private fun captureEdgeWindow(name: String, body: @Composable () -> Unit) {
        val savedQualifiers = RuntimeEnvironment.getQualifiers()
        val savedFontScale = RuntimeEnvironment.getFontScale()
        try {
            listOf(
                Triple("font200", "w411dp-h914dp-420dpi", 2f),
                Triple("narrow", "w360dp-h760dp-xhdpi", 1f)
            ).forEach { (edge, qualifiers, fontScale) ->
                RuntimeEnvironment.setQualifiers(qualifiers)
                RuntimeEnvironment.setFontScale(fontScale)
                val picture = edgePictures++
                compose.activity.setContent {
                    CompositionLocalProvider(LocalInspectionMode provides true) {
                        MtgaTheme(darkTheme = false, dynamicColor = false) {
                            val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                            CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                                key(picture) {
                                    Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                                        ReadableScroll { body() }
                                    }
                                }
                            }
                        }
                    }
                }
                compose.waitForIdle()
                captureScreenRoboImage("src/test/screenshots/${name}_edge_${edge}.png", roborazziOptions = edgeOptions)
            }
        } finally {
            RuntimeEnvironment.setQualifiers(savedQualifiers)
            if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
        }
    }

    // ScreenshotBase's pictures counter, for the edge pictures: a key per picture gives each its own saved state.
    private var edgePictures = 1000

    // ScreenshotBase's options: pixel-perfect, recorded at half size.
    private val edgeOptions = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f),
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5)
    )
}
