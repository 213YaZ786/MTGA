package com.mtga.app.screenshot

import android.os.Looper
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.di.appModule
import androidx.compose.ui.test.onNodeWithText
import com.mtga.app.data.accounts.SubscriptionCodec
import com.mtga.app.data.settings.Settings
import com.mtga.app.feature.settings.SettingsScreen
import com.mtga.app.feature.settings.SettingsViewModel
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings as drawn on a phone and a tablet, by day and by night, with the settings a first run has: folded, each
 * section opened by a tap on its row, About scrolled to its last line, Background updates with Check for new posts off
 * and on, a dialog, and Appearance with "Glass effects" off. Ported from Frontr's SettingsScreenshotTest
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SettingsScreenshotTest.kt#SettingsScreenshotTest
 * which taps a node found by its text as Compose's testing guide does
 * https://developer.android.com/develop/ui/compose/testing/interactions
 * Koin is started with the app's own module, as the app starts it: the stores are read from an empty files folder,
 * which gives the defaults.
 * Changed from Frontr's: MTGA's sections (Sources, Backup and the rest each get their picture) and the Theme
 * dialog opened from Appearance's tile, the real ChoiceDialog in its window.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class SettingsScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    // A row is found by its text: on a tablet the open section's name is on its row and on its page, so the first.
    private fun ComposeTestRule.tap(text: String) {
        onAllNodesWithText(text).onFirst().performClick()
        waitForIdle()
    }

    private fun screen(name: String, vararg open: String, window: Boolean = false, plain: Boolean = false) =
        capture(name, interact = { open.forEach { compose.tap(it) } }, window = window, plain = plain) {
            SettingsScreen(onOpenDiagnostics = {}, onOpenDebugLog = {}, onOpenWelcome = {}, onOpenSavedMedia = {})
        }

    @Test
    fun folded() = screen("settings")

    @Test
    fun appearance() = screen("settings_appearance", "Appearance")

    // "Glass effects" off: stock Material 3 (Suite U19); appearance with ScreenshotBase's plain.
    @Test
    fun appearancePlain() = screen("settings_appearance", "Appearance", plain = true)

    // Point 78: a section open (Appearance, the longest), drawn once scrolled by a swipe under a 48 dp status bar
    // (ScreenshotBase's statusBarThenSwipe, after the post page's `scrolled`).
    // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostPageScreenshotTest.kt#scrolled
    @Test
    fun scrolled() = capture("settings_scrolled", interact = {
        compose.tap("Appearance")
        statusBarThenSwipe()
    }, phoneOnly = true) {
        SettingsScreen(onOpenDiagnostics = {}, onOpenDebugLog = {}, onOpenWelcome = {}, onOpenSavedMedia = {})
    }

    @Test
    fun media() = screen("settings_media", "Media")

    @Test
    fun sources() = screen("settings_sources", "Sources")

    @Test
    fun reading() = screen("settings_reading", "Reading")

    @Test
    fun storage() = screen("settings_storage", "Storage")

    @Test
    fun accountsFile() = screen("settings_accounts", "Backup")

    // Point 95: a file with other settings than the phone's asks before it uses them, drawn over the real page. The
    // file is picked by its address, as the app's own import test does:
    // https://github.com/213YaZ786/MTGA/blob/main/app/src/test/java/com/mtga/app/feature/settings/ImportMessageTest.kt#importText
    @Test
    fun restoreDialog() {
        val file = java.io.File(compose.activity.cacheDir, "backup.json")
        file.writeText(SubscriptionCodec.export(emptyList(), emptyList(), settings = Settings(pureBlack = true, glass = false)))
        lateinit var model: SettingsViewModel
        capture("settings_restore_dialog", window = true, interact = {
            model.importAccounts(android.net.Uri.fromFile(file))
            compose.waitUntil(10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                model.settingsToImport.value != null
            }
            compose.waitForIdle()
            compose.onNodeWithText("Use this file's settings?").assertExists()
        }) {
            model = org.koin.androidx.compose.koinViewModel()
            SettingsScreen(onOpenDiagnostics = {}, onOpenDebugLog = {}, onOpenWelcome = {}, onOpenSavedMedia = {}, viewModel = model)
        }
    }

    @Test
    fun support() = screen("settings_support", "Support")

    @Test
    fun about() = screen("settings_about", "About")

    // The Theme tile's dialog, the real ChoiceDialog drawn in its window, glass on and off.
    @Test
    fun themeDialog() = screen("settings_theme_dialog", "Appearance", "Theme", window = true)

    @Test
    fun themeDialogPlain() = screen("settings_theme_dialog", "Appearance", "Theme", window = true, plain = true)

    // About at 200 % and on a 360 dp phone: its tiles, then the version and Thanks as the page's text, the page scrolled
    // to Thanks through its scroll action as Compose's testing guide scrolls to a node.
    @Test
    fun aboutEdge() = captureEdge("settings_about", interact = {
        compose.tap("About")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Thanks"))
        compose.waitForIdle()
    }) {
        SettingsScreen(onOpenDiagnostics = {}, onOpenDebugLog = {}, onOpenWelcome = {}, onOpenSavedMedia = {})
    }

    // Background updates with Check for new posts off, a first run's: Wi-Fi only, Notify and Frequency are not there.
    @Test
    fun background() = screen("settings_background", "Background updates")

    // The same with Check for new posts on: its four tiles. Written to the app's own SettingsStore (from Koin, as the
    // screen's view model gets it) as the switch writes it, without the tap, so no worker is scheduled and no battery
    // page asked for; put back after.
    @Test
    fun backgroundOn() = withBackgroundSync {
        screen("settings_background_on", "Background updates")
    }

    @Test
    fun backgroundOnEdge() = withBackgroundSync {
        captureEdge("settings_background_on", interact = { compose.tap("Background updates") }) {
            SettingsScreen(onOpenDiagnostics = {}, onOpenDebugLog = {}, onOpenWelcome = {}, onOpenSavedMedia = {})
        }
    }

    private fun withBackgroundSync(block: () -> Unit) {
        val store = GlobalContext.get().get<SettingsStore>()
        store.update { it.copy(backgroundSync = true) }
        try {
            block()
        } finally {
            store.update { it.copy(backgroundSync = false) }
        }
    }
}
