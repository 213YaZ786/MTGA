package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.LinkCard
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Poll
import com.mtga.app.core.model.PollOption
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostKind
import com.mtga.app.core.model.PostStats
import com.mtga.app.di.appModule
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.component.ZoneSurface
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
 * DRAFT for the user's yes (requests.md point 61), nothing of app/src/main changes: no text under 14 sp. The type scale
 * is Material 3's (Typography.kt#Typography) as MTGA's Type.kt sets it, with the proposed change made inside the test by
 * Typography.copy: bodySmall takes bodyMedium's size and line height, labelSmall and labelMedium take labelLarge's, every
 * weight kept. Drawn with the real PostCard (a repost with its context line, a video placeholder, counts; a post with a
 * link card holding its host and description; a post with a poll) and faithful copies of two private pieces: an Activity
 * log entry (DebugLogScreen.kt:134-170) and a Folders card with its count (FoldersScreen.kt).
 * Pictures: text_size_cards_now and text_size_cards_draft, text_size_poll_now and text_size_poll_draft, text_size_small_now
 * and text_size_small_draft (phone and tablet, light and dark), with _edge_font200 and _edge_narrow for the drafts.
 * Ported from PostCardMarksDraftScreenshotTest (its Koin start and its sample posts):
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/PostCardMarksDraftScreenshotTest.kt#PostCardMarksDraftScreenshotTest
 * Typography: https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Typography.kt#Typography
 * not ported: Typography's other members (its deprecated styles, the emphasized set, copy's unchanged parameters), the
 * marks (Like, Archive) of PostCardMarksDraftScreenshotTest
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class TextSizeDraftScreenshotTest : ScreenshotBase() {

    @Before
    fun startKoinOnce() {
        startKoin {
            androidContext(compose.activity.applicationContext)
            modules(appModule)
        }
    }

    @After
    fun stopKoinAgain() = stopKoin()

    // A pinned repost: the context line, a video placeholder with its badge, the counts.
    private val repost = Post(
        id = "1850000000000000001", authorHandle = "NASA", authorName = "NASA", relatedHandle = "esa",
        kind = PostKind.REPOST, isPinned = true,
        text = "The crew finished their spacewalk today.",
        publishedAtMillis = FIXED_NOW - 2 * 60 * 60 * 1000,
        permalink = "https://x.com/NASA/status/1850000000000000001",
        media = listOf(MediaItem("https://pbs.twimg.com/example.jpg", "https://video.twimg.com/example.mp4", MediaType.VIDEO, durationLabel = "0:42")),
        // Read by X as not sensitive, so its media show (requests.md point 75).
        sensitive = false,
        stats = PostStats(replies = 128, reposts = 412, likes = 9_300, views = 1_200_000)
    )

    // A link post: the card with its host and its description.
    private val linked = Post(
        id = "1850000000000000002", authorHandle = "GrapheneOS", authorName = "GrapheneOS",
        text = "Release notes for the latest build",
        publishedAtMillis = FIXED_NOW - 26 * 60 * 60 * 1000,
        permalink = "https://x.com/GrapheneOS/status/1850000000000000002",
        card = LinkCard(
            title = "2026112800 release", description = "Security fixes, a new camera mode and the November patches.",
            destination = "grapheneos.org", imageUrl = null, url = "https://grapheneos.org/releases", large = false
        ),
        stats = PostStats(replies = 41, reposts = 97, likes = 2_100)
    )

    // A poll with its votes and status line.
    private val polled = Post(
        id = "1850000000000000003", authorHandle = "github", authorName = "GitHub",
        text = "Which editor do you open first?",
        publishedAtMillis = FIXED_NOW - 3 * 24 * 60 * 60 * 1000,
        permalink = "https://x.com/github/status/1850000000000000003",
        poll = Poll(
            options = listOf(PollOption("Neovim", 41, leader = true), PollOption("VS Code", 38), PollOption("Zed", 21)),
            votes = 1_234, status = "Final results"
        ),
        stats = PostStats(replies = 20, reposts = 64, likes = 1_450)
    )

    @Test
    fun cardsNow() = capture("text_size_cards_now") { Cards() }

    @Test
    fun cardsDraft() = capture("text_size_cards_draft") { Proposed { Cards() } }

    @Test
    fun cardsDraftEdge() = captureEdge("text_size_cards_draft") { Proposed { Cards() } }

    @Test
    fun pollNow() = capture("text_size_poll_now") { PollCard() }

    @Test
    fun pollDraft() = capture("text_size_poll_draft") { Proposed { PollCard() } }

    @Test
    fun pollDraftEdge() = captureEdge("text_size_poll_draft") { Proposed { PollCard() } }

    @Test
    fun smallNow() = capture("text_size_small_now") { Small() }

    @Test
    fun smallDraft() = capture("text_size_small_draft") { Proposed { Small() } }

    @Test
    fun smallDraftEdge() = captureEdge("text_size_small_draft") { Proposed { Small() } }

    // The scale with the three small styles raised: size and line height of the one above, weight kept.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Typography.kt#Typography
    @Composable
    private fun Proposed(content: @Composable () -> Unit) {
        val now: Typography = MaterialTheme.typography
        val proposed = now.copy(
            bodySmall = now.bodySmall.copy(fontSize = now.bodyMedium.fontSize, lineHeight = now.bodyMedium.lineHeight),
            labelMedium = now.labelMedium.copy(fontSize = now.labelLarge.fontSize, lineHeight = now.labelLarge.lineHeight),
            labelSmall = now.labelSmall.copy(fontSize = now.labelLarge.fontSize, lineHeight = now.labelLarge.lineHeight)
        )
        MaterialTheme(colorScheme = MaterialTheme.colorScheme, shapes = MaterialTheme.shapes, typography = proposed, content = content)
    }

    @Composable
    private fun Cards() {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp + LocalReadableInset.current),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PostCard(post = repost, onClick = {}, onOpenLink = {}, onDownload = {})
            PostCard(post = linked, onClick = {}, onOpenLink = {}, onDownload = {})
        }
    }

    @Composable
    // A single card as PostCardMarksDraftScreenshotTest lays its cards out:
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/test/java/com/mtga/app/screenshot/PostCardMarksDraftScreenshotTest.kt#PostCardMarksDraftScreenshotTest
    private fun PollCard() {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp + LocalReadableInset.current).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PostCard(post = polled, onClick = {}, onOpenLink = {}, onDownload = {})
        }
    }

    // An Activity log entry and a Folders card, as DebugLogScreen and FoldersScreen draw them.
    @Composable
    private fun Small() {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp + LocalReadableInset.current),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ZoneSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = ShapeDefaults.Large,
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("12:00:48  PAGE  ok", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "https://x.com/NASA",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "http 200, 2140ms, 412880 bytes",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("20 posts read", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                }
            }
            ZoneSurface(shape = ShapeDefaults.ExtraLarge, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("News", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "3 accounts",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BoldButton(onClick = {}) { Text("Rename") }
                    BoldButton(onClick = {}) { Text("Open") }
                }
            }
        }
    }
}
