package com.mtga.app.ui.component

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mtga.app.core.link.ProcessTextIntentActionsHandler
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.Post
import com.mtga.app.data.marks.PostMarks
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/**
 * A long press on a post opens the suite's long press menu (HoldMenu, SMS's
 * message menu): the post lifts out of the feed over the blurred screen and
 * a pane of glass under it offers like, archive, share, copy text when the
 * post has words, copy link, translate (Language does it), and save media when the post has some. Likes and archives stay on the phone, see PostMarks. A
 * new like plays SparkButton's star over the card once the menu has closed.
 *
 * The post card puts [tracker] on the zone it draws, calls [open] on a long
 * press, and places [PostActionsOverlay] in the same box, giving it the
 * zone again without its click handlers.
 */
@Stable
class PostActions internal constructor(
    val post: Post,
    private val marks: PostMarks,
    private val onDownload: (MediaItem) -> Unit,
    private val context: Context,
    private val haptics: Haptics,
    internal val sparkState: SparkButtonState
) {
    internal var menuOpen by mutableStateOf(false)
    /** The zone's place in its window, which HoldMenu lifts the copy from. */
    internal var bounds by mutableStateOf(Rect.Zero)
    /** Set when the post becomes liked, cleared when the star has finished. */
    internal var burst by mutableStateOf(false)
    /** The star inside the burst: it leaves (scale and fade) before the burst ends. */
    internal var starVisible by mutableStateOf(false)

    // The way SMS's ThreadScreen.kt hides a held message while its menu is open (onGloballyPositioned,
    // graphicsLayer alpha): https://github.com/213YaZ786/SMS/blob/main/app/src/main/java/com/yaz/sms/feature/thread/ThreadScreen.kt
    val tracker: Modifier = Modifier
        .onGloballyPositioned { bounds = it.boundsInWindow() }
        .graphicsLayer { alpha = if (menuOpen) 0f else 1f }

    fun open() {
        haptics.firm()
        processText = if (canCopyText) ProcessTextIntentActionsHandler(context) else null
        menuOpen = true
    }

    // HoldMenu closes before it runs an action, so the burst starts on a card that is back in place.
    internal fun like() {
        if (!marks.marks.value.isLiked(post.id)) {
            burst = true
            starVisible = true
            sparkState.animate()
        }
        marks.toggleLike(post)
    }

    internal fun archive() = marks.toggleArchive(post)

    internal fun share() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, post.permalink)
        }
        runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Whether the post has words to copy: a picture alone has none. */
    internal val canCopyText: Boolean get() = post.text.isNotBlank()

    // The post's words, whole, to the clipboard, as Bluesky's post menu does (its Clipboard.setStringAsync).
    // Android 13 and later show the copy themselves, so no toast of ours over it.
    // https://raw.githubusercontent.com/bluesky-social/social-app/main/src/components/PostControls/PostMenu/PostMenuItems.tsx#onCopyPostText
    // not ported: onBlockAuthor, onDeletePost, onHidePost, onLabelReply, onMuteAuthor, onPressPin (platform: public pages without an account)
    // not ported: onPressShowLess, onPressShowMore, onReportMisclassification, onSignIn (platform: public pages without an account)
    // not ported: onToggleQuotePostAttachment, onToggleReplyVisibility, onToggleThreadMute (platform: public pages without an account)
    // not ported: onPressHideTranslation (platform: the translation shows in Language)
    // not ported: onToggleWordsAndTagsMute (in shared/reader/main/ui/component/MutedWordsDialog.kt.tpl#MutedWordsDialog)
    // not ported: PostMenuItems (in shared/reader/main/ui/component/PostActions.kt.tpl#PostActionsOverlay)
    internal fun onCopyPostText() = setClipboard("Post text", post.text)

    internal fun onCopyLink() = setClipboard("Post link", post.permalink)

    private fun setClipboard(label: String, str: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, str))
    }

    // Looked up as the menu opens, once: Language may have been installed since the last time.
    private var processText: ProcessTextIntentActionsHandler? = null

    /** Whether "Translate" has words to send and somewhere to send them, Language or its page in Store. */
    internal val canTranslate: Boolean get() = processText?.canProcessText == true

    /**
     * The post's words to Language, by the way Android's selection menu takes.
     * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/widget/Editor.java#fireIntent
     */
    internal fun onPressTranslate() {
        processText?.performAction(post.text)
    }

    internal val canSave: Boolean get() = post.media.isNotEmpty()

    internal fun save() = post.media.forEach(onDownload)
}

@Composable
fun rememberPostActions(post: Post, onDownload: (MediaItem) -> Unit): PostActions {
    val marks: PostMarks = koinInject()
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val sparkState = rememberSparkButtonState()
    return remember(post.id, post) { PostActions(post, marks, onDownload, context, haptics, sparkState) }
}

// How a caller opens HoldMenu, from SMS's ThreadScreen.kt around line 1969:
// https://github.com/213YaZ786/SMS/blob/main/app/src/main/java/com/yaz/sms/feature/thread/ThreadScreen.kt
// The star is Tusky's favourite button, connyduck/sparkbutton through SparkButton.
@Composable
fun BoxScope.PostActionsOverlay(actions: PostActions, held: @Composable () -> Unit) {
    val marks: PostMarks = koinInject()
    val state by marks.marks.collectAsState()

    if (actions.menuOpen) {
        val liked = state.isLiked(actions.post.id)
        val archived = state.isArchived(actions.post.id)
        HoldMenu(
            bounds = actions.bounds,
            actions = listOfNotNull(
                HoldAction(ActionIcons.star, if (liked) "Unlike" else "Like", run = actions::like),
                HoldAction(ActionIcons.archive, if (archived) "Unarchive" else "Archive", run = actions::archive),
                HoldAction(ActionIcons.share, "Share", run = actions::share),
                if (actions.canCopyText) HoldAction(ActionIcons.ContentCopy, "Copy text", run = actions::onCopyPostText) else null,
                HoldAction(ActionIcons.Link, "Copy link", run = actions::onCopyLink),
                if (actions.canTranslate) HoldAction(ActionIcons.Translate, "Translate", run = actions::onPressTranslate) else null,
                if (actions.canSave) HoldAction(ActionIcons.save, "Save media", run = actions::save) else null
            ),
            onDismiss = { actions.menuOpen = false },
            held = held
        )
    }

    // SparkButton has no end callback, so the star is removed after the length of its keyframes,
    // https://github.com/connyduck/sparkbutton/blob/main/sparkbutton-compose/src/main/kotlin/at/connyduck/sparkbutton/compose/SparkButton.kt#SparkButton
    LaunchedEffect(actions.burst) {
        if (actions.burst) {
            // The star goes (scaleOut and fadeOut) STAR_EXIT_MILLIS before the burst is removed.
            delay(SPARK_DURATION_MILLIS - STAR_EXIT_MILLIS)
            actions.starVisible = false
            delay(STAR_EXIT_MILLIS)
            actions.burst = false
        }
    }

    // Instagram's double tap heart plays over the post itself, centred, so the star does too.
    // The state's animate() starts the animation from code, as the library's SparkButtonState allows
    // (same file, #SparkButtonState). The star is tinted with the theme's tertiary, the sparks go from tertiary to primary
    // (Material 3 roles, no fixed colour). It stays enabled: the
    // library draws a disabled button at 0.38 alpha, star and sparks included, and it is only on screen
    // for the burst's second, its click doing nothing.
    if (actions.burst) {
        SparkButton(
            onClick = {},
            modifier = Modifier.align(Alignment.Center),
            animateOnClick = false,
            enabled = true,
            state = actions.sparkState,
            primaryColor = MaterialTheme.colorScheme.tertiary,
            secondaryColor = MaterialTheme.colorScheme.primary
        ) {
            // https://github.com/androidx/androidx/blob/androidx-main/compose/animation/animation/samples/src/main/java/androidx/compose/animation/samples/AnimatedVisibilitySamples.kt#AnimatedVisibilityWithBooleanVisibleParamNoReceiver
            // The star on the theme's scheme: its size on fastSpatialSpec, its opacity on fastEffectsSpec.
            // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
            // not ported: expressive (platform: the app's theme supplies it)
            val motion = MaterialTheme.motionScheme
            AnimatedVisibility(
                visible = actions.starVisible,
                enter = scaleIn(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
                exit = fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.fastSpatialSpec())
            ) {
                Image(
                    imageVector = ActionIcons.star,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.tertiary)
                )
            }
        }
    }
}

private const val STAR_EXIT_MILLIS = 250L

/** The menu's icons, drawn here so every app has the same ones. */
private object ActionIcons {
    val star by lazy { icon("Star", "M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z") }
    val archive by lazy {
        icon(
            "Archive",
            "M20.54,5.23l-1.39,-1.68C18.88,3.21 18.47,3 18,3H6c-0.47,0 -0.88,0.21 -1.16,0.55L3.46,5.23" +
                "C3.17,5.57 3,6.02 3,6.5V19c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V6.5c0,-0.48 -0.17,-0.93 -0.46,-1.27z" +
                "M12,17.5L6.5,12H10v-2h4v2h3.5L12,17.5zM5.12,5l0.81,-1h12l0.94,1H5.12z"
        )
    }
    val share by lazy {
        icon(
            "Share",
            "M18,16.08c-0.76,0 -1.44,0.3 -1.96,0.77L8.91,12.7c0.05,-0.23 0.09,-0.46 0.09,-0.7" +
                "s-0.04,-0.47 -0.09,-0.7l7.05,-4.11c0.54,0.5 1.25,0.81 2.04,0.81 1.66,0 3,-1.34 3,-3" +
                "s-1.34,-3 -3,-3 -3,1.34 -3,3c0,0.24 0.04,0.47 0.09,0.7L8.04,9.81C7.5,9.31 6.79,9 6,9" +
                "c-1.66,0 -3,1.34 -3,3s1.34,3 3,3c0.79,0 1.5,-0.31 2.04,-0.81l7.12,4.16" +
                "c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.61 1.31,2.92 2.92,2.92 1.61,0 2.92,-1.31 2.92,-2.92" +
                "s-1.31,-2.92 -2.92,-2.92z"
        )
    }
    val save by lazy { icon("Save", "M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z") }

    // Material Symbols Rounded "content_copy" and "link", viewport 960, built as GlassMenu's ChevronRight.
    // https://raw.githubusercontent.com/213YaZ786/Contacts/main/app/src/main/java/com/yaz/contacts/ui/component/GlassMenu.kt#ChevronRight
    // The path data: https://github.com/google/material-design-icons/blob/master/symbols/android/content_copy/materialsymbolsrounded/content_copy_24px.xml
    val ContentCopy: ImageVector by lazy {
        val pathData = "M360,720Q327,720 303.5,696.5Q280,673 280,640L280,160Q280,127 303.5,103.5Q327,80 360,80L720,80Q753,80 776.5,103.5Q800,127 800,160L800,640Q800,673 776.5,696.5Q753,720 720,720L360,720Z" +
            "M360,640L720,640Q720,640 720,640Q720,640 720,640L720,160Q720,160 720,160Q720,160 720,160L360,160Q360,160 360,160Q360,160 360,160L360,640Q360,640 360,640Q360,640 360,640Z" +
            "M200,880Q167,880 143.5,856.5Q120,833 120,800L120,280Q120,263 131.5,251.5Q143,240 160,240Q177,240 188.5,251.5Q200,263 200,280L200,800Q200,800 200,800Q200,800 200,800L600,800Q617,800 628.5,811.5Q640,823 640,840Q640,857 628.5,868.5Q617,880 600,880L200,880Z" +
            "M360,640Q360,640 360,640Q360,640 360,640L360,160Q360,160 360,160Q360,160 360,160L360,160Q360,160 360,160Q360,160 360,160L360,640Q360,640 360,640Q360,640 360,640L360,640Z"
        ImageVector.Builder("ContentCopy", 24.dp, 24.dp, viewportWidth = 960f, viewportHeight = 960f, autoMirror = true)
            .addPath(pathData = PathParser().parsePathString(pathData).toNodes(), fill = SolidColor(Color.White))
            .build()
    }

    // https://github.com/google/material-design-icons/blob/master/symbols/android/link/materialsymbolsrounded/link_24px.xml
    val Link: ImageVector by lazy {
        val pathData = "M280,680Q197,680 138.5,621.5Q80,563 80,480Q80,397 138.5,338.5Q197,280 280,280L400,280Q417,280 428.5,291.5" +
            "Q440,303 440,320Q440,337 428.5,348.5Q417,360 400,360L280,360Q230,360 195,395Q160,430 160,480Q160,530 195,565" +
            "Q230,600 280,600L400,600Q417,600 428.5,611.5Q440,623 440,640Q440,657 428.5,668.5Q417,680 400,680L280,680Z" +
            "M360,520Q343,520 331.5,508.5Q320,497 320,480Q320,463 331.5,451.5Q343,440 360,440L600,440Q617,440 628.5,451.5" +
            "Q640,463 640,480Q640,497 628.5,508.5Q617,520 600,520L360,520Z" +
            "M560,680Q543,680 531.5,668.5Q520,657 520,640Q520,623 531.5,611.5Q543,600 560,600L680,600Q730,600 765,565" +
            "Q800,530 800,480Q800,430 765,395Q730,360 680,360L560,360Q543,360 531.5,348.5Q520,337 520,320Q520,303 531.5,291.5" +
            "Q543,280 560,280L680,280Q763,280 821.5,338.5Q880,397 880,480Q880,563 821.5,621.5Q763,680 680,680L560,680Z"
        ImageVector.Builder("Link", 24.dp, 24.dp, viewportWidth = 960f, viewportHeight = 960f)
            .addPath(pathData = PathParser().parsePathString(pathData).toNodes(), fill = SolidColor(Color.White))
            .build()
    }

    // https://github.com/google/material-design-icons/blob/master/symbols/android/translate/materialsymbolsrounded/translate_24px.xml
    val Translate: ImageVector by lazy {
        val pathData = "M603,758L569,855Q565,866 555,873Q545,880 533,880Q513,880 500.5,863.5Q488,847 496,827L648,425Q653,414 663,407" +
            "Q673,400 685,400L715,400Q727,400 737,407Q747,414 752,425L904,828Q912,847 900,863.5Q888,880 868,880Q855,880 845.5,873" +
            "Q836,866 831,854L797,758L603,758ZM362,559L188,732Q177,743 160.5,743.5Q144,744 132,732Q121,721 121,704Q121,687 132,676" +
            "L306,502Q271,467 242.5,422Q214,377 190,320L274,320Q294,359 314,388Q334,417 362,446Q395,413 430.5,353.5Q466,294 484,240" +
            "L80,240Q63,240 51.5,228.5Q40,217 40,200Q40,183 51.5,171.5Q63,160 80,160L320,160L320,120Q320,103 331.5,91.5Q343,80 360,80" +
            "Q377,80 388.5,91.5Q400,103 400,120L400,160L640,160Q657,160 668.5,171.5Q680,183 680,200Q680,217 668.5,228.5Q657,240 640,240" +
            "L564,240Q543,312 501,388Q459,464 418,504L514,602L484,684L362,559ZM628,688L772,688L700,484L628,688Z"
        ImageVector.Builder("Translate", 24.dp, 24.dp, viewportWidth = 960f, viewportHeight = 960f)
            .addPath(pathData = PathParser().parsePathString(pathData).toNodes(), fill = SolidColor(Color.White))
            .build()
    }

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(pathData = PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black))
        }.build()
}
