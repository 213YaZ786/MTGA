package com.mtga.app.navigation

import com.mtga.app.BuildConfig
import com.mtga.app.ui.component.UpdatePrompt
import com.mtga.app.ui.glass.glassGround
import com.mtga.app.ui.glass.rememberGlassBackdrop
import com.mtga.app.ui.glass.glassSource
import com.mtga.app.ui.glass.LocalGlassBackdrop
import com.mtga.app.ui.glass.LocalGlass
import androidx.compose.ui.graphics.Color
import com.mtga.app.ui.component.rememberHaptics
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.animation.EnterExitState
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import com.mtga.app.core.link.LinkSheet
import com.mtga.app.core.link.RedirectResolver
import com.mtga.app.core.link.SafeUriHandler
import androidx.navigation.NavHostController
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mtga.app.core.link.LinkRouter
import com.mtga.app.core.media.LocalOfflineMedia
import com.mtga.app.core.media.OfflineMedia
import com.mtga.app.core.link.XLink
import org.koin.compose.koinInject
import com.mtga.app.data.repository.SensitiveChecks
import com.mtga.app.ui.component.LocalSensitiveChecks
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mtga.app.core.model.Post
import com.mtga.app.data.accounts.AccountStore
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.feature.welcome.WelcomeScreen
import com.mtga.app.data.settings.StartTab
import com.mtga.app.core.model.PostKind
import com.mtga.app.feature.accounts.AccountsScreen
import com.mtga.app.feature.accounts.FoldersScreen
import com.mtga.app.feature.debug.DebugLogScreen
import com.mtga.app.feature.diagnostics.DiagnosticsScreen
import com.mtga.app.feature.media.SavedMediaScreen
import com.mtga.app.feature.feed.FeedScreen
import com.mtga.app.feature.post.PostDetailScreen
import com.mtga.app.feature.search.SearchScreen
import com.mtga.app.feature.settings.SettingsScreen
import com.mtga.app.feature.timeline.TimelineScreen
import com.mtga.app.ui.component.DockClearance
import com.mtga.app.ui.component.DockItem
import com.mtga.app.ui.component.FloatingDock
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import com.mtga.app.ui.component.LocalDockPadding
import com.mtga.app.ui.component.LocalNavAnimatedScope
import com.mtga.app.ui.component.LocalSharedTransitionScope
import com.mtga.app.ui.component.LocalInlinePlaybackAllowed
import com.mtga.app.ui.component.SideDockClearance
import com.mtga.app.ui.component.StartRevealOverlay
import com.mtga.app.ui.component.StartRevealState
import com.mtga.app.ui.component.startRevealHole
import androidx.compose.ui.geometry.Offset
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

@Composable
fun MtgaApp() {
    val navController = rememberNavController()
    val links: LinkRouter = koinInject()
    val pending by links.pending.collectAsState()
    val platformUris = LocalUriHandler.current

    // Re-read on every return to the app, because DownloadManager finishes in
    // its own time: files queued during the last visit are on disk now, and
    // files the reader deleted from a file manager are not.
    val offlineMedia: OfflineMedia = koinInject()
    val appScope = rememberCoroutineScope()
    LifecycleResumeEffect(offlineMedia) {
        appScope.launch { offlineMedia.refresh() }
        onPauseOrDispose { }
    }

    fun show(link: XLink) {
        when (link) {
            is XLink.Profile -> navController.navigate(Routes.feed(link.handle))
            is XLink.Post -> navController.navigate(Routes.post(link.id, link.handle))
        }
    }

    // Links from other apps, dropped off by the activity.
    LaunchedEffect(pending) {
        pending?.let {
            show(it)
            links.consume()
        }
    }

    // Every tap on a link inside the app goes through here. X profiles and
    // posts, and Nitter links to them, open in MTGA. Web links go to the
    // browser, anything else stays text (SafeLinks).
    val context = LocalContext.current
    // A web link asks first: the link sheet shows where it goes, and its Open comes back out through openOut.
    var asked by remember { mutableStateOf<String?>(null) }
    val uris = remember(platformUris) {
        SafeUriHandler(
            platform = platformUris,
            inApp = { uri -> links.parse(uri)?.also { show(it) } != null },
            onRefused = { Toast.makeText(context, "Link not opened", Toast.LENGTH_SHORT).show() },
            intermediary = { asked = it }
        )
    }
    val resolver: RedirectResolver = koinInject()
    asked?.let { url ->
        LinkSheet(url = url, onDismiss = { asked = null }, onOpen = uris::openOut, expand = resolver::expand)
    }

    CompositionLocalProvider(
        LocalUriHandler provides uris,
        // Every screen that shows media can now ask for the saved copy.
        LocalOfflineMedia provides offlineMedia,
        // And for the mark of a post whose source gave none, before its media are drawn.
        LocalSensitiveChecks provides koinInject<SensitiveChecks>()
    ) {
        MtgaNavHost(navController)
    }
}

@Composable
private fun MtgaNavHost(navController: NavHostController) {
    // This Scaffold is the only owner of the window insets. Screens below open
    // their own Scaffold with a TopAppBar, and without consuming here each of
    // them would add the status bar and the navigation bar a second time,
    // which left a band of empty background above and below Home.
    // Transparent: the page's ground, with its ambient light when glass is
    // on, is painted once under the whole app, see MainActivity.
    Scaffold(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) { innerPadding ->
        // Owns the shared elements. A post's avatar flies from its card to the
        // opened post instead of one fading out while the other fades in. Only
        // destinations that show posts hand their animated scope down.
        // The pages' scale reads the theme's default spatial spring, their fades its default effects spring
        // (Suite U19, 2026-12-03), as Frontr's root.
        // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#MotionScheme
        // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/navigation/FrontrApp.kt#FrontrApp
        val motionScheme = MaterialTheme.motionScheme
        SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
        NavHost(
            navController = navController,
            startDestination = Routes.MAIN,
            // Opening scales up from slightly small, going back scales down.
            // The same shape as the platform's predictive back, so a screen
            // dismissed by the gesture keeps moving the way it started rather
            // than jumping into a different animation halfway.
            enterTransition = {
                scaleIn(initialScale = 0.92f, animationSpec = motionScheme.defaultSpatialSpec()) +
                    fadeIn(animationSpec = motionScheme.defaultEffectsSpec())
            },
            exitTransition = { fadeOut(animationSpec = motionScheme.defaultEffectsSpec()) },
            popEnterTransition = { fadeIn(animationSpec = motionScheme.defaultEffectsSpec()) },
            popExitTransition = {
                scaleOut(targetScale = 0.92f, animationSpec = motionScheme.defaultSpatialSpec()) +
                    fadeOut(animationSpec = motionScheme.defaultEffectsSpec())
            },
            modifier = Modifier
                .fillMaxSize()
        ) {
            composable(Routes.MAIN) {
                // True only once this screen has fully arrived and nothing
                // animates over it. It keeps the inline video of Home from
                // playing under a page being dragged away by the back gesture:
                // a video surface inside a layer that moves every frame is
                // the most expensive thing these apps can draw.
                val settled = transition.currentState == transition.targetState &&
                    transition.targetState == EnterExitState.Visible
                CompositionLocalProvider(LocalNavAnimatedScope provides this) {
                MainTabs(
                    settled = settled,
                    onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                    onOpenDebugLog = { navController.navigate(Routes.DEBUG_LOG) },
                    onOpenSavedMedia = { navController.navigate(Routes.SAVED_MEDIA) },
                    onOpenFolders = { navController.navigate(Routes.FOLDERS) },
                    onOpenFeed = { handle -> navController.navigate(Routes.feed(handle)) },
                    onOpenPost = { post -> navController.navigate(Routes.post(post.id, post.cacheOwner())) },
                    onOpenSearch = { navController.navigate(Routes.SEARCH) }
                )
                }
            }
            composable(
                route = Routes.SEARCH_PATTERN,
                arguments = listOf(
                    navArgument("q") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("author") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { entry ->
                CompositionLocalProvider(LocalNavAnimatedScope provides this) {
                ReadableScroll {
                    SearchScreen(
                        onBack = { navController.popBackStack() },
                        initialQuery = entry.arguments?.getString("q"),
                        author = entry.arguments?.getString("author"),
                        onOpenProfile = { handle -> navController.navigate(Routes.feed(handle)) },
                        onOpenPost = { post -> navController.navigate(Routes.post(post.id, post.cacheOwner())) }
                    )
                }
                }
            }
            composable(Routes.DEBUG_LOG) {
                ReadableScroll {
                    DebugLogScreen(onBack = { navController.popBackStack() })
                }
            }
            composable(
                route = Routes.FEED_PATTERN,
                arguments = listOf(navArgument("handle") { type = NavType.StringType })
            ) { entry ->
                CompositionLocalProvider(LocalNavAnimatedScope provides this) {
                ReadableScroll {
                    FeedScreen(
                        handle = entry.arguments?.getString("handle").orEmpty(),
                        onBack = { navController.popBackStack() },
                        onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                        onOpenProfile = { other -> navController.navigate(Routes.feed(other)) },
                        onOpenSearch = { navController.navigate(Routes.profileSearch(entry.arguments?.getString("handle").orEmpty())) },
                        onOpenPost = { post ->
                            navController.navigate(Routes.post(post.id, entry.arguments?.getString("handle").orEmpty()))
                        }
                    )
                }
                }
            }
            composable(
                route = Routes.POST_PATTERN,
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType },
                    navArgument("from") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { entry ->
                CompositionLocalProvider(LocalNavAnimatedScope provides this) {
                ReadableScroll {
                    PostDetailScreen(
                        id = entry.arguments?.getString("id").orEmpty(),
                        from = entry.arguments?.getString("from"),
                        onBack = { navController.popBackStack() },
                        onOpenProfile = { handle -> navController.navigate(Routes.feed(handle)) },
                        onOpenHashtag = { tag -> navController.navigate(Routes.search(tag)) },
                        onOpenPost = { post -> navController.navigate(Routes.post(post.id, post.authorHandle)) }
                    )
                }
                }
            }
            composable(Routes.FOLDERS) {
                ReadableScroll {
                    FoldersScreen(onBack = { navController.popBackStack() })
                }
            }
            composable(Routes.SAVED_MEDIA) {
                ReadableScroll {
                    SavedMediaScreen(
                        onBack = { navController.popBackStack() },
                        onOpenPost = { id -> navController.navigate(Routes.post(id, null)) }
                    )
                }
            }
            composable(Routes.DIAGNOSTICS) {
                ReadableScroll {
                    DiagnosticsScreen(onBack = { navController.popBackStack() })
                }
            }
        }
        // After the NavHost, so it takes the back gesture before the
        // NavHost's predictive pop can.
        PlainBack(navController)
        }
        }
    }
}

/**
 * The account whose cache file holds this post. A repost is stored with the
 * account that reposted it, everything else with its author.
 */
private fun Post.cacheOwner(): String =
    if (kind == PostKind.REPOST) relatedHandle ?: authorHandle else authorHandle

/**
 * The three tabs side by side in one pager. On a phone a swipe moves between
 * them, with the floating dock on top. From 600 dp wide, a tablet, a foldable
 * or a phone on its side, the same dock stands upright on the left edge,
 * vertically centred, and the content is centred at a readable width. Back from Accounts or Settings
 * returns to Home before leaving the app, which is what people expect from tabs.
 */
@Composable
private fun MainTabs(
    settled: Boolean,
    onOpenDiagnostics: () -> Unit,
    onOpenDebugLog: () -> Unit,
    onOpenSavedMedia: () -> Unit,
    onOpenFolders: () -> Unit,
    onOpenFeed: (String) -> Unit,
    onOpenPost: (Post) -> Unit,
    onOpenSearch: () -> Unit
) {
    val tabs = TopDestination.entries
    val store: SettingsStore = koinInject()
    // Read once: the start tab only matters when the app opens. After that
    // the pager state is saved, and coming back from a post keeps the tab.
    val initialPage = remember {
        val settings = store.current
        when (settings.startTab) {
            StartTab.HOME -> TopDestination.TIMELINE.ordinal
            StartTab.ACCOUNTS -> TopDestination.ACCOUNTS.ordinal
            StartTab.LAST -> settings.lastTab.coerceIn(0, tabs.size - 1)
        }
    }
    // Outside the width check, so turning a tablet or unfolding a phone keeps
    // the current tab and every scroll position.
    val pager = rememberPagerState(initialPage = initialPage, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()

    // The guide opens by itself only for someone who follows nobody yet and
    // never closed it. Saveable, so turning the device keeps it open.
    val accounts: AccountStore = koinInject()
    var showWelcome by rememberSaveable {
        mutableStateOf(!store.current.welcomeSeen && accounts.accounts.value.isEmpty())
    }

    // Once when the app opens, never over the guide; debug builds are a
    // different app and skip it.
    val updates by store.settings.collectAsState()
    if (!showWelcome && !BuildConfig.DEBUG) UpdatePrompt(updates.updates, BuildConfig.VERSION_NAME, busy = { com.mtga.app.ui.component.SafePlayer.anyPlaying() }) // a film is not cut by the update (update kit's busy check)

    // Remembered on every settled switch, so choosing "Last tab" later in
    // Settings already knows where the reader was.
    LaunchedEffect(pager.settledPage) {
        val page = pager.settledPage
        if (store.current.lastTab != page) store.update { it.copy(lastTab = page) }
    }

    val haptics = rememberHaptics()
    // One count per tab, raised by a tap on that tab while it is shown (go, below).
    val scrollToTop = remember { tabs.map { mutableIntStateOf(0) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = WidthClass.of(maxWidth).usesSideDock

        // A tap on the tab already shown brings its list to the top (point 76), as Jerboa's onInnerSelectTab
        // (AGPL-3.0, this part stays under it): `if (currentRoute == tab.name && tab == NavTab.Home)
        // lazyListState.animateScrollToItem(0)`; here every tab with a list (Home, Accounts) is told by a count it
        // watches, the dock (the kit's) reporting every tap through onSelect, the shown one included. Taken as
        // Frontr's MainTabs does it:
        // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/navigation/FrontrApp.kt#MainTabs
        // https://github.com/LemmyNet/jerboa/blob/main/app/src/main/java/com/jerboa/ui/components/home/BottomNavScreen.kt#BottomNavScreen
        // not ported: BottomNavScreen's drawer, snackbar, login check (onSelectTab, needsLogin) and NavHost (MTGA's
        // tabs are a pager, read without an account); MainTabs' other pieces were MTGA's already (pager, guide, dock).
        fun go(index: Int) {
            if (index == pager.currentPage && pager.currentPageOffsetFraction == 0f) {
                scrollToTop[index].intValue++
                return
            }
            // Firm: moving to another tab is taking the whole screen somewhere
            // else, not pressing a button on the one you are reading.
            if (index != pager.currentPage) haptics.firm()
            scope.launch {
                // On the side, tabs switch in place, like a navigation rail.
                // At the bottom they slide, because there pages are also swiped.
                if (side) pager.scrollToPage(index) else pager.animateScrollToPage(index)
            }
        }

        // Predictive back, the platform gesture since Android 14. The tabs
        // shrink under the finger while the gesture is held, spring back if it
        // is abandoned, and only then does the tab actually change. A plain
        // BackHandler swallowed the gesture and showed nothing until it was
        // over, which read as an unresponsive app.
        var backProgress by remember { mutableFloatStateOf(0f) }
        PredictiveBackHandler(enabled = pager.currentPage != 0) { events ->
            try {
                events.collect { event -> backProgress = event.progress }
                backProgress = 0f
                go(0)
            } catch (cancelled: CancellationException) {
                backProgress = 0f
                throw cancelled
            }
        }

        // The guide stays drawn while the app opens from the Start button outward. Not saved: a turn of the screen ends it.
        val startReveal = remember { StartRevealState() }
        var revealing by remember { mutableStateOf(false) }
        LaunchedEffect(revealing) {
            if (revealing) startReveal.startRipple { revealing = false }
        }

        // [origin] is the Start button's centre, null when the guide closes any other way (back, a tile that opens Accounts).
        fun closeWelcome(openAccounts: Boolean, origin: Offset? = null) {
            showWelcome = false
            if (!store.current.welcomeSeen) store.update { it.copy(welcomeSeen = true) }
            if (openAccounts) go(TopDestination.ACCOUNTS.ordinal)
            if (origin != null && origin != Offset.Unspecified) {
                startReveal.origin = origin
                startReveal.currentPlayTime = 0f
                revealing = true
            }
        }
        // Declared after the tab one, so back closes the guide first.
        PredictiveBackHandler(enabled = showWelcome) { events ->
            try {
                events.collect { }
                closeWelcome(openAccounts = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            }
        }

        val pages: @Composable (Modifier) -> Unit = { modifier ->
            HorizontalPager(
                state = pager,
                // All three stay alive, so switching tabs never reloads or
                // loses the scroll position.
                beyondViewportPageCount = tabs.size - 1,
                // With the side dock a sideways swipe would only fight
                // horizontal gestures in the wide content.
                userScrollEnabled = !side,
                // A quarter of the width at most, the platform's own amount.
                modifier = modifier.graphicsLayer {
                    val shrink = 1f - 0.08f * backProgress
                    scaleX = shrink
                    scaleY = shrink
                }
            ) { page ->
                // Videos in a list play only while that list is the tab in
                // sight. The pager keeps the others alive next to it.
                val inSight = pager.settledPage == page && !showWelcome && settled
                CompositionLocalProvider(LocalInlinePlaybackAllowed provides inSight) {
                ReadableScroll {
                    when (tabs[page]) {
                        TopDestination.TIMELINE -> TimelineScreen(
                            onOpenDiagnostics = onOpenDiagnostics,
                            onOpenAccounts = { go(TopDestination.ACCOUNTS.ordinal) },
                            onOpenPost = onOpenPost,
                            onOpenSearch = onOpenSearch,
                            onOpenFolders = onOpenFolders,
                            onOpenProfile = onOpenFeed,
                            scrollToTop = scrollToTop[page].intValue
                        )
                        // Every scrolling screen takes the inset, so no margin of a
                        // tablet is a dead zone. Up to 2.9.7 these two did not.
                        TopDestination.ACCOUNTS -> ReadableScroll {
                            AccountsScreen(onOpenFeed = onOpenFeed, onOpenFolders = onOpenFolders, scrollToTop = scrollToTop[page].intValue)
                        }
                        TopDestination.SETTINGS -> ReadableScroll {
                            SettingsScreen(
                                onOpenDiagnostics = onOpenDiagnostics,
                                onOpenDebugLog = onOpenDebugLog,
                                onOpenSavedMedia = onOpenSavedMedia,
                                onOpenWelcome = { showWelcome = true }
                            )
                        }
                    }
                }
                }
            }
        }

        // The screens draw under the navigation bar, so what sits at the
        // bottom of them clears it on top of the dock.
        val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        // In glass, the tabs are recorded as they are drawn, for the dock
        // floating over them to bend them. Only the dock is given them: a
        // screen's own floating controls use their screen's backdrop.
        val look = LocalGlass.current
        val tabsBackdrop = rememberGlassBackdrop()
        val tabsSource = if (look != null) Modifier.glassSource(tabsBackdrop, look) else Modifier
        val dockBackdrop = tabsBackdrop.takeIf { look != null }
        // One Box and one call of pages on both widths, only their modifiers
        // and the dock's side change: a composable's identity is its place in
        // the composition, so a second branch for the wide window threw the
        // tabs away on a turn of the screen, with the media viewer a post had
        // open (https://developer.android.com/develop/ui/compose/lifecycle).
        // Where the margins around the 720 dp column are wide enough, the
        // pill sits in the left one and the column stays centred on the
        // screen. In a narrower window the content moves right to clear it.
        val clearsPill = maxWidth - ReadableWidth >= SideDockClearance * 2
        Box(Modifier.fillMaxSize()) {
            // On the side there is no dock at the bottom, only the navigation bar to clear.
            CompositionLocalProvider(LocalDockPadding provides if (side) navigationBar else DockClearance + navigationBar) {
                pages(
                    Modifier
                        .fillMaxSize()
                        .then(tabsSource)
                        .padding(start = if (side && !clearsPill) SideDockClearance else 0.dp)
                )
            }

            CompositionLocalProvider(LocalGlassBackdrop provides dockBackdrop) {
                FloatingDock(
                    items = tabs.map { DockItem(it.icon, it.label) },
                    position = pager.currentPage + pager.currentPageOffsetFraction,
                    onSelect = ::go,
                    vertical = side,
                    modifier = if (side) {
                        Modifier.align(Alignment.CenterStart).padding(start = 16.dp)
                    } else {
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp)
                    }
                )
            }
        }

        // Above the tabs and the dock. A Surface also stops touches from
        // reaching the screen underneath.
        if (showWelcome || revealing) {
            // Opaque over the app, with the page's ground and its ambient light. While the reveal runs, a hole opens in it.
            Surface(
                Modifier
                    .fillMaxSize()
                    .then(if (revealing) Modifier.startRevealHole(startReveal) else Modifier)
                    .glassGround(LocalGlass.current, MaterialTheme.colorScheme.background),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground
            ) {
                Readable {
                    WelcomeScreen(
                        onFinish = { closeWelcome(it) },
                        onStart = { origin -> closeWelcome(openAccounts = false, origin = origin) }
                    )
                }
            }
        }
        // The sparkle ripple over the guide and the app, gone with the reveal.
        if (revealing) StartRevealOverlay(startReveal)
    }
}
