package com.mtga.app.feature.post

import com.mtga.app.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.graphics.Color
import com.mtga.app.ui.component.RejectOnFailure
import androidx.compose.foundation.lazy.LazyListState
import com.mtga.app.ui.component.LoadingMark
import com.mtga.app.ui.component.plus
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.ui.component.BoldIconButton
import com.mtga.app.ui.component.FloatingFrame
import com.mtga.app.ui.component.PageGutter
import com.mtga.app.ui.component.StatsRow
import com.mtga.app.ui.component.navigationBarBottom
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.PostCard
import com.mtga.app.core.common.present
import com.mtga.app.core.common.ChallengeKind
import com.mtga.app.core.common.AppError
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ShapeDefaults
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mtga.app.core.media.MediaDownloader
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.core.link.LinkRouter
import com.mtga.app.core.link.ShareLink
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.core.model.RankingMode
import com.mtga.app.data.fxtwitter.FxTwitterSource
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.feature.media.MediaViewer
import com.mtga.app.ui.component.DropdownMenuGroup
import com.mtga.app.ui.component.FeedFooter
import com.mtga.app.ui.component.GlassMenu
import com.mtga.app.ui.component.ListFooter
import com.mtga.app.ui.component.MenuPill
import com.mtga.app.ui.component.MutedPost
import com.mtga.app.ui.component.SelectableDropdownMenuItem
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.component.Avatar
import com.mtga.app.ui.component.ContextLine
import com.mtga.app.ui.component.LinkCardBlock
import com.mtga.app.ui.component.NoteBlock
import com.mtga.app.ui.component.PollBlock
import com.mtga.app.ui.component.MediaBlock
import com.mtga.app.ui.component.ContentHider
import com.mtga.app.ui.component.EmptyZone
import com.mtga.app.ui.component.MarkedQuote
import com.mtga.app.ui.component.rememberKnownMark
import com.mtga.app.ui.component.rememberMarkUI
import com.mtga.app.data.repository.hasMedia
import com.mtga.app.ui.component.compactCount
import com.mtga.app.ui.component.contextLine
import com.mtga.app.ui.icon.MtgaIcons
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * One post, read in full. Everything comes from the local cache, so opening a
 * post is instant and costs no request. Text is selectable, mentions open the
 * profile in the app, links open the real URL, and sharing uses the x.com
 * address so the recipient needs nothing special to open it.
 */
@Composable
fun PostDetailScreen(
    id: String,
    from: String?,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenPost: (Post) -> Unit,
    /** A tap on a hashtag or a cashtag, with its # or $: opens Search with it. */
    onOpenHashtag: (String) -> Unit = {},
    viewModel: PostDetailViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    RejectOnFailure((state.thread as? ThreadState.Failed)?.error)
    val context = LocalContext.current

    LaunchedEffect(id) { viewModel.load(id, from) }

    val post = state.post

    // No top capsule (requests.md point 72): the system back returns, Share and Copy link are among the post's own
    // buttons. The page's ground is painted under the whole app, see MainActivity; the list scrolls full screen with
    // no fade at its top (point 76, Frontr's point 78): every row shows up to the window's top, under the status bar.
    // PostPage turns FloatingFrame's softEdge off, the kit's own switch, as View.setVerticalFadingEdgeEnabled(false)
    // (https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/View.java#setVerticalFadingEdgeEnabled).
    // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/post/PostDetailScreen.kt#PostDetailScreen
    // (its Scaffold and FloatingTopBar left out; onBack stays in the route's signature).
    val listState = rememberLazyListState()
    // Read sensitive since the page opened (its media's check, SensitiveChecks): the page says so as when X's answer did.
    val readSensitive = rememberKnownMark(id) == true
    Box(Modifier.fillMaxSize()) {
        when {
            // Marked sensitive by X: one centred line, as the page's other states, and nothing else (no Try again,
            // no Open on X). FeedRepository.loadConversation kept nothing of the post.
            state.sensitive || readSensitive -> SensitivePost(Modifier.fillMaxSize())
            post != null -> PostPage(
                listState = listState,
                post = post,
                thread = state.thread,
                onOpenProfile = onOpenProfile,
                onOpenHashtag = onOpenHashtag,
                onOpenPost = onOpenPost,
                onRetry = viewModel::retryThread,
                onVerify = viewModel::verify,
                shareLink = viewModel.shareLink(post),
                replies = state.replies,
                onLoadMore = viewModel::loadMore,
                onSort = { viewModel.refresh(it) },
                onRetrySort = { viewModel.refresh(state.replies.sort, retry = true) }
            )
            state.missing -> {
                val error = (state.thread as? ThreadState.Failed)?.error
                val noAuthor = error as? AppError.AuthorUnknown
                if (noAuthor != null) {
                    AuthorUnknownPanel(
                        error = noAuthor,
                        onOpenOnX = {
                            LinkRouter.openOutside(context, "https://x.com/i/web/status/${noAuthor.postId}")
                        },
                        onRetry = viewModel::reload,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    Text(
                        // The server's own reason when it gave one, a deletion or
                        // a suspension, rather than a guess.
                        // The headline, then its one line under it.
                        (error as? AppError.PostUnavailable)
                            ?.present()?.let { "${it.headline}\n${it.explanation}" }
                            ?: "This post can't be shown\nNot saved on this phone",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp)
                    )
                }
            }
            else -> LoadingMark(Modifier.align(Alignment.Center), size = 96.dp)
        }
    }
}

// Ported from https://github.com/bluesky-social/social-app/blob/main/src/components/moderation/ContentHider.tsx#ContentHider
// as Frontr's SensitivePost (github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/post/PostDetailScreen.kt#SensitivePost):
// a blur with noOverride, its label alone, no Show. Drawn on the kit's EmptyZone, as the page's other states.
// not ported: ContentHiderActive (the pane and override: nothing to show), labelName, ModerationDetailsDialog (nothing to explain or open), ignoreMute, isJustAMute (muted words fold a post in FoldedPost)
/** What a post X marks sensitive shows when opened by a link: one centred line, nothing else. */
@Composable
internal fun SensitivePost(modifier: Modifier = Modifier) {
    EmptyZone(title = "This post is marked sensitive", message = "", modifier = modifier)
}

/**
 * The page itself, the screen's pieces over data handed in (the screenshot test draws it with fixed data): the frame
 * with no fade at its top, rows running under the status bar (point 76), then the conversation. The frame is the one
 * SearchScreen uses. Ported from
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/post/PostDetailScreen.kt#PostPage
 * MTGA keeps its hashtags and the bot check a person can pass ([onVerify]). Frontr's loadingMore and failedMore are in
 * [replies], with the order of the replies.
 */
@Composable
internal fun PostPage(
    listState: LazyListState,
    post: Post,
    thread: ThreadState,
    onOpenProfile: (String) -> Unit,
    onOpenHashtag: (String) -> Unit,
    onOpenPost: (Post) -> Unit,
    onRetry: () -> Unit,
    onVerify: (AppError.ChallengeRequired) -> Unit,
    shareLink: String,
    replies: RepliesUiState = RepliesUiState(),
    onLoadMore: (Boolean) -> Unit = {},
    onSort: (RankingMode) -> Unit = {},
    onRetrySort: () -> Unit = {}
) {
    FloatingFrame(
        bottom = navigationBarBottom(),
        scroll = listState,
        softEdge = false,
        top = {}
    ) { padding ->
        ConversationView(
            listState = listState,
            contentPadding = padding,
            post = post,
            thread = thread,
            onOpenProfile = onOpenProfile,
            onOpenHashtag = onOpenHashtag,
            onOpenPost = onOpenPost,
            onRetry = onRetry,
            onVerify = onVerify,
            shareLink = shareLink,
            replies = replies,
            onLoadMore = onLoadMore,
            onSort = onSort,
            onRetrySort = onRetrySort
        )
    }
}

/**
 * The post in the middle of its conversation: what it answers above, then
 * the post itself in full, the author's own thread, and the replies. Internal so a screenshot test draws it.
 */
@Composable
internal fun ConversationView(
    listState: LazyListState,
    contentPadding: PaddingValues,
    post: Post,
    thread: ThreadState,
    onOpenProfile: (String) -> Unit,
    onOpenHashtag: (String) -> Unit,
    onOpenPost: (Post) -> Unit,
    onRetry: () -> Unit,
    onVerify: (AppError.ChallengeRequired) -> Unit,
    shareLink: String,
    replies: RepliesUiState = RepliesUiState(),
    onLoadMore: (Boolean) -> Unit = {},
    onSort: (RankingMode) -> Unit = {},
    onRetrySort: () -> Unit = {}
) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val downloader: MediaDownloader = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settings.collectAsState()
    val mutedWords by koinInject<MutedWordStore>().items.collectAsState()
    var revealed by remember { mutableStateOf(setOf<String>()) }
    var viewing by remember { mutableStateOf<Pair<Post, Int>?>(null) }
    val conversation = (thread as? ThreadState.Ready)?.conversation

    viewing?.let { (shown, index) ->
        MediaViewer(
            postId = shown.id,
            media = shown.media,
            startIndex = index,
            onDownload = { downloader.download(it, shown.authorHandle, shown) },
            onDismiss = { viewing = null }
        )
    }

    @Composable
    fun ReplyCard(item: Post, modifier: Modifier = Modifier) {
        // The posts around the one opened fold on a muted word as in the feeds, never the one opened (requests.md point 87).
        MutedPost(item, mutedWords, revealed, onReveal = { revealed = revealed + it }, modifier = modifier) {
            PostCard(
                post = item,
                onClick = { onOpenPost(item) },
                onOpenProfile = onOpenProfile,
                onOpenLink = { uriHandler.openUri(it) },
                onDownload = { downloader.download(it, item.authorHandle, item) },
                showStats = settings.showCounts,
                onOpenMedia = { index -> viewing = item to index },
                // The post's own page always shows the whole text (requests.md point 82), as Frontr's ReplyCard.
                // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/post/PostDetailScreen.kt#ReplyCard
                limitLines = false,
                modifier = modifier
            )
        }
    }

    // The next page is asked five rows before the end, as on Home. The count of replies is a key: a short page can leave
    // the end in sight, and the next one is then due at once.
    val shouldLoadMore by remember(listState) {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 5
        }
    }
    LaunchedEffect(shouldLoadMore, conversation?.cursor, conversation?.replies?.size, replies.pagingFailed, replies.loading) {
        if (shouldLoadMore && conversation?.cursor != null) onLoadMore(false)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        // Horizontal padding rather than a narrower list, so a drag in the
        // margins of a wide window scrolls too.
        contentPadding = PaddingValues(
            start = LocalReadableInset.current,
            end = LocalReadableInset.current,
            top = PageGutter
        ).plus(contentPadding)
    ) {
        // The cards of earlier posts carry their own margin; the post, the heading and the replies' states sit on the
        // page's gutter, so one line runs down the screen.
        val gutter = Modifier.padding(horizontal = PageGutter)
        val ancestors = conversation?.ancestors.orEmpty()
        if (ancestors.isNotEmpty()) {
            item(key = "earlier") { SectionLabel("Earlier in the conversation") }
            items(ancestors, key = { "a" + it.id }) { ReplyCard(it) }
        }

        item(key = "main") {
            PostBody(
                modifier = gutter,
                post = post,
                showCounts = settings.showCounts,
                onOpenProfile = onOpenProfile,
                onOpenHashtag = onOpenHashtag,
                onOpenMedia = { index -> viewing = post to index },
                shareLink = shareLink
            )
        }

        val continuation = conversation?.continuation.orEmpty()
        if (continuation.isNotEmpty()) {
            item(key = "threadlabel") { SectionLabel("Thread") }
            items(continuation, key = { "t" + it.id }) { ReplyCard(it) }
        }

        // One heading per state (ui-rules 25): the count of replies over the replies, or the state's own words
        // centred in the space left, as FeedScreen's empty item (fillParentMaxHeight).
        when (thread) {
            ThreadState.Loading -> item(key = "loading") {
                Row(
                    modifier = Modifier.fillParentMaxHeight(0.5f).fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LoadingMark(size = 22.dp)
                    Text("Loading replies", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            is ThreadState.Failed -> item(key = "failed") {
                val presentation = thread.error.present()
                Column(
                    modifier = gutter.fillParentMaxHeight(0.5f).fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
                ) {
                    // A saved post that is gone from X: say so plainly.
                    // There are no replies to fetch and retrying changes nothing.
                    val gone = thread.error as? AppError.PostUnavailable
                    Text(
                        if (gone != null) "No longer available on X" else "Replies couldn't be loaded",
                        style = MaterialTheme.typography.titleSmall,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        if (gone != null) presentation.explanation else presentation.headline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    val check = thread.error as? AppError.ChallengeRequired
                    if (check != null && check.kind != ChallengeKind.WAF_BLOCK) {
                        BoldButton(onClick = { onVerify(check) }) { Text("Do the check") }
                    } else if (gone == null) {
                        BoldButton(onClick = onRetry) { Text("Try again") }
                    }
                }
            }

            is ThreadState.Ready -> {
                val chains = thread.conversation.replies
                val paged = thread.conversation.host == FxTwitterSource.HOST
                if (chains.isEmpty()) item(key = "noreplies") {
                    Box(Modifier.fillParentMaxHeight(0.5f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "No replies yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    // The heading names the replies and holds their order, never their count: that is said once, in the
                    // post's row of counts (requests.md points 82 and 86). FxTwitter alone knows an order.
                    if (paged) item(key = "replies") {
                        Row(Modifier.fillMaxWidth().padding(end = PageGutter), verticalAlignment = Alignment.CenterVertically) {
                            SectionLabel("Replies", Modifier.weight(1f))
                            HeaderDropdown(sort = replies.sort, setSort = onSort)
                        }
                    }
                    // Another order being asked, or refused: said here, over the replies that stay.
                    if (replies.loading || replies.error != null) item(key = "reorder") {
                        ListFooter(if (replies.loading) FeedFooter.Loading else FeedFooter.Retry, more = "", onLoadMore = onRetrySort)
                    }
                    chains.forEachIndexed { chainIndex, chain ->
                        chain.forEachIndexed { index, reply ->
                            item(key = "r$chainIndex-${reply.id}") {
                                // Answers inside a chain sit slightly in, so the
                                // exchange reads as one conversation.
                                ReplyCard(reply, if (index > 0) Modifier.padding(start = 24.dp) else Modifier)
                            }
                        }
                    }
                    // The profile's footer. A source without pages (Nitter) sends the reader to X for the rest.
                    if (paged) item(key = "footer") {
                        ListFooter(
                            footer = FeedFooter.of(replies.loadingMore, thread.conversation.cursor != null, replies.pagingFailed),
                            more = "Load more replies",
                            onLoadMore = { onLoadMore(true) }
                        )
                    } else item(key = "more") {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            BoldButton(onClick = { LinkRouter.openOutside(context, xUrl(post)) }) {
                                Text("See all replies on X")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier.padding(top = 16.dp, bottom = 4.dp)) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        // On the bare ground: the tint read on every halo, as the kit's EmptyZone titles.
        color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(horizontal = PageGutter)
    )
}

// https://raw.githubusercontent.com/bluesky-social/social-app/main/src/screens/PostThread/components/HeaderDropdown.tsx#HeaderDropdown
// Bluesky's thread options: a trigger with the sliders icon and a menu whose sorting rows carry the chosen one. The trigger
// is the kit's MenuPill, so it says the order it holds. Not taken: "Show replies as" (view, setView: X answers one flat
// list) and "Oldest replies first" (FxTwitter ranks by likes or recency only).
/** The order of the replies, picked for this page. */
@Composable
private fun HeaderDropdown(sort: RankingMode, setSort: (RankingMode) -> Unit) {
    val top = RankingMode.LIKES
    val newest = RankingMode.RECENCY
    val label = { item: RankingMode -> if (item == top) "Most liked" else "Newest" }
    var open by remember { mutableStateOf(false) }
    Box {
        MenuPill(icon = MtgaIcons.Tune, label = label(sort), expanded = open, onClick = { open = true }, trailingIcon = MtgaIcons.ExpandMore)
        GlassMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuGroup(index = 0, count = 1) {
                listOf(top, newest).forEach { item ->
                    val onPress = {
                        open = false
                        setSort(item)
                    }
                    SelectableDropdownMenuItem(selected = sort == item, onClick = onPress, text = label(item))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PostBody(
    modifier: Modifier = Modifier,
    post: Post,
    showCounts: Boolean,
    onOpenProfile: (String) -> Unit,
    onOpenHashtag: (String) -> Unit,
    onOpenMedia: (Int) -> Unit,
    shareLink: String
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val downloader: MediaDownloader = koinInject()

    // The post straight on the page (point 72): it is no tap target as a whole, so no zone around it.
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        post.contextLine()?.let { ContextLine(it, icon = if (post.isPinned) MtgaIcons.Pin else null) }

        Surface(
            onClick = { onOpenProfile(post.authorHandle) },
            shape = ShapeDefaults.Large,
            // See through: this is a tap target on the page, not a card.
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Row(
                modifier = Modifier.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Avatar(url = post.avatarUrl, name = post.authorName, size = 48.dp, sharedKey = post.id)
                Column {
                    // A name from the network takes its own direction (point 80, as PostCard's NameRow).
                    Text(
                        post.authorName.ifBlank { "@${post.authorHandle}" },
                        style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // The full date where Frontr keeps its time, after the handle and a comma; it wraps rather than
                    // being cut, a full date being long at 200 %.
                    // The handle takes its own direction (point 81, as Frontr's PostBody and Yid's): its first strong
                    // letter is the handle's, so it reads "@name" in a right-to-left layout too, never "name@". The comma
                    // and the date are the app's own words and keep the layout's direction, so they are Texts apart: the
                    // comma stays after the handle on the layout's end side, the date follows on the same line, or goes
                    // whole under the handle when the line is full, as the counts row below flows; the space between
                    // them only within a line, as SimpleFlowRow's horizontalArrangement.
                    // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#Content
                    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/post/PostDetailScreen.kt#PostBody
                    // https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation-layout/samples/src/main/java/androidx/compose/foundation/layout/samples/FlowRowSample.kt#SimpleFlowRow
                    // not ported: PostBody (this file has its own, only its handle then ", time" is taken), SimpleFlowRow
                    // (its boxes, maxItemsInEachRow and the vertical spacing; only the FlowRow with its horizontal
                    // spacing)
                    // not ported: Ltr, Rtl, ContentOrLtr, ContentOrRtl, Unspecified, valueOf, isSpecified, takeOrElse
                    // (the app needs Content only; Compose resolves the rest itself)
                    val metaStyle = MaterialTheme.typography.bodyMedium
                    val metaColor = MaterialTheme.colorScheme.onSurfaceVariant
                    val date = fullDate(post.publishedAtMillis)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row {
                            Text(
                                "@${post.authorHandle}",
                                style = metaStyle.copy(textDirection = TextDirection.Content),
                                color = metaColor
                            )
                            if (date != null) Text(",", style = metaStyle, color = metaColor)
                        }
                        if (date != null) Text(date, style = metaStyle, color = metaColor)
                    }
                }
            }
        }

        if (post.text.isNotBlank()) {
            val linkColor = MaterialTheme.colorScheme.primary
            val annotated = remember(post.id, post.text, post.links, linkColor) {
                linkify(post.text, post.links, linkColor, onOpenProfile, onOpenHashtag)
            }
            // The text's first strong letter sets its direction, on the page's width (point 80):
            // https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#Content
            // The replies are PostCards, which do the same.
            SelectionContainer {
                Text(
                    annotated,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 18.sp,
                        lineHeight = 27.sp,
                        textDirection = TextDirection.Content
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // As the feed's card: media whose mark is not read wait under the mark's pane, nothing of them composed.
        val markUi = rememberMarkUI(post.id, waits = (post.sensitive ?: rememberKnownMark(post.id)) == null && post.hasMedia)
        ContentHider(markUi, testID = "mark-${post.id}") {
            if (post.media.isNotEmpty()) {
                MediaBlock(
                    post = post,
                    onDownload = { downloader.download(it, post.authorHandle, post) },
                    onOpen = onOpenMedia
                )
            }
        }

        // Nitter's order: poll, link card, quote, then the note.
        post.poll?.let { PollBlock(it) }

        post.card?.let { card ->
            LinkCardBlock(card = if (markUi != null) card.copy(imageUrl = null) else card, onClick = { card.url?.let(uriHandler::openUri) })
        }

        post.quoted?.let { quote -> MarkedQuote(quote, onClick = { uriHandler.openUri(quote.permalink) }) }

        post.note?.let { note ->
            val noteLinkColor = MaterialTheme.colorScheme.primary
            val noteText = remember(post.id, note, noteLinkColor) {
                linkify(note.text, note.links, noteLinkColor, onOpenProfile, onOpenHashtag)
            }
            SelectionContainer { NoteBlock(note, text = noteText) }
        }

        // One row (point 72): the feed card's StatsRow, called as it is, the replies' count with the others (point 82: no
        // heading over the replies says it again). As Frontr's PostDetailScreen PostBody row over
        // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/PostCard.kt#StatsRow
        // not ported: StatsRow (MTGA's own lives in ui/component/PostCard.kt and is called here as it is)
        // The counts on the start side, three round actions on the end side; when the line is full the actions drop under
        // the counts, still at the end (the weighted item takes the rest of its line). The replies follow 16 dp under it.
        val url = xUrl(post)
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            post.stats?.takeIf { showCounts }?.let { StatsRow(it) }
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Share and copy follow the reader's choice, x.com or Nitter.
                BoldIconButton(onClick = { share(context, shareLink) }) {
                    Icon(MtgaIcons.Share, contentDescription = "Share")
                }
                // Straight to X or a browser. Through the app's own link handler
                // this would land back on this screen.
                BoldIconButton(onClick = { LinkRouter.openOutside(context, url) }) {
                    Icon(MtgaIcons.Globe, contentDescription = "Open on X")
                }
                BoldIconButton(onClick = { copy(context, shareLink) }) {
                    Icon(MtgaIcons.Link, contentDescription = "Copy link")
                }
            }
        }
    }
}

/**
 * Every count the source gave, spelled out. Counts it did not give are not guessed.
 * https://github.com/bluesky-social/social-app/blob/main/src/screens/PostThread/components/ThreadItemAnchor.tsx#ThreadItemAnchor
 * one item per count in a wrapping row, each with its word kept on one line; its line above (a.border_t) is not taken.
 * not ported: ThreadItemAnchor (Bluesky's whole anchor post; only its plural counts are taken here)
 * The page no longer calls it (point 72, as Frontr's StatsLine); CountsDraftScreenshotTest still draws it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StatsLine(stats: PostStats) {
    val parts = listOfNotNull(
        // plural() of ThreadItemAnchor.tsx: the word from the raw count, the number still compactCount's.
        stats.replies?.let { pluralStringResource(R.plurals.post_replies, it, compactCount(it)) },
        stats.reposts?.let { pluralStringResource(R.plurals.post_reposts, it, compactCount(it)) },
        stats.likes?.let { pluralStringResource(R.plurals.post_likes, it, compactCount(it)) },
        stats.views?.let { pluralStringResource(R.plurals.post_views, it, compactCount(it)) }
    )
    if (parts.isEmpty()) return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        parts.forEach {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                softWrap = false
            )
        }
    }
}

/**
 * A link with only the post number and no author MTGA can find: the headline, its one line when there is one, and
 * what actually helps: X itself, or a second try when X was asked and did not answer.
 */
@Composable
private fun AuthorUnknownPanel(
    error: AppError.AuthorUnknown,
    onOpenOnX: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val presentation = error.present()
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            presentation.headline,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        if (presentation.explanation.isNotBlank()) Text(
            presentation.explanation,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        BoldButton(onClick = onOpenOnX, filled = true) { Text("Open on X") }
        if (error.retryable) {
            BoldButton(onClick = onRetry) { Text("Try again") }
        }
    }
}

/** Always x.com, for "Open on X" and "See all replies on X". */
private fun xUrl(post: Post): String =
    ShareLink.forPost(post.authorHandle, post.id, post.permalink, nitterHost = null)

private fun fullDate(millis: Long): String? {
    if (millis <= 0L) return null
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(millis))
}

private fun share(context: Context, url: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching { context.startActivity(Intent.createChooser(send, null)) }
}

/** Android 13 and later confirm the copy themselves, so no toast is added. */
private fun copy(context: Context, url: String) {
    context.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText("Post link", url))
}
