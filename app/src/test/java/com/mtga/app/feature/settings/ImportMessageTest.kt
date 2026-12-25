package com.mtga.app.feature.settings

import android.net.Uri
import android.os.Looper
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.core.media.OfflineMedia
import com.mtga.app.core.model.FollowedAccount
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.accounts.SubscriptionCodec
import com.mtga.app.data.cache.FeedCache
import com.mtga.app.core.model.Post
import com.mtga.app.data.marks.Marks
import com.mtga.app.data.marks.PostMarks
import com.mtga.app.data.mute.MutedWord
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.data.settings.Settings
import com.mtga.app.data.settings.SettingsStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private lateinit var settings: SettingsStore
    private lateinit var marks: PostMarks
    private lateinit var mutedWords: MutedWordStore

    @Before
    fun setUp() {
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        settings = SettingsStore(context)
        marks = PostMarks(context)
        mutedWords = MutedWordStore(context.filesDir)
        settingsViewModel = SettingsViewModel(
            settings,
            FeedCache(context, RequestLog()),
            AccountStore(context),
            OfflineMedia(context),
            context,
            marks,
            mutedWords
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

    // Point 95, one backup file. The cases follow QuaX's own test of its backup:
    // https://raw.githubusercontent.com/Teskann/QuaX/master/test/settings/settings_data_test.dart
    private fun post(id: String) = Post(
        id = id, authorHandle = "NASA", authorName = "NASA", text = "Post $id",
        publishedAtMillis = 1_750_000_000_000, permalink = "https://x.com/NASA/status/$id"
    )

    private val backup = SubscriptionCodec.export(
        listOf(FollowedAccount(handle = "NASA", folder = "News", hideReposts = true)),
        listOf(FollowedAccount.MAIN, "Empty", "News"),
        marks = Marks(liked = listOf(post("1"), post("2")), archived = listOf(post("3"))),
        mutedWords = listOf(MutedWord("election")),
        settings = Settings(pureBlack = true, glass = false)
    )

    @Test
    fun `a backup brings its posts and words, and its settings on a yes alone`() {
        assertEquals("Followed 1 new account, in 2 folders, 3 posts, 1 word", importText(backup))
        assertEquals(listOf("1", "2"), marks.marks.value.liked.map { it.id })
        assertEquals(listOf("3"), marks.marks.value.archived.map { it.id })
        assertEquals(listOf("election"), mutedWords.items.value.map { it.value })
        val account = AccountStore(context).accounts.value.single()
        assertTrue(account.hideReposts)
        assertTrue("Empty" in AccountStore(context).folders.value)
        // Asked, not used.
        assertEquals(Settings(), settings.current)
        assertNotNull(settingsViewModel.settingsToImport.value)
        settingsViewModel.importSettings()
        assertEquals(Settings(pureBlack = true, glass = false), settings.current)
        assertNull(settingsViewModel.settingsToImport.value)
    }

    @Test
    fun `Keep mine leaves the settings, and the same settings are not asked`() {
        importText(backup)
        settingsViewModel.keepSettings()
        assertEquals(Settings(), settings.current)
        assertNull(settingsViewModel.settingsToImport.value)
        settings.update { it.copy(pureBlack = true, glass = false) }
        assertEquals("Followed 0 new accounts, 1 already followed, in 2 folders", importText(backup))
        assertNull(settingsViewModel.settingsToImport.value)
    }

    @Test
    fun `nothing of the phone is removed or replaced`() {
        marks.toggleLike(post("9"))
        marks.toggleLike(post("1").copy(text = "Kept here"))
        mutedWords.addMutedWord("spoiler")
        importText(backup)
        assertEquals(listOf("1", "9", "2"), marks.marks.value.liked.map { it.id })
        assertEquals("Kept here", marks.marks.value.liked.first().text)
        assertEquals(listOf("spoiler", "election"), mutedWords.items.value.map { it.value })
    }

    @Test
    fun `another app's file, a broken one and one too big are said plainly`() {
        assertEquals("No accounts found in that file", importText("""{"version":3,"tasks":[{"title":"Milk"}]}"""))
        assertEquals("No accounts found in that file", importText("""{"subscriptions":[{"screen_name":"NA"""))
        assertEquals("That file is too big", importText(" ".repeat(SubscriptionCodec.MAX_BYTES.toInt() + 1)))
        assertTrue(AccountStore(context).accounts.value.isEmpty())
    }
}
