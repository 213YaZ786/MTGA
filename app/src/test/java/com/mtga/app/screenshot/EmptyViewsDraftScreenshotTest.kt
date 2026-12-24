package com.mtga.app.screenshot

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.di.appModule
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.BarTitle
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.ui.component.EmptyZone
import com.mtga.app.ui.component.FeedBanner
import com.mtga.app.ui.component.FloatingTopBar
import com.mtga.app.ui.component.GlassSearchField
import com.mtga.app.ui.component.MenuPill
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.component.ScreenBanner
import com.mtga.app.ui.component.ZoneSurface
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
 * DRAFT for the user's yes (requests.md point 62), nothing of app/src/main changes: every view's empty page says that
 * view's own words and nothing else, each state alone under its screen's top with no list footer. Drawn with the real
 * EmptyZone, MenuPill and FeedBanner (Home's capsule, HomeTopDraftScreenshotTest's), PostCard, FloatingTopBar,
 * GlassSearchField and ScreenBanner; only the words are the proposal.
 * Pictures: empty_views_liked_draft, _archived_, _folder_no_accounts_, _folder_no_posts_, _all_none_, _older_failed_
 * (Home), _accounts_none_, _accounts_folder_ (Accounts), _search_none_, _search_ready_, _search_nomatch_ (Search),
 * _saved_media_, _activity_log_, _profile_, _connection_check_; each with its _edge_font200 and _edge_narrow.
 * Ported from HideReadDraftScreenshotTest (its Koin start, its capsule over EmptyZone, its capture and captureEdge pairs):
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/HideReadDraftScreenshotTest.kt#HideReadDraftScreenshotTest
 * not ported: the feed menu (no menu opens in these pictures), the "now" pictures (today's words are told by requests.md
 * point 62). The Connection check's banner is a plain copy of DiagnosticsScreen's OverallBanner (private there), without
 * its feather ring.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class EmptyViewsDraftScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    private val last = Post(
        id = "1850000000000000003",
        authorHandle = "github",
        authorName = "GitHub",
        text = "A good week for the people building in the open. Thank you to every maintainer.",
        publishedAtMillis = FIXED_NOW - 3 * 24 * 60 * 60 * 1000,
        permalink = "https://x.com/github/status/1850000000000000003",
        stats = PostStats(replies = 20, reposts = 64, likes = 1_450)
    )

    @Test
    fun liked() = capture("empty_views_liked_draft") { HomeEmpty("Liked", "No liked posts", "Hold a post, then tap Like.") }

    @Test
    fun likedEdge() = captureEdge("empty_views_liked_draft") { HomeEmpty("Liked", "No liked posts", "Hold a post, then tap Like.") }

    @Test
    fun archived() = capture("empty_views_archived_draft") { HomeEmpty("Archived", "No archived posts", "Hold a post, then tap Archive.") }

    @Test
    fun archivedEdge() = captureEdge("empty_views_archived_draft") { HomeEmpty("Archived", "No archived posts", "Hold a post, then tap Archive.") }

    @Test
    fun folderNoAccounts() = capture("empty_views_folder_no_accounts_draft") { HomeEmpty("News", "Nothing in News", "File accounts here in Folders.", "Open Folders") }

    @Test
    fun folderNoAccountsEdge() = captureEdge("empty_views_folder_no_accounts_draft") { HomeEmpty("News", "Nothing in News", "File accounts here in Folders.", "Open Folders") }

    @Test
    fun folderNoPosts() = capture("empty_views_folder_no_posts_draft") { HomeEmpty("News", "No posts in News", "Pull down to refresh.") }

    @Test
    fun folderNoPostsEdge() = captureEdge("empty_views_folder_no_posts_draft") { HomeEmpty("News", "No posts in News", "Pull down to refresh.") }

    @Test
    fun allNone() = capture("empty_views_all_none_draft") { HomeEmpty("All", "No posts yet", "Pull down to refresh.") }

    @Test
    fun allNoneEdge() = captureEdge("empty_views_all_none_draft") { HomeEmpty("All", "No posts yet", "Pull down to refresh.") }

    @Test
    fun olderFailed() = capture("empty_views_older_failed_draft") { OlderFailed() }

    @Test
    fun olderFailedEdge() = captureEdge("empty_views_older_failed_draft") { OlderFailed() }

    @Test
    fun accountsNone() = capture("empty_views_accounts_none_draft") { AccountsEmpty(folder = null, "No accounts yet", "Type a handle above.") }

    @Test
    fun accountsNoneEdge() = captureEdge("empty_views_accounts_none_draft") { AccountsEmpty(folder = null, "No accounts yet", "Type a handle above.") }

    @Test
    fun accountsFolder() = capture("empty_views_accounts_folder_draft") { AccountsEmpty("News", "Nothing in News", "File accounts here in Folders.", "Open Folders") }

    @Test
    fun accountsFolderEdge() = captureEdge("empty_views_accounts_folder_draft") { AccountsEmpty("News", "Nothing in News", "File accounts here in Folders.", "Open Folders") }

    @Test
    fun searchNone() = capture("empty_views_search_none_draft") { SearchEmpty(typed = "", placeholder = "Search saved posts", line = "Nothing saved yet") }

    @Test
    fun searchNoneEdge() = captureEdge("empty_views_search_none_draft") { SearchEmpty(typed = "", placeholder = "Search saved posts", line = "Nothing saved yet") }

    @Test
    fun searchReady() = capture("empty_views_search_ready_draft") { SearchEmpty(typed = "", placeholder = "Search 1,204 saved posts", line = null) }

    @Test
    fun searchReadyEdge() = captureEdge("empty_views_search_ready_draft") { SearchEmpty(typed = "", placeholder = "Search 1,204 saved posts", line = null) }

    @Test
    fun searchNoMatch() = capture("empty_views_search_nomatch_draft") { SearchEmpty(typed = "zzzq", placeholder = "Search 1,204 saved posts", line = "No saved post matches") }

    @Test
    fun searchNoMatchEdge() = captureEdge("empty_views_search_nomatch_draft") { SearchEmpty(typed = "zzzq", placeholder = "Search 1,204 saved posts", line = "No saved post matches") }

    @Test
    fun savedMedia() = capture("empty_views_saved_media_draft") { BarPage("Saved media", "Nothing saved yet", "Turn on saving in Settings, Media.") }

    @Test
    fun savedMediaEdge() = captureEdge("empty_views_saved_media_draft") { BarPage("Saved media", "Nothing saved yet", "Turn on saving in Settings, Media.") }

    @Test
    fun activityLog() = capture("empty_views_activity_log_draft") { BarPage("Activity log", "Nothing recorded yet", "Open a profile, then come back.") }

    @Test
    fun activityLogEdge() = captureEdge("empty_views_activity_log_draft") { BarPage("Activity log", "Nothing recorded yet", "Open a profile, then come back.") }

    @Test
    fun profile() = capture("empty_views_profile_draft") { Profile() }

    @Test
    fun profileEdge() = captureEdge("empty_views_profile_draft") { Profile() }

    @Test
    fun connectionCheck() = capture("empty_views_connection_check_draft") { ConnectionCheck() }

    @Test
    fun connectionCheckEdge() = captureEdge("empty_views_connection_check_draft") { ConnectionCheck() }

    // Home on a view with nothing to show: the capsule with the view's name, then the state alone.
    @Composable
    private fun HomeEmpty(feed: String, title: String, message: String, action: String? = null) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Box(Modifier.padding(horizontal = LocalReadableInset.current)) { Capsule(feed) }
            EmptyZone(title = title, message = message, actionLabel = action, onAction = action?.let { {} }, modifier = Modifier.weight(1f))
        }
    }

    @Composable
    private fun Capsule(feed: String) {
        FeedBanner(
            centre = { MenuPill(icon = MtgaIcons.Folder, label = feed, expanded = false, trailingIcon = ExpandMore, onClick = {}) },
            subtitle = null
        )
    }

    // The last card, then the one line and its button, centred, in place of the footer.
    @Composable
    private fun OlderFailed() {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Box(Modifier.padding(horizontal = LocalReadableInset.current)) { Capsule("All") }
            Column(Modifier.padding(horizontal = 16.dp + LocalReadableInset.current)) {
                PostCard(post = last, onClick = {}, onOpenLink = {}, onDownload = {})
            }
            Column(
                Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Older posts did not load",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                BoldButton(onClick = {}) { Text("Try again") }
            }
        }
    }

    // Accounts: the folder pill when a folder is chosen, the field, then the state.
    @Composable
    private fun AccountsEmpty(folder: String?, title: String, message: String, action: String? = null) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            if (folder != null) Box(Modifier.padding(horizontal = LocalReadableInset.current)) { Capsule(folder) }
            GlassSearchField(
                value = "",
                onValueChange = {},
                placeholder = "Handle or link",
                onCard = false,
                leadingIcon = { Icon(MtgaIcons.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp + LocalReadableInset.current)
                    .padding(top = if (folder == null) 8.dp else 0.dp, bottom = 8.dp)
            )
            EmptyZone(title = title, message = message, actionLabel = action, onAction = action?.let { {} }, modifier = Modifier.weight(1f))
        }
    }

    // Search: the capsule with Back, the glass field, and under it one centred line when there is one.
    @Composable
    private fun SearchEmpty(typed: String, placeholder: String, line: String?) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            FloatingTopBar(title = { BarTitle("Search") }, navigationIcon = { BackBox() })
            Column(Modifier.padding(horizontal = 16.dp + LocalReadableInset.current), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                GlassSearchField(
                    value = typed,
                    onValueChange = {},
                    placeholder = placeholder,
                    onCard = false,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
                )
                if (line != null) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    // Saved media and Activity log: the floating capsule with Back, then the state.
    @Composable
    private fun BarPage(bar: String, title: String, message: String) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            FloatingTopBar(title = { BarTitle(bar) }, navigationIcon = { BackBox() })
            EmptyZone(title = title, message = message, modifier = Modifier.weight(1f))
        }
    }

    // A profile with no posts: its header, then the state under it.
    @Composable
    private fun Profile() {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            ScreenBanner(title = "NASA", subtitle = "@NASA")
            EmptyZone(title = "No posts yet", message = "Pull down to refresh.", modifier = Modifier.weight(1f))
        }
    }

    // The Connection check's top: the capsule and the summary, no paragraph about Nitter above or below.
    @Composable
    private fun ConnectionCheck() {
        Column(Modifier.fillMaxSize().systemBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FloatingTopBar(title = { BarTitle("Connection check") }, navigationIcon = { BackBox() })
            Column(Modifier.padding(horizontal = 16.dp + LocalReadableInset.current)) {
                ZoneSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = androidx.compose.material3.ShapeDefaults.Large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(Modifier.padding(16.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Reading works", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        Text(
                            "7 of 9 servers responding, fastest 320 ms.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    // The 48 dp target of the other drafts' bars.
    @Composable
    private fun BackBox() {
        Box(Modifier.size(48.dp).clickable(onClick = {}), contentAlignment = Alignment.Center) {
            Icon(MtgaIcons.ArrowBack, contentDescription = "Back")
        }
    }
}
