package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.PostStats
import com.mtga.app.feature.feed.ProfileHeaderMetrics
import com.mtga.app.feature.post.StatsLine
import com.mtga.app.ui.component.Avatar
import com.mtga.app.ui.component.ZoneSurface
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * DRAFT for the user's yes (requests.md points 52 and 53), nothing of app/src/main changes.
 * Point 52: the profile header's metrics line. counts_metrics_now is ProfileHeader.kt:358-381 with its fixed words;
 * counts_metrics_draft takes the word from the raw count, as Metrics.tsx does with plural().
 * Point 53: the opened post's main card. counts_post_now has the two HorizontalDivider around the counts
 * (PostDetailScreen.kt:477 and :479); counts_post_draft has none, the counts set apart by the column's own 12 dp.
 * Ported from
 * https://github.com/bluesky-social/social-app/blob/main/src/screens/Profile/Header/Metrics.tsx#ProfileHeaderMetrics
 * (followers, following, posts on one line, plural() on each word) and
 * https://github.com/bluesky-social/social-app/blob/main/src/screens/PostThread/components/ThreadItemAnchor.tsx#ThreadItemAnchor
 * (the anchor post's counts, with no line around them).
 * ProfileHeaderMetrics, MetricsItem, StatsLine and the post card's column are private in main, so all of them are
 * copies here, both variants of each. The card is the column of PostDetailScreen.kt:372-480 with the header, the text,
 * the date, the counts and the buttons.
 * not ported: Metrics.tsx's i18n (the draft's plural is a plain when on the count), its navigation links and
 * labels (the draft only draws), ThreadItemAnchor's avatar press, labels, translation, embeds and its other counts
 * (quotes, bookmarks) and action row.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class CountsDraftScreenshotTest : ScreenshotBase() {

    // Each sample: the raw count and its compact text, as the header receives them.
    private val samples = listOf(
        listOf(1L to "1", 1L to "1", 1L to "1"),
        listOf(2_400L to "2.4K", 312L to "312", 1_284L to "1,284")
    )

    // plural() of Metrics.tsx: one, else other.
    private fun word(count: Long, one: String, other: String) = if (count == 1L) one else other

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Metrics(proposed: Boolean) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // The proposed variant is the real ProfileHeaderMetrics, the raw counts as the header gets them.
            if (proposed) samples.forEach { (followers, following, posts) ->
                ProfileHeaderMetrics(followers.first, following.first, posts.first)
            } else samples.forEach { (followers, following, posts) ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MetricsItem(followers.second, if (proposed) word(followers.first, "follower", "followers") else "followers")
                    MetricsItem(following.second, "following")
                    MetricsItem(posts.second, if (proposed) word(posts.first, "post", "posts") else "posts")
                }
            }
        }
    }

    @Composable
    private fun MetricsItem(primaryText: String, secondaryText: String) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("$primaryText ") }
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(secondaryText) }
            },
            style = MaterialTheme.typography.bodyMedium
        )
    }

    // Today's StatsLine, copied from PostDetailScreen.kt (before point 53), for the "now" picture only; the card's
    // counts lay out in ThreadItemAnchor.tsx
    // https://github.com/bluesky-social/social-app/blob/main/src/screens/PostThread/components/ThreadItemAnchor.tsx#ThreadItemAnchor
    @Composable
    private fun TodayStatsLine(parts: List<String>) {
        Text(
            parts.joinToString("   "),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun MainCard(lines: Boolean, stats: PostStats = PostStats(12, 340, 2_400, 58_000)) {
        ZoneSurface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            shape = ShapeDefaults.ExtraLarge
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Avatar(url = null, name = "NASA", size = 48.dp)
                    Column {
                        Text("NASA", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("@NASA", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    "Artemis crews trained in the lab today. Thank you to everyone who followed along.",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    "Nov 8, 2026, 10:00 AM",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (lines) HorizontalDivider()
                // Today's line is the copy below, the proposed one is the real StatsLine.
                if (lines) TodayStatsLine(listOf("12 replies", "340 reposts", "2.4K likes", "58K views")) else StatsLine(stats)
                if (lines) HorizontalDivider()
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Open on X", fontWeight = FontWeight.Bold)
                    Text("Share", fontWeight = FontWeight.Bold)
                    Text("Copy link", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    @Test
    fun metricsNow() = capture("counts_metrics_now") { Metrics(proposed = false) }

    @Test
    fun metricsDraft() {
        capture("counts_metrics_draft") { Metrics(proposed = true) }
        captureEdge("counts_metrics_draft") { Metrics(proposed = true) }
    }

    @Test
    fun postNow() = capture("counts_post_now") { MainCard(lines = true) }

    // Every count at 1: "1 reply", "1 repost", "1 like", "1 view", as ThreadItemAnchor.tsx's plural() reads them.
    // https://github.com/bluesky-social/social-app/blob/main/src/screens/PostThread/components/ThreadItemAnchor.tsx#ThreadItemAnchor
    @Test
    fun postDraftOnes() = capture("counts_post_draft_ones") { MainCard(lines = false, stats = PostStats(1, 1, 1, 1)) }

    @Test
    fun postDraft() {
        capture("counts_post_draft") { MainCard(lines = false) }
        captureEdge("counts_post_draft") { MainCard(lines = false) }
    }
}
