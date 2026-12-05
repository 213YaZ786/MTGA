package com.mtga.app.feature.settings

import android.net.Uri
import android.os.Looper
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.media.OfflineMedia
import com.mtga.app.core.model.FollowedAccount
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.accounts.SubscriptionCodec
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.data.settings.SettingsStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Requests.md point 82: the line an import leaves says one account and one folder in the singular, as Frontr's
 * importAccounts writes it through its plurals (followed_new_subreddits and folders_count there, followed_new_accounts
 * and folders_count here):
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/settings/SettingsViewModel.kt#importAccounts
 * The view model built from its parts over the app's own files, as RecentSearchesTest builds SearchViewModel
 * (https://github.com/213YaZ786/MTGA/blob/main/app/src/test/java/com/mtga/app/feature/search/RecentSearchesTest.kt#setUp),
 * a file of the reader's picked by its address, the main looper run until the message is set.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36])
class ImportMessageTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var settingsViewModel: SettingsViewModel

    @Before
    fun setUp() {
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        settingsViewModel = SettingsViewModel(
            SettingsStore(context),
            FeedCache(context, RequestLog()),
            AccountStore(context),
            OfflineMedia(context),
            context
        )
    }

    // The file is read on Dispatchers.IO and the message set back on the main thread: the looper runs until it is.
    private fun importText(text: String): String? {
        val file = File(context.cacheDir, "import.txt").apply { writeText(text) }
        settingsViewModel.messageShown()
        settingsViewModel.importAccounts(Uri.fromFile(file))
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            settingsViewModel.message.value?.let { return it }
            Thread.sleep(10)
        }
        return settingsViewModel.message.value
    }

    @Test
    fun `one account is said in the singular`() {
        assertEquals("Followed 1 new account", importText("@NASA"))
    }

    @Test
    fun `several accounts in the plural`() {
        assertEquals("Followed 2 new accounts", importText("@NASA, @BBCWorld"))
    }

    @Test
    fun `one folder is said in the singular`() {
        val export = SubscriptionCodec.export(
            listOf(FollowedAccount(handle = "NASA", folder = "News"), FollowedAccount(handle = "BBCWorld", folder = "News")),
            listOf(FollowedAccount.MAIN, "News")
        )
        assertEquals("Followed 2 new accounts, in 1 folder", importText(export))
    }

    @Test
    fun `an account already followed is counted apart`() {
        importText("@NASA")
        assertEquals("Followed 1 new account, 1 already followed", importText("@NASA, @BBCWorld"))
    }
}
