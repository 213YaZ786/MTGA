package com.mtga.app.feature.post

import com.mtga.app.ui.component.ZoneSurface
import com.mtga.app.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.graphics.Color
import com.mtga.app.ui.component.RejectOnFailure
import com.mtga.app.ui.component.pageCanScroll
import androidx.compose.foundation.lazy.LazyListState
import com.mtga.app.ui.component.LoadingMark
import com.mtga.app.ui.component.plus
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.BarTitle
import com.mtga.app.ui.component.FloatingTopBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.mtga.app.ui.component.PostCard
import com.mtga.app.core.common.present
import com.mtga.app.core.common.ChallengeKind
import com.mtga.app.core.common.AppError
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mtga.app.core.media.MediaDownloader
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.core.link.LinkRouter
import com.mtga.app.core.link.ShareLink
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.PostStats
import com.mtga.app.feature.media.MediaViewer
import com.mtga.app.ui.component.Avatar
import com.mtga.app.ui.component.ContextLine
import com.mtga.app.ui.component.LinkCardBlock
import com.mtga.app.ui.component.NoteBlock
import com.mtga.app.ui.component.PollBlock
import com.mtga.app.ui.component.MediaBlock
import com.mtga.app.ui.component.QuoteBlock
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
@OptIn(ExperimentalMaterial3Api::class)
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

    // The bar folds away going down and returns only at the list's top, so it never covers the replies, the list
    // full screen. A page that fits does not fold it (pageCanScroll, read at each drag).
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#exitUntilCollapsedScrollBehavior
    // not ported: exitUntilCollapsedScrollBehavior (Material 3's TopAppBarDefaults function is called as it is)
    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = { pageCanScroll(listState) })
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        // The page's ground is painted under the whole app, see MainActivity.
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            FloatingTopBar(
                scrollBehavior = scrollBehavior,
                title = { BarTitle("Post") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MtgaIcons.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (post != null) {
                        IconButton(onClick = { share(context, viewModel.shareLink(post)) }) {
                            Icon(MtgaIcons.Share, contentDescription = "Share")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            when {
                post != null -> ConversationView(
                    listState = listState,
                    contentPadding = padding,
                    post = post,
                    thread = state.thread,
                    onOpenProfile = onOpenProfile,
                    onOpenHashtag = onOpenHashtag,
                    onOpenPost = onOpenPost,
                    onRetry = viewModel::retryThread,
                    onVerify = viewModel::verify,
                    shareLink = viewModel.shareLink(post)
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
                            (error as? AppError.PostUnavailable)
                                ?.present()?.let { "${it.headline}. ${it.explanation}" }
                                ?: "This post can't be shown. It may have been deleted, and it is not saved on this phone.",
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
}

/**
 * The post in the middle of its conversation: what it answers above, then
 * the post itself in full, the author's own thread, and the replies.
 */
@Composable
private fun ConversationView(
    listState: LazyListState,
    contentPadding: PaddingValues,
    post: Post,
    thread: ThreadState,
    onOpenProfile: (String) -> Unit,
    onOpenHashtag: (String) -> Unit,
    onOpenPost: (Post) -> Unit,
    onRetry: () -> Unit,
    onVerify: (AppError.ChallengeRequired) -> Unit,
    shareLink: String
) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val downloader: MediaDownloader = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settings.collectAsState()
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
        PostCard(
            post = item,
            onClick = { onOpenPost(item) },
            onOpenProfile = onOpenProfile,
            onOpenLink = { uriHandler.openUri(it) },
            onDownload = { downloader.download(it, item.authorHandle, item) },
            showStats = settings.showCounts,
            onOpenMedia = { index -> viewing = item to index },
            modifier = modifier
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        // Horizontal padding rather than a narrower list, so a drag in the
        // margins of a wide window scrolls too.
        contentPadding = PaddingValues(
            start = LocalReadableInset.current,
            end = LocalReadableInset.current
        ).plus(contentPadding)
    ) {
        val ancestors = conversation?.ancestors.orEmpty()
        if (ancestors.isNotEmpty()) {
            item(key = "earlier") { SectionLabel("Earlier in the conversation") }
            items(ancestors, key = { "a" + it.id }) { ReplyCard(it) }
        }

        item(key = "main") {
            PostBody(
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

        item(key = "replieslabel") { SectionLabel("Replies") }

        when (thread) {
            ThreadState.Loading -> item(key = "loading") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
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
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // A saved post that is gone from X: say so plainly. There
                    // are no replies to fetch and retrying changes nothing.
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
                if (chains.isEmpty()) {
                    item(key = "noreplies") {
                        Text(
                            "No replies yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(24.dp)
                        )
                    }
                } else {
                    chains.forEachIndexed { chainIndex, chain ->
                        chain.forEachIndexed { index, reply ->
                            item(key = "r$chainIndex-${reply.id}") {
                                // Answers inside a chain sit slightly in, so the
                                // exchange reads as one conversation.
                                ReplyCard(reply, if (index > 0) Modifier.padding(start = 24.dp) else Modifier)
                            }
                        }
                    }
                    item(key = "more") {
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
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PostBody(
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

    // The same zone a post gets in a list, so the opened post reads as the
    // same object, only larger.
    ZoneSurface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = ShapeDefaults.ExtraLarge
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        post.contextLine()?.let { ContextLine(it, icon = if (post.isPinned) MtgaIcons.Pin else null) }

        Surface(
            onClick = { onOpenProfile(post.authorHandle) },
            shape = ShapeDefaults.Large,
            // See through: this is a tap target on the zone, not a second
            // card inside the first one.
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
                    Text(
                        post.authorName.ifBlank { "@${post.authorHandle}" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "@${post.authorHandle}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (post.text.isNotBlank()) {
            val linkColor = MaterialTheme.colorScheme.primary
            val annotated = remember(post.id, post.text, post.links, linkColor) {
                linkify(post.text, post.links, linkColor, onOpenProfile, onOpenHashtag)
            }
            SelectionContainer {
                Text(
                    annotated,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 27.sp)
                )
            }
        }

        if (post.media.isNotEmpty()) {
            MediaBlock(
                post = post,
                onDownload = { downloader.download(it, post.authorHandle, post) },
                onOpen = onOpenMedia
            )
        }

        // Nitter's order: poll, link card, quote, then the note.
        post.poll?.let { PollBlock(it) }

        post.card?.let { card ->
            LinkCardBlock(card = card, onClick = { card.url?.let(uriHandler::openUri) })
        }

        post.quoted?.let { quote ->
            QuoteBlock(
                handle = quote.handle,
                name = quote.name,
                text = quote.text,
                note = quote.note,
                media = quote.media,
                unavailable = quote.unavailable,
                onClick = { uriHandler.openUri(quote.permalink) }
            )
        }

        post.note?.let { note ->
            val noteLinkColor = MaterialTheme.colorScheme.primary
            val noteText = remember(post.id, note, noteLinkColor) {
                linkify(note.text, note.links, noteLinkColor, onOpenProfile, onOpenHashtag)
            }
            SelectionContainer { NoteBlock(note, text = noteText) }
        }

        fullDate(post.publishedAtMillis)?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        post.stats?.takeIf { showCounts }?.let { stats ->
            StatsLine(stats)
        }

        val url = xUrl(post)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Straight to X or a browser. Through the app's own link handler
            // this would land back on this screen.
            BoldButton(onClick = { LinkRouter.openOutside(context, url) }, filled = true) { Text("Open on X") }
            // Share and copy follow the reader's choice, x.com or Nitter.
            BoldButton(onClick = { share(context, shareLink) }) { Text("Share") }
            BoldButton(onClick = { copy(context, shareLink) }) { Text("Copy link") }
        }
    }
    }
}

/**
 * Every count the source gave, spelled out. Counts it did not give are not guessed.
 * https://github.com/bluesky-social/social-app/blob/main/src/screens/PostThread/components/ThreadItemAnchor.tsx#ThreadItemAnchor
 * one item per count in a wrapping row, each with its word kept on one line; its line above (a.border_t) is not taken.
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

/** The post on x.com, which anyone can open. Falls back to the source permalink. */
/**
 * A link with only the post number and no author MTGA can find. Says why,
 * and offers what actually helps: X itself, or a second try when X was asked
 * and did not answer. The fix in Settings is named in the text.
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
        Text(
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
