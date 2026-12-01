package com.mtga.app.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Post
import com.mtga.app.di.appModule
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.component.ScrollUpButton
import com.mtga.app.ui.component.SettingsSectionTitle
import com.mtga.app.ui.component.SettingsSwitchTile
import com.mtga.app.ui.component.SettingsTileGrid
import com.mtga.app.ui.component.boldBorder
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.LocalGlassBackdrop
import com.mtga.app.ui.glass.glassFloating
import com.mtga.app.ui.glass.glassSource
import com.mtga.app.ui.glass.rememberGlassBackdrop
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
 * DRAFT for the user's yes (requests.md point 54), nothing of app/src/main changes: keeping the reader's place.
 * keep_place_now is today's ScrollUpButton (a bare arrow, TimelineScreen.kt:468-475) over four real PostCards, two of
 * them unread. keep_place_draft turns the button into a capsule when posts wait above: the arrow, then "12 new"
 * (keep_place_draft_one: "1 new"). keep_place_settings_draft adds the switch "Keep my place" to Reading.
 * The capsule is the kit's FloatingRoundButton (the same glass Surface), laid as Material 3's extended FAB lays icon and
 * label: a Row, 16 dp at the start, 24 dp icon, 12 dp, the label, 20 dp at the end, 48 dp high at least:
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/FloatingActionButton.kt#ExtendedFloatingActionButton
 * and the Surface is the app's
 * https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/ui/component/ScrollUpButton.kt#FloatingRoundButton
 * The Settings icon for "Keep my place" is MtgaIcons.Home (the feed it keeps), the closest existing one.
 * not ported: ExtendedFloatingActionButton's expand animation, elevation and FAB colours, its content slot (the label is
 * fixed), FloatingRoundButton's haptic and click (nothing is tapped in a picture), TimelineScreen's list state, paging,
 * pull to refresh and footer (the list is four fixed cards), the Settings screen's frame and its other tiles
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class KeepPlaceDraftScreenshotTest : ScreenshotBase() {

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

    private val now = FIXED_NOW

    private val posts = listOf(
        Post(
            id = "1850000000000000011", authorHandle = "NASA", authorName = "NASA",
            text = "Artemis crews trained in the lab today. A good day for the whole team.",
            publishedAtMillis = now - 20 * 60 * 1000,
            permalink = "https://x.com/NASA/status/1850000000000000011"
        ),
        Post(
            id = "1850000000000000012", authorHandle = "marie_k", authorName = "Marie K",
            text = "Back from the mountains, the weather held all week.",
            publishedAtMillis = now - 2 * 60 * 60 * 1000,
            permalink = "https://x.com/marie_k/status/1850000000000000012"
        ),
        Post(
            id = "1850000000000000013", authorHandle = "github", authorName = "GitHub",
            text = "A good week for the people building in the open. Thank you to every maintainer.",
            publishedAtMillis = now - 5 * 60 * 60 * 1000,
            permalink = "https://x.com/github/status/1850000000000000013"
        ),
        Post(
            id = "1850000000000000014", authorHandle = "ada_l", authorName = "Ada L",
            text = "Notes from the reading group: three papers, one long argument about caches.",
            publishedAtMillis = now - 9 * 60 * 60 * 1000,
            permalink = "https://x.com/ada_l/status/1850000000000000014"
        )
    )

    // Two unread (NewDot), two read.
    private val unreadIds = setOf(posts[0].id, posts[1].id)

    @Test
    fun now() = capture("keep_place_now") {
        Feed { ScrollUpButton(visible = true, icon = MtgaIcons.ArrowUp, onClick = {}, modifier = it) }
    }

    @Test
    fun draft() = capture("keep_place_draft") { Feed { NewPostsCapsule("12 new", "12 new posts above, back to the top", it) } }

    @Test
    fun edge() = captureEdge("keep_place_draft") { Feed { NewPostsCapsule("12 new", "12 new posts above, back to the top", it) } }

    @Test
    fun one() = capture("keep_place_draft_one") { Feed { NewPostsCapsule("1 new", "1 new post above, back to the top", it) } }

    // Reading's tiles: today's switch and the new one.
    @Test
    fun settings() = capture("keep_place_settings_draft") { Reading() }

    @Test
    fun settingsEdge() = captureEdge("keep_place_settings_draft") { Reading() }

    // The list as TimelineScreen draws it, recorded as the glass backdrop, the button over it at the bottom end with
    // the padding of TimelineScreen.kt:468-475 (no dock here).
    @Composable
    private fun Feed(button: @Composable (Modifier) -> Unit) {
        val look = LocalGlass.current
        val backdrop = rememberGlassBackdrop()
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop.takeIf { look != null }) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().then(if (look != null) Modifier.glassSource(backdrop, look) else Modifier)) {
                    LazyColumn(
                        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = LocalReadableInset.current),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(posts, key = { it.id }) { post ->
                            PostCard(
                                post = post, onClick = {}, onOpenLink = {}, onDownload = {},
                                showStats = false, unread = post.id in unreadIds
                            )
                        }
                    }
                }
                button(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp + LocalReadableInset.current, bottom = 16.dp)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                )
            }
        }
    }

    // FloatingRoundButton's Surface with the extended FAB's Row.
    @Composable
    private fun NewPostsCapsule(label: String, description: String, modifier: Modifier) {
        // The real button, as TimelineScreen calls it with a text.
        ScrollUpButton(visible = true, icon = MtgaIcons.ArrowUp, onClick = {}, modifier = modifier, text = label, label = description)
    }

    @Composable
    private fun Reading() {
        val tiles = listOf(
            SettingsSwitchTile(
                id = "nitter", name = "Share as Nitter", title = "Share links as Nitter", icon = MtgaIcons.Share,
                summary = "Share and Copy link use your first enabled server instead of x.com, " +
                    "so the link opens without X. \"Open on X\" still opens X.",
                checked = false, onChange = {}
            ),
            SettingsSwitchTile(
                id = "keepPlace", name = "Keep my place", title = "Keep my place", icon = MtgaIcons.Home,
                summary = "Home opens where you left it.",
                checked = true, onChange = {}
            )
        )
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = LocalReadableInset.current)) {
            SettingsSectionTitle("Reading")
            SettingsTileGrid(tiles) {}
        }
    }
}
