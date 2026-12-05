package com.mtga.app.feature.feed

import com.mtga.app.ui.component.ZoneAlertDialog
import com.mtga.app.ui.component.QuietButton
import androidx.compose.ui.graphics.Color
import com.mtga.app.ui.component.RejectOnFailure
import com.mtga.app.ui.component.rememberHaptics
import com.mtga.app.ui.component.LoadingMark
import androidx.compose.foundation.layout.navigationBarsPadding
import com.mtga.app.ui.component.plus
import com.mtga.app.ui.component.BoldButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import com.mtga.app.ui.component.EmptyZone
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ShapeDefaults
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import com.mtga.app.ui.component.rememberMediaPolicy
import java.util.Locale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mtga.app.core.common.solvableChallenge
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.core.media.MediaDownloader
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.data.read.ReadMarks
import com.mtga.app.core.model.Feed
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Post
import com.mtga.app.core.model.VerifiedType
import com.mtga.app.feature.media.MediaViewer
import com.mtga.app.ui.component.Avatar
import com.mtga.app.ui.component.ChallengePill
import com.mtga.app.ui.component.PullRevealBox
import com.mtga.app.ui.component.ErrorPanel
import com.mtga.app.ui.component.LocalDockPadding
import com.mtga.app.ui.component.LocalInlinePlaying
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.component.FoldedPost
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.data.mute.mutedWordIn
import com.mtga.app.ui.component.rememberInlineTarget
import com.mtga.app.ui.component.relativeTime
import com.mtga.app.ui.icon.MtgaIcons
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * One account: a profile header (ProfileHeader.kt), then its posts.
 *
 * The header is always there, even before anything loaded, so you can follow
 * an account whose feed is momentarily unreachable. No bar: the pull down
 * refreshes, back is the system's.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    handle: String,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenPost: (Post) -> Unit,
    onOpenProfile: (String) -> Unit,
    viewModel: FeedViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    val haptics = rememberHaptics()
    var confirmUnfollow by remember { mutableStateOf(false) }
    if (confirmUnfollow) {
        ZoneAlertDialog(
            onDismissRequest = { confirmUnfollow = false },
            title = { Text("Unfollow?") },
            confirmButton = {
                QuietButton(onClick = {
                    confirmUnfollow = false
                    haptics.done()
                    viewModel.toggleFollow()
                }) { Text("Unfollow") }
            },
            dismissButton = { QuietButton(onClick = { confirmUnfollow = false }) { Text("Cancel") } }
        )
    }
    RejectOnFailure(state.error)
    val followed by viewModel.followed.collectAsState()
    val isFollowing = followed.any { it.handle.equals(handle, ignoreCase = true) }
    val uriHandler = LocalUriHandler.current
    val downloader: MediaDownloader = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settings.collectAsState()
    val mutedWords by koinInject<MutedWordStore>().items.collectAsState()
    // The posts Home has seen go by, dimmed here too (point 77); unknown until the file is read.
    val readMarks: ReadMarks = koinInject()
    val readIds by readMarks.read.collectAsState()
    val marksReady by readMarks.readyState.collectAsState()
    var revealed by remember { mutableStateOf(setOf<String>()) }
    val listState = rememberLazyListState()
    // Post id, attachments, start index. The id is what lets the viewer find
    // a saved copy, and it is empty for the avatar, which belongs to no post.
    var viewing by remember { mutableStateOf<Triple<String, List<MediaItem>, Int>?>(null) }

    val feed = state.feed
    val name = feed?.displayName?.takeIf { it.isNotBlank() && it != handle }

    viewing?.let { (postId, media, index) ->
        MediaViewer(
            postId = postId,
            media = media,
            startIndex = index,
            // The viewer holds the post's id only (empty for the avatar, which
            // belongs to no post): its address is looked up in the feed.
            onDownload = {
                downloader.download(it, handle, feed?.posts?.firstOrNull { post -> post.id == postId })
            },
            onDismiss = { viewing = null }
        )
    }

    LaunchedEffect(handle) { viewModel.load(handle) }

    val shown = feed?.posts.orEmpty()
    val canMore = state.canLoadMore
    val pagingFailed = state.pagingFailed
    val loadingMore = state.loadingMore

    val shouldLoadMore by remember(shown.size) {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            shown.isNotEmpty() && last >= shown.size - 5
        }
    }
    LaunchedEffect(shouldLoadMore, canMore, pagingFailed) {
        if (shouldLoadMore) viewModel.loadMore()
    }

    // No bar on a profile: back is the system's, refresh is the pull down (Tusky's AccountActivity refreshes its profile by
    // a swipe, LinkedOut's FeedScreen draws no bar while its header is on screen). [onBack] stays for the navigation host.
    // Source: https://github.com/tuskyapp/Tusky/blob/develop/app/src/main/java/com/keylesspalace/tusky/components/account/AccountActivity.kt#AccountActivity
    // and https://github.com/213YaZ786/LinkedOut/blob/main/app/src/main/java/com/linkedout/app/feature/feed/FeedScreen.kt#FeedScreen
    // not ported: AccountActivity's toolbar, tabs, banner collapsing, menu and its view pager (the user's words: no bar)
    // not ported: LinkedOut's FeedScreen own header card and back-in-card, refresh button (the pull refreshes, back is the system's)
    Scaffold(
        // The page's ground is painted under the whole app, see MainActivity.
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
        val direction = LocalLayoutDirection.current
        val readable = LocalReadableInset.current
        val inline = rememberInlineTarget(
            listState = listState,
            posts = shown,
            keyOf = { it.id },
            paused = viewing != null
        )
        // Every load (the first one, a retry, the pull) shows the app's mark over the list, as Home's.
        PullRevealBox(
            isRefreshing = state.loading,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize()
        ) {
        CompositionLocalProvider(LocalInlinePlaying provides inline) {
        LazyColumn(
            state = listState,
            // The header starts at the window's top, its banner under the status bar, so the top inset is not padded.
            // The readable inset is on the rows, not the list, so a drag in the margins of a wide window scrolls too
            // and the banner stays edge to edge.
            contentPadding = PaddingValues(
                start = padding.calculateStartPadding(direction),
                end = padding.calculateEndPadding(direction),
                bottom = LocalDockPadding.current + padding.calculateBottomPadding()
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "header") {
                ProfileHeader(
                    handle = handle,
                    name = name,
                    feed = feed,
                    isFollowing = isFollowing,
                    verified = feed?.posts?.firstOrNull {
                        it.authorHandle.equals(handle, ignoreCase = true) && it.verified != VerifiedType.NONE
                    }?.verified ?: feed?.verified ?: VerifiedType.NONE,
                    onToggleFollow = {
                        // Following answers at once; unfollowing asks first, a stray
                        // tap on "Following" must not drop an account.
                        if (isFollowing) {
                            confirmUnfollow = true
                        } else {
                            haptics.done()
                            viewModel.toggleFollow()
                        }
                    },
                    onOpenAvatar = { small ->
                        viewing = Triple(
                            "",
                            listOf(
                                MediaItem(
                                    previewUrl = small,
                                    downloadUrl = originalAvatar(small),
                                    type = MediaType.PHOTO
                                )
                            ),
                            0
                        )
                    },
                    // Shell.tsx onPressBanner opens the lightbox; the viewer gets the banner at its full size.
                    // https://github.com/bluesky-social/social-app/blob/main/src/screens/Profile/Header/Shell.tsx#onPressBanner
                    // not ported: the lightbox's own moderation and alt text (X banners carry none)
                    onOpenBanner = { small ->
                        viewing = Triple(
                            "",
                            listOf(
                                MediaItem(
                                    previewUrl = small,
                                    downloadUrl = bannerFull(small),
                                    type = MediaType.PHOTO
                                )
                            ),
                            0
                        )
                    }
                )
            }

            // No Replies and Media tabs since 2.9.10. Both were read from
            // Nitter alone, which barely answers any more, so they showed an
            // error nearly every time. LinkedOut dropped its own earlier.
            // The failure as the empty state is drawn: with no post under it, in the middle of the room under the header
            // (EmptyZone's fillParentMaxHeight below), in the page's one gutter; above posts, a block under the header
            // (requests.md point 82, Frontr's point 67).
            // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/feed/FeedScreen.kt#FeedScreen
            // not ported: FeedScreen (the screen is this file's own; the error row, the post row's profile tap and the
            // footer are taken), SensitiveCommunity, requestPinShortcut, communityIcon (Reddit's communities and home
            // shortcuts, which X's profiles do not have here)
            state.error?.let {
                item(key = "error") {
                    ErrorPanel(
                        modifier = (if (shown.isEmpty()) Modifier.fillParentMaxHeight(0.5f) else Modifier)
                            .padding(horizontal = readable).animateItem(),
                        error = it,
                        onRetry = viewModel::refresh
                    )
                }
            }

            // The list's own 96 dp mark is gone: the pull's mark above the header shows the load.
            // A profile without posts says so, one title and one instruction (requests.md point 62), under its header.
            // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/feed/FeedScreen.kt#FeedScreen
            if (shown.isEmpty()) {
                if (!state.loading && state.error == null) item(key = "empty") {
                    EmptyZone(
                        title = "No posts yet",
                        message = "Pull down to refresh",
                        modifier = Modifier.fillParentMaxHeight(0.5f).padding(horizontal = readable).animateItem()
                    )
                }
                return@LazyColumn
            }

            items(shown, key = { it.id }) { post ->
                // A post holding a muted word is folded until Show is tapped, for this visit to the screen.
                val mutedWord = remember(post, mutedWords) {
                    mutedWordIn(
                        mutedWords,
                        listOf(post.text, post.quoted?.text.orEmpty(), post.card?.title.orEmpty(), post.card?.description.orEmpty(), post.authorHandle, post.authorName) + post.links
                    )
                }
                if (mutedWord != null && post.id !in revealed) {
                    Box(Modifier.padding(horizontal = readable).animateItem()) { FoldedPost(mutedWord, onShow = { revealed = revealed + post.id }) }
                    return@items
                }
                PostCard(
                    post = post,
                    read = marksReady && post.id in readIds,
                    onClick = { onOpenPost(post) },
                    // The profile's own posts do not open it again: their header opens the post (requests.md point 82,
                    // Frontr's point 32); a repost keeps its author's profile.
                    onOpenProfile = onOpenProfile.takeIf { opensAnotherProfile(post, handle) },
                    onOpenLink = { uriHandler.openUri(it) },
                    onDownload = { downloader.download(it, post.authorHandle, post) },
                    showStats = settings.showCounts,
                    onOpenMedia = { index -> viewing = Triple(post.id, post.media, index) },
                    modifier = Modifier.padding(horizontal = readable).animateItem()
                )
            }

            item(key = "footer") {
                // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/feed/FeedScreen.kt#FeedScreen
                // https://github.com/androidx/androidx/blob/androidx-main/compose/animation/animation/samples/src/main/java/androidx/compose/animation/samples/AnimatedContentSamples.kt#SimpleAnimatedContentSample
                // The footer's states (mark, button, text) cross through nothing (no Crossfade: it makes the height jump):
                // animateContentSize is the one animator of the height, so AnimatedContent's own size change snaps
                // (requests.md point 82, Frontr's point 70).
                // not ported: FeedScreen (the screen is this file's own, only the footer is taken)
                // not ported: simpleAnimatedContentSample (the sample's function; its AnimatedContent is used here, inline)
                // not ported: foo, bar, baz (the sample's own demo functions)
                // The fades read the theme's expressive effects springs (Suite U19).
                // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#MotionScheme
                // not ported: expressive, standard (the theme builds its scheme; the footer reads it through MaterialTheme.motionScheme)
                val motionScheme = MaterialTheme.motionScheme
                val footer = when {
                    loadingMore -> FeedFooter.Loading
                    canMore -> if (pagingFailed) FeedFooter.Retry else FeedFooter.More
                    else -> FeedFooter.End
                }
                Box(
                    modifier = Modifier.animateItem().fillMaxWidth().padding(horizontal = readable).animateContentSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = footer,
                        transitionSpec = {
                            (fadeIn(motionScheme.defaultEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec()))
                                .using(SizeTransform(clip = false) { _, _ -> snap() })
                        },
                        label = "feedFooter"
                    ) { shown ->
                        when (shown) {
                            FeedFooter.Loading -> LoadingMark(size = 28.dp)
                            FeedFooter.Retry, FeedFooter.More -> BoldButton(onClick = { viewModel.loadMore(manual = true) }) {
                                Text(if (shown == FeedFooter.Retry) "Try again" else "Load older posts")
                            }
                            // The end of a list says nothing (requests.md point 62).
                            FeedFooter.End -> Spacer(Modifier.height(0.dp))
                        }
                    }
                }
            }
        }
        }
        }

        // Same pill as Home, same place. A check asked for halfway down a
        // profile used to be announced by a card above the header, which the
        // reader had already scrolled past.
        ChallengePill(
            challenge = listOfNotNull(state.error).solvableChallenge(),
            onVerify = viewModel::verify,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // The screen draws under the navigation bar, the pill stays above it.
                .navigationBarsPadding()
                .padding(bottom = LocalDockPadding.current + 16.dp)
        )
        }
    }
}

// The takeIf of Frontr's post row on a profile: a post of the [handle] shown does not open the same profile again (case
// blind, as X's handles are); a repost keeps its author's profile. Named so its rule is tested (FeedOwnPostTest).
// https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/feed/FeedScreen.kt#FeedScreen
// not ported: FeedScreen (the screen is this file's own; only the post row's takeIf is named here)
// not ported: onOpenUser (X's post header has one name, the author's)
internal fun opensAnotherProfile(post: Post, handle: String): Boolean = !post.authorHandle.equals(handle, ignoreCase = true)

// The footer's states, as Frontr's FeedScreen footer (its FeedFooter enum, local to that file).
// https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/feed/FeedScreen.kt#FeedFooter
private enum class FeedFooter { Loading, Retry, More, End }

