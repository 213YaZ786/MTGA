package com.mtga.app.feature.timeline

import com.mtga.app.core.common.present
import com.mtga.app.data.marks.PostMarks
import com.mtga.app.R
import com.mtga.app.data.read.FeedPlaces
import com.mtga.app.ui.component.MarkSeenPassed
import com.mtga.app.ui.component.rememberKeptPlace
import com.mtga.app.ui.component.unreadAbove
import com.mtga.app.ui.component.feedItemKey
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.mtga.app.ui.glass.rememberGlassBackdrop
import com.mtga.app.ui.glass.glassSource
import com.mtga.app.ui.glass.LocalGlassBackdrop
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.component.BannerAction
import com.mtga.app.ui.component.CapsuleMenuOffset
import com.mtga.app.ui.component.PageGutter
import com.mtga.app.ui.component.CheckableDropdownMenuItem
import com.mtga.app.ui.component.DropdownMenuGroup
import com.mtga.app.ui.component.FailureDialog
import com.mtga.app.ui.component.FeedBanner
import com.mtga.app.ui.component.AppBarWithSearch
import com.mtga.app.ui.component.FolderSwitch
import com.mtga.app.ui.component.SearchCapsuleHint
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.ui.component.GlassMenu
import com.mtga.app.ui.component.MenuPill
import com.mtga.app.ui.component.ScrollUpButton
import com.mtga.app.ui.component.SelectableDropdownMenuItem
import com.mtga.app.ui.component.rememberRefreshHaptics
import com.mtga.app.ui.component.LoadingMark
import com.mtga.app.ui.component.LocalBannerProbe
import com.mtga.app.ui.component.PullRevealBox
import com.mtga.app.ui.component.ageForms
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.FloatingActionButtonDefaults
import com.mtga.app.ui.component.EmptyZone
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.ui.component.LocalDockPadding
import com.mtga.app.ui.component.LocalInlinePlaying
import com.mtga.app.ui.component.rememberInlineTarget
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mtga.app.core.common.solvableChallenge
import com.mtga.app.data.read.ReadMarks
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.core.media.MediaDownloader
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.core.model.Post
import com.mtga.app.feature.media.MediaViewer
import com.mtga.app.ui.component.ChallengePill
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.component.MutedPost
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.ui.icon.MtgaIcons
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * Home: everything you follow in one stream, newest first.
 *
 * Pull down to refresh. A post that arrived since the last visit wears a
 * dot until you have scrolled past it. The banner's red triangle appears when
 * a source fails and opens what went wrong.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(
    onOpenDiagnostics: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenPost: (Post) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenFolders: () -> Unit,
    onOpenProfile: (String) -> Unit,
    /** Raised by a tap on Home's tab while Home is shown: the list goes back to its top (MtgaApp's go, point 76). */
    scrollToTop: Int = 0,
    viewModel: TimelineViewModel = koinViewModel()
) {
    val loaded by viewModel.state.collectAsState()
    // Liked and Archived are views picked from Home's folder menu, not
    // folders: their posts come from PostMarks, and archived posts leave the
    // other views.
    val postMarks: PostMarks = koinInject()
    val marked by postMarks.marks.collectAsState()
    var special by rememberSaveable { mutableStateOf<String?>(null) }
    val unfiltered = remember(loaded, marked, special) {
        when (special) {
            // Liked and Archived are local views: they never take Home's errors, loading or paging (requests.md point 62).
            LIKED -> loaded.copy(
                posts = marked.liked.sortedByDescending { it.publishedAtMillis }, folder = LIKED, canLoadMore = false,
                errors = emptyMap(), loading = false, loadingMore = false, pagingFailed = false, pagingCheck = null
            )
            ARCHIVED -> loaded.copy(
                posts = marked.archived.sortedByDescending { it.publishedAtMillis }, folder = ARCHIVED, canLoadMore = false,
                errors = emptyMap(), loading = false, loadingMore = false, pagingFailed = false, pagingCheck = null
            )
            else -> if (marked.archived.isEmpty()) loaded else loaded.copy(posts = loaded.posts.filterNot { marked.isArchived(it.id) })
        }
    }
    val motion = MaterialTheme.motionScheme
    val uriHandler = LocalUriHandler.current
    val downloader: MediaDownloader = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settings.collectAsState()
    val mutedWords by koinInject<MutedWordStore>().items.collectAsState()
    var revealed by remember { mutableStateOf(setOf<String>()) }
    // Hide read (NetNewsWire's readFiltered, per feed, "" for All): only while a feed is shown, never on Liked or Archived.
    // The read ids are a snapshot taken when the filter is turned on, the feed changes or a newer post arrives, so a
    // post marked while the reader scrolls stays in place; older pages do not change the newest id.
    val marks: ReadMarks = koinInject()
    val readIds by marks.read.collectAsState()
    val marksReady by marks.readyState.collectAsState()
    val feedKey = unfiltered.folder.orEmpty()
    val hideRead = special == null && readFiltered(settings.hideRead, feedKey)
    val newestId = unfiltered.posts.firstOrNull()?.id
    val readSnapshot = remember(hideRead, feedKey, newestId, marksReady) { readIds }
    val state = remember(unfiltered, hideRead, readSnapshot) {
        if (hideRead) unfiltered.copy(posts = withoutRead(unfiltered.posts, readSnapshot)) else unfiltered
    }
    // The threshold is felt in the indicator itself; this answers the end of
    // a refresh the reader pulled: done, or a refusal when nothing came.
    val askedRefresh = rememberRefreshHaptics(
        refreshing = state.loading,
        failed = state.errors.isNotEmpty() && (state.posts.isEmpty() || state.errors.size >= state.followedCount)
    )
    // Home opens where it was left: one place per feed (All or a folder), Liked and Archived are views, not kept.
    val feedPlaces: FeedPlaces = koinInject()
    val postIds = remember(state.posts) { state.posts.map { it.id } }
    val postTimes = remember(state.posts) { state.posts.map { it.publishedAtMillis } }
    val listState = rememberKeptPlace(
        feed = state.folder.orEmpty(),
        ids = postIds,
        times = postTimes,
        header = HOME_HEADER_ITEMS,
        places = feedPlaces,
        enabled = settings.keepPlace && special == null
    )
    // Jerboa's lazyListState.animateScrollToItem(0) on its Home tab tapped again, as Frontr's MainTabs tells its tabs
    // (MtgaApp's go cites both).
    LaunchedEffect(scrollToTop) { if (scrollToTop > 0) listState.animateScrollToItem(0) }

    val scope = rememberCoroutineScope()
    var viewing by remember { mutableStateOf<Pair<Post, Int>?>(null) }

    viewing?.let { (post, index) ->
        MediaViewer(
            postId = post.id,
            media = post.media,
            startIndex = index,
            onDownload = { downloader.download(it, post.authorHandle, post) },
            onDismiss = { viewing = null }
        )
    }


    var showFailures by remember { mutableStateOf(false) }
    // The failure message names the network and where the fault likely lies. MTGA has no silent downloads state to add
    // to it, so silentDownloads stays false.
    // https://github.com/213YaZ786/LinkedOut/blob/main/app/src/main/java/com/linkedout/app/feature/timeline/TimelineScreen.kt#TimelineScreen
    if (showFailures) {
        FailureDialog(
            failed = state.errors.values.toList(),
            followed = state.followedCount,
            silentDownloads = false,
            site = "X",
            onRetry = {
                showFailures = false
                viewModel.refresh()
            },
            onDismiss = { showFailures = false },
            // What MTGA follows is an account, as Frontr passes "subreddit" (its TimelineScreen's FailureDialog call).
            item = "account",
            items = "accounts"
        )
    }

    // The feed choice, in the banner's middle: one pill with the folder icon, the feed's name and a chevron, which opens a
    // menu under it: All and the folders, then Liked and Archived, the shown one checked (Material 3 Expressive's grouped
    // menu in glass, GlassMenu). Picking does what the folder dialog did.
    // The pill is an item of the list that records listBackdrop: floating on it, it would draw the recording that holds
    // it, a layer inside itself, and Android's renderer overflows its stack at the first frame. So MenuPill draws it with
    // no backdrop, as a zone, and the menu lives in a window of its own.
    // https://github.com/213YaZ786/LinkedOut/blob/main/app/src/main/java/com/linkedout/app/feature/timeline/TimelineScreen.kt#TimelineScreen
    var feedsOpen by remember { mutableStateOf(false) }
    val showFeed: (String?) -> Unit = { name ->
        feedsOpen = false
        // Liked and Archived are views of the marks, not folders. Any other name is a folder that exists already.
        if (name == LIKED || name == ARCHIVED) {
            special = name
        } else {
            special = null
            viewModel.showFolder(name)
        }
    }
    // The menu moved out of feedPill (MTGA's own TimelineScreen, feedPill's GlassMenu), each folder row with its count of
    // accounts as the badge of NavigationDrawerItem.
    // https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/feature/timeline/TimelineScreen.kt#TimelineScreen
    // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/NavigationDrawer.kt#NavigationDrawerItem
    // not ported: NavigationDrawerItem (GlassMenu's SelectableDropdownMenuItem carries its badge slot as count)
    // not ported: TimelineScreen (the screen is this file; only the menu is rebuilt here)
    val followed by koinInject<AccountStore>().accounts.collectAsState()
    // The capsule's menu opens 8 dp under the capsule, not on its edge: contentOffset = CapsuleMenuOffset, as Frontr's
    // feedMenu passes it (requests.md point 82).
    // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/timeline/TimelineScreen.kt#TimelineScreen
    // not ported: Frontr's banner without feedPill and LocalBannerProbe (MTGA keeps FeedBanner's pill while nobody is
    // followed, so that pill's menu keeps GlassMenu's own 8 dp under the pill: the groups are shared, the offset is not)
    // not ported: alert, showFeed, feedSwitch, banner (MTGA's own above and below, unchanged)
    val feedMenuGroups: @Composable ColumnScope.() -> Unit = {
        // No Clear row: a feed is chosen, not cleared.
        val groups = if (special == null) 3 else 2
        DropdownMenuGroup(index = 0, count = groups) {
            SelectableDropdownMenuItem(selected = state.folder == null, onClick = { showFeed(null) }, text = "All", count = followed.size)
            // With Main alone the folder rows would repeat All, so they come with the first folder the reader makes.
            // https://raw.githubusercontent.com/213YaZ786/Yid/main/app/src/main/java/com/yid/app/feature/timeline/TimelineScreen.kt#feedMenu
            if (state.folders.size > 1) {
                state.folders.forEach { name ->
                    SelectableDropdownMenuItem(
                        selected = state.folder == name,
                        onClick = { showFeed(name) },
                        text = name,
                        count = followed.count { it.folder == name }
                    )
                }
            }
        }
        DropdownMenuGroup(index = 1, count = groups) {
            listOf(LIKED, ARCHIVED).forEach { name ->
                SelectableDropdownMenuItem(selected = state.folder == name, onClick = { showFeed(name) }, text = name)
            }
        }
        if (special == null) {
            HideReadGroup(checked = hideRead, onCheckedChange = { viewModel.setHideRead(feedKey, it) })
        }
    }
    val feedMenu: @Composable () -> Unit = {
        GlassMenu(expanded = feedsOpen, onDismissRequest = { feedsOpen = false }, content = feedMenuGroups)
    }
    val feedPill: @Composable (String) -> Unit = { shownLabel ->
        // The screen keeps its heading for TalkBack: this wrapper is a heading named "Home", and the pill inside it
        // stays its own node, a button that says the feed and whether its menu is open.
        Box(Modifier.semantics { heading(); contentDescription = "Home" }) {
            Box {
                MenuPill(
                    icon = MtgaIcons.Folder,
                    label = shownLabel,
                    expanded = feedsOpen,
                    trailingIcon = MtgaIcons.ExpandMore,
                    onClick = { feedsOpen = true }
                )
                // The banner composes the pill once per label it tries, to measure it: only the one that stays opens the menu.
                if (!LocalBannerProbe.current) feedMenu()
            }
        }
    }
    // The capsule's navigation icon (point 41): the folder switch with the same menu, no probe, one composition.
    val feedSwitch: @Composable () -> Unit = {
        Box(Modifier.semantics { heading(); contentDescription = "Home" }) {
            Box {
                FolderSwitch(
                    icon = MtgaIcons.Folder,
                    trailingIcon = MtgaIcons.ExpandMore,
                    label = state.folder ?: "All",
                    expanded = feedsOpen,
                    onClick = { feedsOpen = true }
                )
                GlassMenu(expanded = feedsOpen, onDismissRequest = { feedsOpen = false }, contentOffset = CapsuleMenuOffset, content = feedMenuGroups)
            }
        }
    }

    // https://github.com/androidx/androidx/blob/androidx-main/compose/animation/animation/samples/src/main/java/androidx/compose/animation/samples/AnimatedVisibilitySamples.kt#AnimatedVisibilityWithBooleanVisibleParamNoReceiver
    // The alert pops in and out (scale and fade) as the failures come and go.
    // not ported: the sample's Box, its fixed size, background and the toggle button around the visible flag
    val alert: (@Composable () -> Unit) = {
        AnimatedVisibility(
            visible = state.errors.isNotEmpty(),
            enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.8f) + fadeIn(motion.defaultEffectsSpec()),
            exit = scaleOut(motion.defaultSpatialSpec(), targetScale = 0.8f) + fadeOut(motion.defaultEffectsSpec())
        ) {
            BannerAction(
                icon = MtgaIcons.Warning,
                label = "What went wrong",
                onClick = { showFailures = true },
                container = MaterialTheme.colorScheme.errorContainer,
                tint = MaterialTheme.colorScheme.error
            )
        }
    }
    val banner: @Composable () -> Unit = {
        if (state.followedCount > 0) {
            // One glass capsule, nothing under it: the folder switch, "Search", the alert on a failure only.
            // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/SearchBar.kt#AppBarWithSearch
            Box(Modifier.padding(horizontal = PageGutter, vertical = 8.dp)) {
                AppBarWithSearch(
                    inputField = { SearchCapsuleHint(MtgaIcons.Search, listOf("Search"), onOpenSearch) },
                    navigationIcon = feedSwitch,
                    actions = { alert() }
                )
            }
        } else {
            // Nobody followed: the same feed pill, "All" with its menu, no age, no Search.
            FeedBanner(centre = { feedPill("All") }, leading = alert)
        }
    }

    // A post is read once it has gone past the top of the screen. Everything
    // before the first visible row has, by definition, and one pass of the
    // list costs one write rather than one per card.

    // No top bar at all. A bar that folds away and comes back still owns a
    // band of the screen the whole time it is on it, which on a phone is
    // several lines of a post. The banner (the feed pill and its two actions) is the first
    // row of the list instead: they scroll away with everything else, one
    // flick or the back to top button brings them back, and the reading area
    // is the whole window.
    val pull = rememberPullToRefreshState()
    // In glass, the list is recorded as it scrolls, for the controls that
    // float over it (the refresh disc and the back to top button)
    // to bend it.
    val look = LocalGlass.current
    val listBackdrop = rememberGlassBackdrop()
    // The page's ground is painted under the whole app, see MainActivity.
    Scaffold(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) { padding ->
        CompositionLocalProvider(LocalGlassBackdrop provides listBackdrop.takeIf { look != null }) {
        // The check pill lives outside the when, so it is on screen whether
        // Home is empty, failed or full, and whatever the scroll position.
        Box(Modifier.fillMaxSize()) {
        when {
            special == null && state.followedCount == 0 -> Column(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = LocalReadableInset.current)
            ) {
                banner()
                // The weight gives it the rest of the screen, so it sits in the middle of what is left under the
                // banner rather than against it.
                EmptyState(
                    title = "Nothing followed yet",
                    message = "Follow a few to see their posts here",
                    actionLabel = "Open Accounts",
                    onAction = onOpenAccounts,
                    modifier = Modifier.weight(1f)
                )
            }

            // Pull works here too. Before 1.3.2 this screen was a dead end: a
            // failed refresh at launch left Home stuck until a restart.
            // The list pulled down uncovers the mark, under the status bar, where the list starts.
            unfiltered.isEmpty && state.errors.isNotEmpty() -> PullRevealBox(
                isRefreshing = state.loading,
                onRefresh = {
                    askedRefresh()
                    viewModel.refresh()
                },
                modifier = Modifier.fillMaxSize(),
                state = pull
            ) {
                // A list, because the pull gesture needs something scrollable.
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = LocalReadableInset.current,
                        end = LocalReadableInset.current,
                        top = padding.calculateTopPadding(),
                        bottom = LocalDockPadding.current
                    )
                ) {
                    // The banner stays, so a folder whose accounts all failed
                    // is not a dead end: the reader can still switch away.
                    item(key = "home-header") { banner() }
                    item(key = "nothing") {
                        EmptyState(
                            title = "Nothing could be loaded",
                            // The fact behind it, as the failure dialog names it: the headline most errors share
                            // (Frontr's TimelineScreen, its "nothing" item), then Try again.
                            message = state.errors.values.groupingBy { it.present().headline }.eachCount()
                                .maxByOrNull { it.value }?.key.orEmpty(),
                            actionLabel = "Try again",
                            onAction = { viewModel.refresh() },
                            modifier = Modifier.fillParentMaxHeight(0.8f)
                        )
                    }
                }
            }

            else -> PullRevealBox(
                isRefreshing = state.loading,
                onRefresh = {
                    askedRefresh()
                    viewModel.refresh()
                },
                modifier = Modifier.fillMaxSize(),
                state = pull
            ) {
                // Prefetch a page before the reader actually hits the bottom,
                // so scrolling stays continuous instead of stalling.
                val shouldLoadMore by remember {
                    derivedStateOf {
                        val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                        last >= listState.layoutInfo.totalItemsCount - LOAD_MORE_THRESHOLD
                    }
                }
                LaunchedEffect(shouldLoadMore, state.canLoadMore, state.pagingFailed) {
                    if (shouldLoadMore) viewModel.loadMore()
                }

                val inline = rememberInlineTarget(
                    listState = listState,
                    posts = state.posts,
                    keyOf = { feedItemKey(state.folder.orEmpty(), it.id) },
                    paused = viewing != null,
                    keySpace = state.folder
                )
                CompositionLocalProvider(LocalInlinePlaying provides inline) {
                // The Home zone is the one row drawn above the posts, so an
                // index in the list turns back into an index in the posts by
                // subtracting it.
                // Only a post that was in the viewport is marked read once passed, so posts above a kept place stay new.
                MarkSeenPassed(
                    state = listState,
                    ids = postIds,
                    header = HOME_HEADER_ITEMS,
                    mark = { ids -> scope.launch { marks.markRead(ids) } }
                )
                LazyColumn(
                    state = listState,
                    // Horizontal padding rather than a narrower list, so a
                    // drag in the margins of a wide window scrolls too.
                    // The list starts under the status bar and scrolls beneath it.
                    contentPadding = PaddingValues(
                        start = LocalReadableInset.current,
                        end = LocalReadableInset.current,
                        top = padding.calculateTopPadding(),
                        bottom = LocalDockPadding.current
                    ),
                    modifier = Modifier.fillMaxSize().then(if (look != null) Modifier.glassSource(listBackdrop, look) else Modifier)
                ) {
                    item(key = "home-header") { banner() }

                    // The filter left nothing while the feed has posts: the way back is "Show read"; the pull still works
                    // because this is a row of the list.
                    if (hideRead && state.posts.isEmpty() && unfiltered.posts.isNotEmpty()) {
                        item(key = "all-read") {
                            AllReadState(
                                onShowRead = { viewModel.setHideRead(feedKey, false) },
                                modifier = Modifier.fillParentMaxHeight(0.7f).animateItem(motion.defaultEffectsSpec(), motion.defaultSpatialSpec(), motion.defaultEffectsSpec())
                            )
                        }
                    }

                    // Each view says its own state, one title and at most one instruction (requests.md point 62): the button
                    // only where it leads somewhere (Open Folders, for a folder with no account).
                    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/timeline/TimelineScreen.kt#TimelineScreen
                    if (unfiltered.posts.isEmpty() && !state.loading) {
                        item(key = "view-empty") {
                            val name = state.folder
                            val none = when {
                                name == LIKED -> Triple("No liked posts", "Hold a post, then tap Like", false)
                                name == ARCHIVED -> Triple("No archived posts", "Hold a post, then tap Archive", false)
                                name == null -> Triple("No posts yet", "Pull down to refresh", false)
                                followed.none { it.folder == name } -> Triple("Nothing in $name", "File accounts here", true)
                                else -> Triple("No posts in $name", "Pull down to refresh", false)
                            }
                            EmptyState(
                                title = none.first,
                                message = none.second,
                                actionLabel = if (none.third) "Open Folders" else null,
                                onAction = if (none.third) onOpenFolders else null,
                                modifier = Modifier.fillParentMaxHeight(0.7f).animateItem(motion.defaultEffectsSpec(), motion.defaultSpatialSpec(), motion.defaultEffectsSpec())
                            )
                        }
                    }

                    items(state.posts, key = { feedItemKey(state.folder.orEmpty(), it.id) }) { post ->
                        // A post holding a muted word is folded until Show is tapped, for this visit to the screen.
                        val row = Modifier.animateItem(motion.defaultEffectsSpec(), motion.defaultSpatialSpec(), motion.defaultEffectsSpec())
                        MutedPost(post, mutedWords, revealed, onReveal = { revealed = revealed + it }, modifier = row) { PostCard(
                            post = post,
                            // Unknown until the file is read, and unknown
                            // means read: a border flashed on every card for
                            // one frame at launch would be worse than none.
                            unread = marksReady && post.id !in readIds,
                            // A read post's text dimmed (point 77), in Home, the folders, Liked and Archived.
                            read = marksReady && post.id in readIds,
                            onClick = { onOpenPost(post) },
                            onOpenProfile = onOpenProfile,
                            onOpenLink = { uriHandler.openUri(it) },
                            onDownload = { downloader.download(it, post.authorHandle, post) },
                            showStats = settings.showCounts,
                            onOpenMedia = { index -> viewing = post to index },
                            // Posts arrive and merge while the list is on
                            // screen. Animating placement means a card slides
                            // into its row instead of teleporting.
                            modifier = row
                        ) }
                    }

                    item(key = "footer") {
                        TimelineFooter(
                            state = state,
                            onLoadMore = { viewModel.loadMore(manual = true) },
                            modifier = Modifier.animateItem(motion.defaultEffectsSpec(), motion.defaultSpatialSpec(), motion.defaultEffectsSpec())
                        )
                    }
                }
                }

                // The way back to the top shows only once it is a real chore.
                // The feed is chosen from the banner now, so nothing stacks with it.
                val newAbove = unreadAbove(
                    state = listState,
                    ids = postIds,
                    header = HOME_HEADER_ITEMS,
                    isUnread = { marksReady && it !in readIds }
                )
                val showBackToTop by remember {
                    derivedStateOf { listState.firstVisibleItemIndex >= BACK_TO_TOP_AFTER }
                }
                ScrollUpButton(
                    visible = showBackToTop || newAbove > 0,
                    text = if (newAbove > 0) pluralStringResource(R.plurals.new_above, newAbove, newAbove) else null,
                    label = if (newAbove > 0) pluralStringResource(R.plurals.new_above_label, newAbove, newAbove) else "Back to the top",
                    icon = MtgaIcons.ArrowUp,
                    onClick = { scope.launch { listState.animateScrollToItem(0) } },
                    // Centred above the dock, in either thumb's reach (requests.md point 65).
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = LocalDockPadding.current + 16.dp)
                )
            }
        }

        ChallengePill(
            challenge = state.errors.values.solvableChallenge() ?: state.pagingCheck,
            onVerify = viewModel::verify,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = LocalDockPadding.current + 16.dp)
        )
        }
        }
    }
}

private enum class FooterKind { Loading, Failed, More, End }

// The footer's states (mark, failure, button, text) cross through nothing (no Crossfade: it makes the height jump):
// animateContentSize is the one animator of the height, so AnimatedContent's own size change snaps. The footer is an
// item of the list: LazyItemScope.animateItem places it (requests.md point 82, Frontr's point 70).
// https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/timeline/TimelineScreen.kt#TimelineFooter
// https://github.com/androidx/androidx/blob/androidx-main/compose/animation/animation/samples/src/main/java/androidx/compose/animation/samples/AnimatedContentSamples.kt#SimpleAnimatedContentSample
// not ported: simpleAnimatedContentSample (the sample's function; its AnimatedContent is used here, inline)
// not ported: foo, bar, baz (the sample's own demo functions)
// The fades read the theme's expressive effects springs (Suite U19).
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#MotionScheme
// not ported: expressive, standard (the theme builds its scheme; the footer reads it through MaterialTheme.motionScheme)
@Composable
private fun TimelineFooter(state: TimelineUiState, onLoadMore: () -> Unit, modifier: Modifier = Modifier) {
    val motionScheme = MaterialTheme.motionScheme
    val kind = when {
        state.loadingMore -> FooterKind.Loading
        state.pagingFailed -> FooterKind.Failed
        state.canLoadMore -> FooterKind.More
        else -> FooterKind.End
    }
    // The end of a list says nothing and takes no room; the three other states share one height (a mark, a failure with
    // its button, the button), so the list does not jump between them.
    Box(
        modifier = modifier.fillMaxWidth().animateContentSize(motionScheme.defaultSpatialSpec()),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = kind,
            transitionSpec = {
                (fadeIn(motionScheme.defaultEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec()))
                    .using(SizeTransform(clip = false) { _, _ -> snap() })
            },
            label = "timelineFooter"
        ) { shown ->
            when (shown) {
                FooterKind.End -> Spacer(Modifier.height(0.dp))
                else -> Box(Modifier.fillMaxWidth().heightIn(min = FOOTER_HEIGHT).padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                    when (shown) {
                        FooterKind.Loading -> LoadingMark(size = 28.dp)
                        FooterKind.Failed -> Column(
                            Modifier.padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "Older posts did not load",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            BoldButton(onClick = onLoadMore) { Text("Try again") }
                        }
                        else -> BoldButton(onClick = onLoadMore) { Text("Load older posts") }
                    }
                }
            }
        }
    }
}

private const val LOAD_MORE_THRESHOLD = 5

/** The footer's one height while it shows something: the failure with its button is the tallest. */
private val FOOTER_HEIGHT = 112.dp

/** The Home zone is the one row drawn above the posts, so a list index minus this is a post index. */
private const val HOME_HEADER_ITEMS = 1

/** Posts scrolled past before the way back becomes worth a button. */
private const val BACK_TO_TOP_AFTER = 5

@Composable
private fun EmptyState(
    title: String,
    message: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    // A zone centred in the space, like every empty screen, so an empty
    // Home still carries the wallpaper's colour.
    EmptyZone(
        title = title,
        message = message,
        actionLabel = actionLabel,
        onAction = onAction,
        modifier = modifier.fillMaxSize()
    )
}

// The feed menu's third group: Hide read as the panes kit's checkable row (GlassMenu.kt's CheckableDropdownMenuItem).
// https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/ui/component/GlassMenu.kt#CheckableDropdownMenuItem
@Composable
internal fun HideReadGroup(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    DropdownMenuGroup(index = 2, count = 3) {
        CheckableDropdownMenuItem(checked = checked, onCheckedChange = onCheckedChange, text = "Hide read")
    }
}

/** A feed whose posts are all read, with the filter on. */
@Composable
internal fun AllReadState(onShowRead: () -> Unit, modifier: Modifier = Modifier) {
    EmptyState(
        title = "All read",
        message = "Pull down for new posts",
        actionLabel = "Show read",
        onAction = onShowRead,
        modifier = modifier
    )
}

private const val LIKED = "Liked"
private const val ARCHIVED = "Archived"
