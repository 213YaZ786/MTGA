package com.mtga.app.feature.search

import com.mtga.app.ui.component.GlassSearchField
import androidx.compose.ui.res.pluralStringResource
import com.mtga.app.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import com.mtga.app.ui.component.PageGutter
import com.mtga.app.ui.component.FloatingFrame
import com.mtga.app.ui.component.FloatingTop
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mtga.app.core.media.MediaDownloader
import com.mtga.app.core.model.MediaItem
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
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/search/SearchScreen.kt#SearchScreen
 * (requests.md point 72): the bare title and the field pinned, no bar, no arrow, no count line, the typed words marked.
 * MTGA keeps its [initialQuery] (a tapped hashtag or cashtag fills the field once).
 */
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
    val downloader: MediaDownloader = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settings.collectAsState()

    // A tag tapped in a post fills the field once, when nothing is typed yet (the view model outlives a rotation).
    LaunchedEffect(initialQuery) {
        if (initialQuery != null && viewModel.typed.value.isEmpty()) viewModel.setQuery(initialQuery)
    }
    SearchContent(
        state = state,
        typed = typed,
        showCounts = settings.showCounts,
        onQueryChange = viewModel::setQuery,
        onOpenPost = onOpenPost,
        onOpenProfile = onOpenProfile,
        onDownload = { item, post -> downloader.download(item, post.authorHandle, post) },
        // With a query already in the field the keyboard stays down: the reader came to read the results.
        focusRequest = initialQuery == null
    )
}

/**
 * [SearchScreen] without its view model, downloader and settings: the same field, hint and results, drawn from what it
 * is given, so the screenshot test draws the real screen; [focusRequest] is off on the JVM (no keyboard there). State
 * hoisting of https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/search/SearchScreen.kt#SearchScreen
 */
@Composable
internal fun SearchContent(
    state: SearchUiState,
    typed: String,
    showCounts: Boolean,
    onQueryChange: (String) -> Unit,
    onOpenPost: (Post) -> Unit,
    onOpenProfile: (String) -> Unit,
    onDownload: (MediaItem, Post) -> Unit,
    focusRequest: Boolean = true
) {
    val uriHandler = LocalUriHandler.current
    val focus = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var viewing by remember { mutableStateOf<Pair<Post, Int>?>(null) }

    if (focusRequest) LaunchedEffect(Unit) { focusRequester.requestFocus() }

    viewing?.let { (post, index) ->
        MediaViewer(
            postId = post.id,
            media = post.media,
            startIndex = index,
            onDownload = { onDownload(it, post) },
            onDismiss = { viewing = null }
        )
    }

    // "Search" bare and the field under it, both pinned in FloatingFrame's top as Settings' title; the results scroll
    // under the pair and fade out. No bar, no back arrow (the system back), no count line.
    val listState = rememberLazyListState()
    // One line, only for a state: nothing saved, or no match; the count is in the field.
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

    FloatingFrame(
        bottom = 0.dp,
        scroll = listState,
        softEdge = true,
        top = {
            FloatingTop("Search")
            GlassSearchField(
                value = typed,
                onValueChange = onQueryChange,
                placeholder = placeholder,
                trailingIcon = {
                    // Clear fades and widens in once something is typed.
                    AnimatedVisibility(
                        visible = typed.isNotEmpty(),
                        enter = fadeIn() + expandHorizontally(),
                        exit = fadeOut() + shrinkHorizontally()
                    ) {
                        IconButton(onClick = { onQueryChange("") }) {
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
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Horizontal padding rather than a narrower list, so a drag in
            // the margins of a wide window scrolls too.
            contentPadding = PaddingValues(
                start = LocalReadableInset.current,
                end = LocalReadableInset.current,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding()
            )
        ) {
            // The hint, under the field, placed with animateItem as the posts are.
            if (hint != null) {
                item(key = "status") {
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp).animateItem()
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
                    onDownload = { onDownload(it, post) },
                    showStats = showCounts,
                    onOpenMedia = { index -> viewing = post to index },
                    marks = typed,
                    modifier = Modifier.animateItem()
                )
            }
        }
    }
}
