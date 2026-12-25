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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import com.mtga.app.data.read.ReadMarks
import com.mtga.app.ui.component.BoldIconButton
import com.mtga.app.ui.component.QuietButton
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
import com.mtga.app.data.mute.MutedWord
import com.mtga.app.data.mute.MutedWordStore
import com.mtga.app.ui.component.MutedPost
import com.mtga.app.ui.component.PostCard
import com.mtga.app.ui.component.mutedWordsBeside
import com.mtga.app.ui.icon.MtgaIcons
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

/**
 * Search through every post saved on this phone, instantly and offline.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/search/SearchScreen.kt#SearchScreen
 * (requests.md point 72): the bare title and the field pinned, no bar, no arrow, no count line, the typed words marked.
 * MTGA keeps its [initialQuery] (a tapped hashtag or cashtag fills the field once).
 *
 * Opened from an account's page it is the same page with a fixed [author] and the account's name in the field, as
 * Bluesky's ProfileSearch hands its shell fixedParams and an inputPlaceholder (requests.md point 94):
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/screens/Profile/ProfileSearch.tsx#ProfileSearchScreen
 */
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenPost: (Post) -> Unit,
    onOpenProfile: (String) -> Unit,
    /** A query typed when the screen opens, a tapped hashtag or cashtag. */
    initialQuery: String? = null,
    /** The account whose posts alone are searched. */
    author: String? = null,
    viewModel: SearchViewModel = koinViewModel { parametersOf(author) }
) {
    val state by viewModel.state.collectAsState()
    val typed by viewModel.typed.collectAsState()
    val downloader: MediaDownloader = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settings.collectAsState()
    val recentSearchQueries by viewModel.recentSearchQueries.collectAsState()
    // A read post's text dimmed among the results as in the feeds (point 77); unknown until the file is read.
    val readMarks: ReadMarks = koinInject()
    val readIds by readMarks.read.collectAsState()
    val marksReady by readMarks.readyState.collectAsState()
    val mutedWords by koinInject<MutedWordStore>().items.collectAsState()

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
        focusRequest = initialQuery == null,
        recentSearchQueries = recentSearchQueries,
        onSearchTriggered = viewModel::onSearchTriggered,
        onRemoveItemClick = viewModel::onRemoveItemClick,
        onClearRecentSearches = viewModel::clearRecentSearches,
        readIds = if (marksReady) readIds else emptySet(),
        mutedWords = mutedWords,
        author = author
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
    focusRequest: Boolean = true,
    recentSearchQueries: List<String> = emptyList(),
    onSearchTriggered: (String) -> Unit = {},
    onRemoveItemClick: (String) -> Unit = {},
    onClearRecentSearches: () -> Unit = {},
    readIds: Set<String> = emptySet(),
    mutedWords: List<MutedWord> = emptyList(),
    author: String? = null
) {
    // A result holding a muted word is folded as in the feeds, except for a muted word the reader typed.
    val folding = remember(typed, mutedWords) { mutedWordsBeside(typed, mutedWords) }
    var revealed by remember { mutableStateOf(setOf<String>()) }
    val motion = MaterialTheme.motionScheme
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
    val placeholder = if (author != null) {
        "Search @$author"
    } else if (state.loaded && state.savedCount > 0) {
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
                onCard = false,
                trailingIcon = {
                    // Clear fades and widens in once something is typed.
                    AnimatedVisibility(
                        visible = typed.isNotEmpty(),
                        enter = fadeIn(motion.defaultEffectsSpec()) + expandHorizontally(motion.defaultSpatialSpec()),
                        exit = fadeOut(motion.defaultEffectsSpec()) + shrinkHorizontally(motion.defaultSpatialSpec())
                    ) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(MtgaIcons.Close, contentDescription = "Clear")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // A search is remembered when it is submitted, as NiA's onSearchTriggered on the keyboard's action.
                keyboardActions = KeyboardActions(onSearch = {
                    onSearchTriggered(typed)
                    focus.clearFocus()
                }),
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
                        modifier = Modifier.fillMaxWidth().padding(32.dp).animateItem(motion.defaultEffectsSpec(), motion.defaultSpatialSpec(), motion.defaultEffectsSpec())
                    )
                }
            }

            // The field empty: the recent searches, as NiA's EmptyQuery state draws RecentSearchesBody; none, nothing.
            // https://github.com/android/nowinandroid/blob/main/feature/search/impl/src/main/kotlin/com/google/samples/apps/nowinandroid/feature/search/impl/SearchScreen.kt#SearchScreen
            // not ported: SearchScreen's other states (SearchNotReadyBody, EmptySearchResultBody, SearchResultBody: the
            // hint and the results below), its SearchToolbar (the field above) and its view model's collection
            if (typed.isBlank() && recentSearchQueries.isNotEmpty()) {
                item(key = "recent") {
                    RecentSearchesBody(
                        recentSearchQueries = recentSearchQueries,
                        onClearRecentSearches = onClearRecentSearches,
                        onRecentSearchClicked = {
                            onQueryChange(it)
                            onSearchTriggered(it)
                            focus.clearFocus()
                        },
                        onRemoveItemClick = onRemoveItemClick,
                        modifier = Modifier.animateItem(motion.defaultEffectsSpec(), motion.defaultSpatialSpec(), motion.defaultEffectsSpec())
                    )
                }
            }

            items(state.results, key = { it.id }) { post ->
                val row = Modifier.animateItem(motion.defaultEffectsSpec(), motion.defaultSpatialSpec(), motion.defaultEffectsSpec())
                MutedPost(post, folding, revealed, onReveal = { revealed = revealed + it }, modifier = row) {
                    PostCard(
                        post = post,
                        read = post.id in readIds,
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
                        modifier = row
                    )
                }
            }
        }
    }
}

/**
 * The recent searches under an empty field (point 77): Now in Android's RecentSearchesBody (its bold title, then each
 * query a row whose tap searches it again, the clear action), each row Bluesky's SearchHistoryItem (the query, then a
 * round action "Remove <q>" at its end) and Bluesky's "Clear all" under the title's list; rows on the page's gutter.
 * https://github.com/android/nowinandroid/blob/main/feature/search/impl/src/main/kotlin/com/google/samples/apps/nowinandroid/feature/search/impl/SearchScreen.kt#RecentSearchesBody
 * https://github.com/bluesky-social/social-app/blob/main/src/screens/Search/components/SearchHistory.tsx#SearchHistory
 * not ported: NiA's IconButton for the clear (the kit's QuietButton "Clear all" instead, under the list), its inner
 * LazyColumn (the rows are one item of the page's list) and headlineSmall (bodyLarge, the field's own size)
 * not ported: SearchHistory's selectedProfiles, RecentProfileItem and onProfileClick (Bluesky's profile history: the
 * typed text alone is kept)
 * not ported: parseHistoryEntry and countActiveFilters (MTGA's search has no filters), the analytics metric
 * not ported: Prompt.Basic (Clear all asks nothing: the words are the reader's own, typed again at no cost)
 */
@Composable
private fun RecentSearchesBody(
    recentSearchQueries: List<String>,
    onClearRecentSearches: () -> Unit,
    onRecentSearchClicked: (String) -> Unit,
    onRemoveItemClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = PageGutter),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Recent searches",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        )
        recentSearchQueries.forEach { recentSearch ->
            SearchHistoryItem(
                q = recentSearch,
                onPress = { onRecentSearchClicked(recentSearch) },
                onRemove = { onRemoveItemClick(recentSearch) }
            )
        }
        QuietButton(onClick = onClearRecentSearches, modifier = Modifier.padding(top = 8.dp)) {
            Text("Clear all")
        }
    }
}

/**
 * One recent search, Bluesky's SearchHistoryItem: the whole query a button that searches it again ("Search for <q>"),
 * the round remove action at its end ("Remove <q>").
 * https://github.com/bluesky-social/social-app/blob/main/src/screens/Search/components/SearchHistory.tsx#SearchHistoryItem
 * not ported: SearchHistoryItem's filter count chip (no filters here)
 */
@Composable
private fun SearchHistoryItem(q: String, onPress: () -> Unit, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(MaterialTheme.shapes.large)
                .clickable(onClickLabel = "Search for $q", onClick = onPress)
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(q, style = MaterialTheme.typography.bodyLarge)
        }
        BoldIconButton(onClick = onRemove) {
            Icon(MtgaIcons.Close, contentDescription = "Remove $q")
        }
    }
}
