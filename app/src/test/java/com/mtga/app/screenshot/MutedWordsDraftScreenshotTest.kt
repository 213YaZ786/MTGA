package com.mtga.app.screenshot

import androidx.activity.compose.setContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.navigation.ReadableScroll
import com.mtga.app.ui.component.MutedWordsDialog
import com.mtga.app.ui.glass.glassGround
import com.mtga.app.ui.glass.rememberGlassLook
import com.mtga.app.ui.theme.MtgaTheme
import org.robolectric.RuntimeEnvironment
import java.io.File
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mtga.app.core.model.Post
import com.mtga.app.data.mute.MutedWord
import com.mtga.app.ui.component.FoldedPost
import com.mtga.app.ui.component.MutedWordsPane
import com.mtga.app.di.appModule
import com.mtga.app.feature.settings.SettingsIcons
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.ui.component.BoldIconButton
import com.mtga.app.ui.component.DialogNameField
import com.mtga.app.ui.component.DialogPane
import com.mtga.app.ui.component.DropdownMenuGroup
import com.mtga.app.ui.component.MenuPill
import com.mtga.app.ui.component.SelectableDropdownMenuItem
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.component.QuietButton
import com.mtga.app.ui.component.SettingsActionTile
import com.mtga.app.ui.component.SettingsSectionTitle
import com.mtga.app.ui.component.SettingsSwitchTile
import com.mtga.app.ui.component.SettingsTileGrid
import com.mtga.app.ui.component.ZoneSurface
import com.mtga.app.ui.component.rememberDialogNameState
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.LocalGlassBackdrop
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
 * DRAFT for the user's yes (requests.md point 57), nothing of app/src/main changes: muted words.
 * muted_post_draft: Home's list where a post holding a muted word is folded in place, one glass row the post card's
 * width, "Show" unfolds it, as Bluesky's PostHider folds a post behind its cause and a "Show" label.
 * muted_words_dialog_draft (and _empty_draft): Bluesky's MutedWordsInner as one dialog: a field and Add, the duration
 * of the mute (Forever, 24 h, 7 days, 30 days, Bluesky's four), the list of words each with its time left and a
 * remove button, Done. muted_words_tile_draft: Settings > Reading's new tile, icon Material Symbols Rounded
 * visibility_off.
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/components/moderation/PostHider.tsx#PostHider
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/components/dialogs/MutedWords.tsx#MutedWordsInner
 * https://raw.githubusercontent.com/google/material-design-icons/master/symbols/web/visibility_off/materialsymbolsrounded/visibility_off_24px.svg#visibility_off
 * The dialog is drawn as NameFieldDraftScreenshotTest draws one: the app's DialogPane with ZoneAlertContent's layout.
 * not ported: PostHider's Link and href, the cause icon and the ModerationDetailsDialog behind it, useModerationCauseDescription,
 * the LayoutAnimation, getBlurrableFilter and the filter/disabled branches (a picture shows the folded row only);
 * MutedWordsInner's submit, the sanitizing of the value, the error text, the targets (tags and text) and the
 * "exclude following" toggle, the pending state, MutedWordsDialog and its control, MutedWordRow's renew menu and its
 * confirmation prompt, the expired state, TargetToggle (muted words here are one list, no targets)
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class MutedWordsDraftScreenshotTest : ScreenshotBase() {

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
            text = "Back from the mountains, the weather held all week. Crypto talk aside.",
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

    private val words = listOf(
        MutedWord("crypto"),
        MutedWord("spoiler alert", expiresAt = now + 6 * 24 * 60 * 60 * 1000L),
        MutedWord("election", expiresAt = now + 6 * 24 * 60 * 60 * 1000L)
    )

    @Test
    fun post() = capture("muted_post_draft") { Feed() }

    @Test
    fun postEdge() = captureEdge("muted_post_draft") { Feed() }

    @Test
    fun dialog() = capture("muted_words_dialog_draft", window = true) { Dialog(words) }

    // The dialog's window sized as a phone sizes it, as Yid's DialogRestTest does. Robolectric's window session gives a
    // WRAP_CONTENT dialog the whole display unless robolectric.windowManager.useRequestedSize is set
    // (ShadowWindowManagerGlobal's configureWindowFrames): every traversal then measured the dialog at 320 dp and again
    // at the display's width, the field's label wrapped at one and not the other, and the screen never idled at 200 %.
    // With the phone's sizing the clock runs again and Compose's own waitForIdle returns.
    // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-test/src/commonMain/kotlin/androidx/compose/ui/test/ComposeUiTest.kt#waitForIdle
    // not ported: setContent, runOnUiThread, runWithoutImplicitWait, awaitIdle, waitUntil, waitUntilNodeCount,
    // waitUntilAtLeastOneExists, waitUntilExactlyOneExists, waitUntilDoesNotExist, registerIdlingResource,
    // unregisterIdlingResource, runComposeUiTest (the compose rule gives them as they are)
    @Before
    fun useRequestedSize() {
        System.setProperty(USE_REQUESTED_SIZE, "true")
    }

    @After
    fun dropRequestedSize() {
        System.clearProperty(USE_REQUESTED_SIZE)
    }

    @Test
    fun dialogEdge() = captureEdgeWindow("muted_words_dialog_draft") { Dialog(words) }

    // The duration menu open, from MutedWordsInner's durations, through a tap on the dialog's own pill
    // https://raw.githubusercontent.com/bluesky-social/social-app/main/src/components/dialogs/MutedWords.tsx#MutedWordsInner
    // The menu's popup is a window of its own: left open at the test's end it kept laying out under the next test, which
    // never idled. The screen is emptied after the pictures, so the dialog and its popup leave with their composition.
    @Test
    fun duration() {
        capture("muted_words_duration_draft", interact = ::openDuration, window = true) { Dialog(words) }
        compose.activity.setContent { }
        compose.waitForIdle()
    }

    @Test
    fun dialogEmpty() = capture("muted_words_dialog_empty_draft", window = true) { Dialog(emptyList()) }

    @Test
    fun tile() = capture("muted_words_tile_draft") { Reading() }

    @Test
    fun tileEdge() = captureEdge("muted_words_tile_draft") { Reading() }

    // Home's list as KeepPlaceDraftScreenshotTest draws it, the second post folded.
    @Composable
    private fun Feed() {
        val look = LocalGlass.current
        val backdrop = rememberGlassBackdrop()
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop.takeIf { look != null }) {
            Box(Modifier.fillMaxSize().then(if (look != null) Modifier.glassSource(backdrop, look) else Modifier)) {
                LazyColumn(
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = LocalReadableInset.current),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(posts, key = { it.id }) { post ->
                        if (post.id == posts[1].id) FoldedPost("crypto", onShow = {})
                        else PostCard(post = post, onClick = {}, onOpenLink = {}, onDownload = {}, showStats = false, unread = false)
                    }
                }
            }
        }
    }

    // The app's own dialog, the reader kit's MutedWordsDialog as SettingsScreen opens it (requests.md point 71: the real
    // composable, no copy), over a store of its own holding [list] in the order they were added (the dialog shows the
    // newest first).
    @Composable
    private fun Dialog(list: List<MutedWord>) {
        // The context of the composition, not compose.activity: reaching the activity from inside a composition runs a
        // layout pass in the middle of one.
        val context = androidx.compose.ui.platform.LocalContext.current
        val store = remember(list) {
            val dir = File(context.filesDir,"muted-draft-${list.size}").apply { deleteRecursively(); mkdirs() }
            MutedWordStore(dir).apply { list.asReversed().forEach { addMutedWord(it.value, it.expiresAt) } }
        }
        MutedWordsDialog(store = store, timerIcon = SettingsIcons.Timer, onDismiss = {})
    }

    // The duration pill, through its own OnClick action (the rows' "Forever" text is no button), as Compose's testing
    // guide acts on a node found by its text:
    // https://developer.android.com/develop/ui/compose/testing/interactions
    private fun openDuration() {
        compose.onNode(hasText("Forever") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    // ScreenshotBase's captureEdge with the window's capture, since the dialog is a window of its own (onRoot finds two
    // roots): 200 % text and a 360 dp phone, by day, qualifiers and font put back after. The font scale as
    // captureRoboImage sets it, the device by qualifiers as captureMultiDevice:
    // https://github.com/takahirom/roborazzi/blob/main/roborazzi-compose/src/main/java/com/github/takahirom/roborazzi/RoborazziCompose.kt#captureRoboImage
    // https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiDevice
    // not ported: captureRoboImage's own composition and captureMultiDevice's DefaultTestDevices (ScreenshotBase's sizes)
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

    @Composable
    private fun Reading() {
        val tiles = listOf(
            SettingsSwitchTile(
                id = "nitter", name = "Share as Nitter", title = "Share links as Nitter", icon = MtgaIcons.Share,
                summary = "Links that open without X",
                checked = false, onChange = {}
            ),
            SettingsSwitchTile(
                id = "keepPlace", name = "Keep my place", title = "Keep my place", icon = MtgaIcons.Bookmark,
                summary = "Home opens where you left it",
                checked = true, onChange = {}
            ),
            SettingsActionTile(
                id = "mutedWords", name = "Muted words", title = "Muted words", icon = MtgaIcons.VisibilityOff,
                value = "3 words", summary = "3 words", onClick = {}
            )
        )
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = LocalReadableInset.current)) {
            SettingsSectionTitle("Reading")
            SettingsTileGrid(tiles)
        }
    }

    // Material Symbols Rounded visibility_off: the svg's viewBox is "0 -960 960 960", so the path is moved down by 960.
    private val VisibilityOff: ImageVector by lazy {
        val pathData = "M607-627q29 29 42.5 66t9.5 76q0 15-11 25.5T622-449q-15 0-25.5-10.5T586-485q5-26-3-50t-25-41q-17-17-41-26t-51-4q-15 0-25.5-11T430-643q0-15 10.5-25.5T466-679q38-4 75 9.5t66 42.5Zm-127-93q-19 0-37 1.5t-36 5.5q-17 3-30.5-5T358-742q-5-16 3.5-31t24.5-18q23-5 46.5-7t47.5-2q137 0 250.5 72T904-534q4 8 6 16.5t2 17.5q0 9-1.5 17.5T905-466q-18 40-44.5 75T802-327q-12 11-28 9t-26-16q-10-14-8.5-30.5T753-392q24-23 44-50t35-58q-50-101-144.5-160.5T480-720Zm0 520q-134 0-245-72.5T60-463q-5-8-7.5-17.5T50-500q0-10 2-19t7-18q20-40 46.5-76.5T166-680l-83-84q-11-12-10.5-28.5T84-820q11-11 28-11t28 11l680 680q11 11 11.5 27.5T820-84q-11 11-28 11t-28-11L624-222q-35 11-71 16.5t-73 5.5ZM222-624q-29 26-53 57t-41 67q50 101 144.5 160.5T480-280q20 0 39-2.5t39-5.5l-36-38q-11 3-21 4.5t-21 1.5q-75 0-127.5-52.5T300-500q0-11 1.5-21t4.5-21l-84-82Zm319 93Zm-151 75Z"
        ImageVector.Builder("VisibilityOff", 24.dp, 24.dp, viewportWidth = 960f, viewportHeight = 960f)
            .addGroup(translationY = 960f)
            .addPath(pathData = PathParser().parsePathString(pathData).toNodes(), fill = SolidColor(Color.Black))
            .clearGroup()
            .build()
    }
}

private const val USE_REQUESTED_SIZE = "robolectric.windowManager.useRequestedSize"
