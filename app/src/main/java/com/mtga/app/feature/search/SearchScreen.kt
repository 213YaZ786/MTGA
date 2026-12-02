package com.mtga.app.feature.search

import com.mtga.app.ui.component.GlassSearchField
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.mtga.app.ui.component.BarTitle
import com.mtga.app.ui.component.FloatingTopBar
import com.mtga.app.ui.component.PageGutter
import com.mtga.app.ui.component.pageCanScroll
import androidx.compose.material3.TopAppBarDefaults
import com.mtga.app.ui.component.plus
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mtga.app.core.media.MediaDownloader
import com.mtga.app.R
import androidx.compose.ui.res.pluralStringResource
import com.mtga.app.core.model.Post
import com.mtga.app.data.settings.SettingsStore
import com.mtga.app.feature.media.MediaViewer
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.icon.MtgaIcons
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * Search through every post saved on this phone, instantly and offline.
 * Ported from https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/search/SearchScreen.kt#SearchScreen
 * (requests.md points 62 to 64): under the floating capsule, the field on the page's gutter, the count in the field.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenPost: (Post) -> Unit,
    onOpenProfile: (String) -> Unit,
    /** A query typed when the screen opens, a tapped hashtag or cashtag. */
    initialQuery: String? = null,
    viewModel: SearchViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    val typed by viewModel.typed.collectAsState()
    val uriHandler = LocalUriHandler.current
    val focus = LocalFocusManager.current
    val downloader: MediaDownloader = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settings.collectAsState()
    val focusRequester = remember { FocusRequester() }
    var viewing by remember { mutableStateOf<Pair<Post, Int>?>(null) }

    // A tag tapped in a post fills the field once, when nothing is typed yet (the view model outlives a rotation).
    LaunchedEffect(initialQuery) {
        if (initialQuery != null && viewModel.typed.value.isEmpty()) viewModel.setQuery(initialQuery)
    }
    // With a query already in the field the keyboard stays down: the reader came to read the results.
    LaunchedEffect(Unit) { if (initialQuery == null) focusRequester.requestFocus() }

    viewing?.let { (post, index) ->
        MediaViewer(
            postId = post.id,
            media = post.media,
            startIndex = index,
            onDownload = { downloader.download(it, post.authorHandle, post) },
            onDismiss = { viewing = null }
        )
    }

    // The bar folds away going down and returns only at the list's top, the list full screen.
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
                title = { BarTitle("Search") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MtgaIcons.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        // One line, only for a state (requests.md point 62): nothing saved, or no match; the count is in the field.
        val hint = when {
            !state.loaded -> null
            state.savedCount == 0 -> "Nothing saved yet"
            typed.isBlank() -> null
            state.results.isEmpty() -> "No saved post matches"
            else -> null
        }
        val placeholder = if (state.loaded && state.savedCount > 0) {
            pluralStringResource(
                R.plurals.search_saved_posts, state.savedCount,
                java.text.NumberFormat.getIntegerInstance().format(state.savedCount)
            )
        } else "Search saved posts"

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Horizontal padding rather than a narrower list, so a drag in
            // the margins of a wide window scrolls too.
            contentPadding = PaddingValues(
                start = LocalReadableInset.current,
                end = LocalReadableInset.current
            ).plus(padding)
        ) {
            // The field is the first row of the list, so the whole page scrolls with it.
            item(key = "field") {
                GlassSearchField(
                    value = typed,
                    onValueChange = viewModel::setQuery,
                    placeholder = placeholder,
                    trailingIcon = {
                        // Clear fades and widens in once something is typed.
                        AnimatedVisibility(
                            visible = typed.isNotEmpty(),
                            enter = fadeIn() + expandHorizontally(),
                            exit = fadeOut() + shrinkHorizontally()
                        ) {
                            IconButton(onClick = { viewModel.setQuery("") }) {
                                Icon(MtgaIcons.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    focusRequester = focusRequester,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PageGutter)
                )
            }

            if (hint != null) {
                item(key = "hint") {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp).animateItem()
                    )
                }
            } else if (state.results.isNotEmpty()) {
                item(key = "count") {
                    Text(
                        pluralStringResource(R.plurals.posts_count, state.results.size, state.results.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 8.dp).animateItem()
                    )
                }
            }

            items(state.results, key = { it.id }) { post ->
                PostCard(
                    post = post,
                    onClick = {
                        focus.clearFocus()
                        onOpenPost(post)
                    },
                    onOpenProfile = onOpenProfile,
                    onOpenLink = { uriHandler.openUri(it) },
                    onDownload = { downloader.download(it, post.authorHandle, post) },
                    showStats = settings.showCounts,
                    onOpenMedia = { index -> viewing = post to index },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}
