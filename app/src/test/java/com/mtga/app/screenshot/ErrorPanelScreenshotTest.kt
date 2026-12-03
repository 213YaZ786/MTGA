package com.mtga.app.screenshot

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.common.AppError
import com.mtga.app.di.appModule
import com.mtga.app.feature.feed.ProfileHeader
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.ErrorPanel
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
 * The error panel of a profile's page (requests.md point 71), drawn by the app's own ErrorPanel as FeedScreen.kt calls
 * it: the title alone, or with its one line, centred on the page with no zone, Try again under it. The real
 * ProfileHeader above, the panel in the room under it (fillParentMaxHeight(0.5f), the empty state's).
 * Pictures: error_panel_offline (no line), error_panel_refused (X refused, a server's 403: no host or code shown),
 * error_panel_missing ("@nobody_here doesn't exist" and its one line, no button), phone and tablet, light and dark,
 * refused and missing at 200 % and 360 dp.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/DialogLinesScreenshotTest.kt#DialogLinesScreenshotTest
 * not ported: DialogLinesScreenshotTest's DeleteFolderDialog, FolderDialog and Settings pictures (MTGA's delete dialog
 * is inline in FoldersScreen), its onPhone, drawn and shot (ScreenshotBase's capture and captureEdge draw these)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class ErrorPanelScreenshotTest : ScreenshotBase() {

    // The profile header reads its settings through Koin.
    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private val refused = AppError.ClientRefused(host = "nitter.example.net", status = 403)
    private val missing = AppError.AccountNotFound("nobody_here")

    @Test
    fun errorOffline() = capture("error_panel_offline") { Panel(AppError.Offline) }

    @Test
    fun errorRefused() = capture("error_panel_refused") { Panel(refused) }

    @Test
    fun errorRefusedEdge() = captureEdge("error_panel_refused") { Panel(refused) }

    @Test
    fun errorMissing() = capture("error_panel_missing") { Panel(missing, handle = "nobody_here") }

    @Test
    fun errorMissingEdge() = captureEdge("error_panel_missing") { Panel(missing, handle = "nobody_here") }

    @Composable
    private fun Panel(error: AppError, handle: String = "NASA") {
        val readable = LocalReadableInset.current
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "header") {
                ProfileHeader(
                    handle = handle, name = null, feed = null, isFollowing = false,
                    onToggleFollow = {}, onOpenAvatar = {}, onOpenBanner = {}
                )
            }
            item(key = "error") {
                ErrorPanel(error = error, onRetry = {}, modifier = Modifier.fillParentMaxHeight(0.5f).padding(horizontal = readable))
            }
        }
    }
}
