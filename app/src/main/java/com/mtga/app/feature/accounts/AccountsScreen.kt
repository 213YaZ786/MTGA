package com.mtga.app.feature.accounts

import com.mtga.app.ui.component.GlassSearchField
import com.mtga.app.core.link.LinkCleaner
import com.mtga.app.R
import androidx.compose.ui.res.pluralStringResource
import com.mtga.app.ui.component.CleanLinkEffect
import com.mtga.app.ui.component.rememberHaptics
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import com.mtga.app.core.link.PastedText
import android.widget.Toast
import android.content.ClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.mtga.app.ui.component.DropdownMenuGroup
import com.mtga.app.ui.component.DropdownMenuItem
import com.mtga.app.ui.component.AppBarWithSearch
import com.mtga.app.ui.component.BoldIconButton
import com.mtga.app.ui.component.FolderSwitch
import com.mtga.app.ui.component.SearchCapsuleField
import com.mtga.app.ui.component.GlassMenu
import com.mtga.app.ui.component.CapsuleMenuOffset
import com.mtga.app.ui.component.SelectableDropdownMenuItem
import com.mtga.app.ui.component.EmptyZone
import com.mtga.app.ui.component.PageGutter
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.FolderDialog
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AssistChip
import com.mtga.app.ui.component.LocalDockPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextDirection
import com.mtga.app.ui.component.Avatar
import com.mtga.app.ui.component.CARD_END_GAP
import com.mtga.app.ui.component.HoldAction
import com.mtga.app.ui.component.HoldMenu
import com.mtga.app.ui.component.ItemLeadingAvatarSize
import com.mtga.app.ui.component.ListCapsule
import com.mtga.app.ui.component.QuietButton
import com.mtga.app.ui.component.WholeText
import com.mtga.app.ui.component.ZoneAlertDialog
import com.mtga.app.ui.component.relativeTime
import com.mtga.app.ui.icon.MtgaIcons
import org.koin.androidx.compose.koinViewModel

/**
 * Accounts and search merged. One pill search bar on top: it filters the
 * accounts you follow, and when the text is a handle you do not follow yet, a
 * card offers to open that profile or follow it. Typing never follows anyone.
 * Unfollowing is on the profile and in a row's long press menu, and asks first.
 */
@Composable
fun AccountsScreen(
    onOpenFeed: (String) -> Unit,
    onOpenFolders: () -> Unit,
    /** Raised by a tap on this tab while it is shown: the list goes back to its top (MtgaApp's go, point 76). */
    scrollToTop: Int = 0,
    viewModel: AccountsViewModel = koinViewModel()
) {
    val listState = rememberLazyListState()
    // Jerboa's lazyListState.animateScrollToItem(0) on its tab tapped again, as Frontr's MainTabs tells its tabs
    // (MtgaApp's go cites both).
    LaunchedEffect(scrollToTop) { if (scrollToTop > 0) listState.animateScrollToItem(0) }
    val rows by viewModel.rows.collectAsState()
    val folders by viewModel.folders.collectAsState()
    var filing by remember { mutableStateOf<AccountRow?>(null) }

    filing?.let { row ->
        FolderDialog(
            title = "File @${row.handle}",
            folders = folders,
            selected = row.folder,
            everything = null,
            onSelect = { name ->
                viewModel.setFolder(row.handle, name.orEmpty())
                filing = null
            },
            onDismiss = { filing = null }
        )
    }
    var query by rememberSaveable { mutableStateOf("") }
    // The folder chosen in the banner's menu, null for All. A folder deleted since is All again.
    var chosenFolder by rememberSaveable { mutableStateOf<String?>(null) }
    val folder = chosenFolder?.takeIf { it in folders }
    var foldersOpen by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val haptics = rememberHaptics()

    // The profile's own question, named with the account: a list has several.
    // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/feed/FeedScreen.kt#FeedScreen
    // not ported: FeedScreen (in app/src/main/java/com/mtga/app/feature/feed/FeedScreen.kt#FeedScreen)
    // not ported: opensAnotherProfile (in app/src/main/java/com/mtga/app/feature/feed/FeedScreen.kt#opensAnotherProfile)
    var confirmUnfollow by remember { mutableStateOf<AccountRow?>(null) }
    confirmUnfollow?.let { row ->
        ZoneAlertDialog(
            onDismissRequest = { confirmUnfollow = null },
            refuseObscuredTaps = true,
            title = { Text("Unfollow ${row.name ?: "@${row.handle}"}?") },
            confirmButton = {
                QuietButton(onClick = {
                    confirmUnfollow = null
                    haptics.done()
                    viewModel.unfollow(row.handle)
                }) { Text("Unfollow") }
            },
            dismissButton = { QuietButton(onClick = { confirmUnfollow = null }) { Text("Cancel") } }
        )
    }

    // Coming back from a profile may have brought new posts or an avatar.
    LaunchedEffect(Unit) { viewModel.refresh() }

    val candidate = AccountsViewModel.asHandle(query)
    // A pasted link filters by the handle it names, so a link to an account
    // already followed finds that account instead of matching nothing.
    val trimmed = if ('/' in query) candidate.orEmpty() else query.trim().removePrefix("@")
    val alreadyFollowed = candidate != null &&
        rows.any { it.handle.equals(candidate, ignoreCase = true) }
    val inFolder = if (folder == null) rows else rows.filter { it.folder == folder }
    val visible = if (trimmed.isEmpty()) {
        inFolder
    } else {
        inFolder.filter {
            it.handle.contains(trimmed, ignoreCase = true) ||
                it.name?.contains(trimmed, ignoreCase = true) == true
        }
    }

    fun open(handle: String) {
        focus.clearFocus()
        onOpenFeed(handle)
    }

    // A detour link in the field, from a search engine or another site,
    // becomes the address it stands for; a pasted one then opens like any
    // other paste.
    var openWhenClean by remember { mutableStateOf(false) }
    CleanLinkEffect(
        text = query,
        onClean = { clean ->
            query = clean
            if (openWhenClean) {
                openWhenClean = false
                AccountsViewModel.asHandle(clean)?.let { open(it) }
            }
        },
        onUnreadable = {
            openWhenClean = false
            haptics.reject()
            Toast.makeText(context, "Google hides where this link leads", Toast.LENGTH_SHORT).show()
        }
    )

    /**
     * One tap: read the clipboard, put what it holds in the field, and open
     * the profile it names. A shared sentence goes through PastedText first,
     * so the link inside it is what lands in the field.
     */
    fun paste() {
        val clip = context.getSystemService(ClipboardManager::class.java)
            ?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            .orEmpty()
        val text = PastedText.query(clip) { Regex("""(^|[/.])(x|twitter)\.com/""").containsMatchIn(it) }
        if (text.isEmpty()) {
            haptics.reject()
            Toast.makeText(context, "Copy a profile link or a handle first", Toast.LENGTH_SHORT).show()
            return
        }
        query = text
        if (LinkCleaner.needsResolving(text)) {
            // Opened once Google has said where it leads, see CleanLinkEffect.
            openWhenClean = true
            focus.clearFocus()
            return
        }
        AccountsViewModel.asHandle(text)?.let { open(it) } ?: focus.clearFocus()
    }

    // The field's keyboard action and its two buttons, shared by the capsule's field and the lone field.
    // https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/feature/accounts/AccountsScreen.kt#AccountsScreen
    // not ported: AccountsScreen (the screen is this file; only the field's pieces are gathered here)
    // not ported: paste, open (above, unchanged: the buttons call them)
    val searchActions = KeyboardActions(onSearch = {
        when {
            candidate != null && !alreadyFollowed -> open(candidate)
            visible.size == 1 -> open(visible.first().handle)
            else -> focus.clearFocus()
        }
    })
    val fieldActions: @Composable () -> Unit = {
        if (query.isNotEmpty()) {
            BoldIconButton(onClick = { query = "" }) {
                Icon(MtgaIcons.Close, contentDescription = "Clear")
            }
        }
        // Always there, and the clipboard is read only on a tap:
        // reading it to decide whether to show the button would be
        // a read too, and Android raises its notice on every one.
        BoldIconButton(onClick = { paste() }) {
            Icon(MtgaIcons.Paste, contentDescription = "Paste a link or a handle")
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // The banner and the search field are rows of the list, so the
            // whole screen scrolls, under the status bar too.
            contentPadding = PaddingValues(
                start = PageGutter + LocalReadableInset.current,
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                end = PageGutter + LocalReadableInset.current,
                bottom = 16.dp + LocalDockPadding.current
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Nobody followed: no banner row, the field is the first row under the status bar.
            if (rows.isNotEmpty()) item(key = "banner") {
                // The folder choice in the banner's middle as Home's feed pill: one pill, a menu under it with the folders,
                // then Manage folders last (Gmail's Manage labels), the shown folder checked.
                // https://github.com/213YaZ786/LinkedOut/blob/main/app/src/main/java/com/linkedout/app/feature/accounts/AccountsScreen.kt#AccountsScreen
                // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Menu.kt#DropdownMenuGroup
                // not ported: AccountsScreen (the screen itself is this file's, only its banner with the folder pill and menu is rebuilt here)
                // not ported: paste (MTGA's own paste() above reads the clipboard for X handles and stays)
                // not ported: open (MTGA's own open() above takes a handle only, X has one kind of account)
                // not ported: DropdownMenuGroup (the app's ui/component/GlassMenu.kt is its port, used as it is)
                // Point 41: one glass capsule, the real search field in its middle, nothing under it (the count of accounts
                // is in the field's words and in the menu's rows).
                // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/SearchBar.kt#AppBarWithSearch
                // not ported: AppBarWithSearch (the app's AppBarWithSearch in ui/component/FeedBanner.kt is its port, used as it is)
                // The folder menu opens 8 dp under the capsule, not on its edge: contentOffset = CapsuleMenuOffset, as
                // Frontr's AccountsScreen passes it (requests.md point 82).
                // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/accounts/AccountsScreen.kt#AccountsScreen
                Box(Modifier.fullBleed(PageGutter).padding(horizontal = PageGutter, vertical = 8.dp)) {
                    AppBarWithSearch(
                        inputField = {
                            SearchCapsuleField(
                                searchIcon = MtgaIcons.Search,
                                value = query,
                                onValueChange = { query = it },
                                // The folder shown is what is counted; an empty one never says "Search 0 accounts".
                                hints = if (inFolder.isEmpty()) listOf("Handle or link") else listOf(
                                    pluralStringResource(R.plurals.search_accounts_or_handle, inFolder.size, inFolder.size),
                                    pluralStringResource(R.plurals.search_accounts, inFolder.size, inFolder.size)
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = searchActions
                            )
                        },
                        actions = { fieldActions() },
                        navigationIcon = {
                                // The wrapper is the screen's heading for TalkBack, the switch inside stays its own button.
                                Box(Modifier.semantics { heading(); contentDescription = "Accounts" }) {
                                    Box {
                                        FolderSwitch(
                                            icon = MtgaIcons.Folder,
                                            trailingIcon = MtgaIcons.ExpandMore,
                                            label = folder ?: "All",
                                            expanded = foldersOpen,
                                            onClick = { foldersOpen = true }
                                        )
                                        GlassMenu(
                                            expanded = foldersOpen,
                                            onDismissRequest = { foldersOpen = false },
                                            contentOffset = CapsuleMenuOffset
                                        ) {
                                            DropdownMenuGroup(index = 0, count = 2) {
                                                SelectableDropdownMenuItem(
                                                    selected = folder == null,
                                                    onClick = { chosenFolder = null; foldersOpen = false },
                                                    text = "All",
                                                    count = rows.size
                                                )
                                                // With Main alone the folder row would repeat All, so folders come with the first
                                                // one the reader makes, as the filing chip does.
                                                // https://raw.githubusercontent.com/213YaZ786/Yid/main/app/src/main/java/com/yid/app/feature/accounts/AccountsScreen.kt#AccountsScreen
                                                if (folders.size > 1) {
                                                    folders.forEach { name ->
                                                        SelectableDropdownMenuItem(
                                                            selected = folder == name,
                                                            onClick = { chosenFolder = name; foldersOpen = false },
                                                            text = name,
                                                            count = rows.count { it.folder == name }
                                                        )
                                                    }
                                                }
                                            }
                                            DropdownMenuGroup(index = 1, count = 2) {
                                                DropdownMenuItem(
                                                    text = "Manage folders",
                                                    onClick = { foldersOpen = false; onOpenFolders() },
                                                    leadingIcon = {
                                                        Icon(MtgaIcons.Tune, contentDescription = null, modifier = Modifier.size(24.dp))
                                                    },
                                                    trailingIcon = {
                                                        Icon(
                                                            MtgaIcons.ChevronRight,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(20.dp),
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                        }
                    )
                }
            }
            // Nobody followed: the field alone, as point 17 decided; otherwise it is in the banner's capsule.
            if (rows.isEmpty()) item(key = "search") {
                GlassSearchField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search or open a handle",
                    onCard = false,
                    leadingIcon = { Icon(MtgaIcons.Search, contentDescription = null) },
                    trailingIcon = { Row(verticalAlignment = Alignment.CenterVertically) { fieldActions() } },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = searchActions,
                    // Nobody followed: the field is the first row, 8 dp under the status bar as Home's slots are.
                    modifier = Modifier.fillMaxWidth().padding(top = if (rows.isEmpty()) 8.dp else 0.dp, bottom = 8.dp)
                )
            }
            if (candidate != null && !alreadyFollowed) {
                item(key = "candidate") {
                    CandidateCard(
                        handle = candidate,
                        onOpen = { open(candidate) },
                        onFollow = { haptics.done(); viewModel.follow(candidate) }
                    )
                }
            } else if (trimmed.isNotEmpty() && candidate == null && visible.isEmpty()) {
                item(key = "invalid") {
                    Hint("Not an X handle")
                }
            }

            items(visible, key = { it.handle }) { row ->
                AccountCard(
                    row = row,
                    onClick = { open(row.handle) },
                    // Only once the reader has made a folder. With Main alone
                    // the chip would name the one place everything is.
                    onFile = if (folders.size > 1) ({ filing = row }) else null,
                    onUnfollow = { confirmUnfollow = row },
                    onHideReposts = { viewModel.setHideReposts(row.handle, !row.hideReposts) },
                    onHideReplies = { viewModel.setHideReplies(row.handle, !row.hideReplies) }
                )
            }

            // Each state says its own words (requests.md point 62): nobody followed, or a folder with no account.
            // https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/accounts/AccountsScreen.kt#AccountsScreen
            if (rows.isEmpty() && trimmed.isEmpty()) {
                item(key = "empty") { EmptyState(Modifier.fillParentMaxHeight(0.7f)) }
            } else if (folder != null && inFolder.isEmpty() && trimmed.isEmpty()) {
                item(key = "folder-empty") {
                    EmptyZone(
                        title = "Nothing in $folder",
                        message = "File accounts here",
                        actionLabel = "Open Folders",
                        onAction = onOpenFolders,
                        modifier = Modifier.fillParentMaxHeight(0.7f)
                    )
                }
            }
        }
    }
}

/**
 * One followed account on the kit's capsule: the avatar, the name whole with its handle under it, and at the end the age
 * of its last post with the folder's chip under it. A tap opens the account, a long press the suite's HoldMenu, the
 * capsule drawn twice (in the list and lifted) and the menu opened as the post card does.
 * https://raw.githubusercontent.com/213YaZ786/LinkedOut/main/app/src/main/java/com/linkedout/app/feature/accounts/AccountsScreen.kt#AccountCard
 * MTGA keeps its folder's chip where LinkedOut has the unread count, and its menu gains the two choices of point 89.
 */
@Composable
internal fun AccountCard(
    row: AccountRow,
    onClick: () -> Unit,
    onFile: (() -> Unit)?,
    onUnfollow: () -> Unit,
    onHideReposts: () -> Unit,
    onHideReplies: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberHaptics()
    var menuOpen by remember { mutableStateOf(false) }
    // The zone's place in its window, which HoldMenu lifts the copy from.
    var bounds by remember { mutableStateOf(Rect.Zero) }
    // The lifted copy takes no tap: its clicks are null.
    val zone: @Composable (Modifier, (() -> Unit)?, (() -> Unit)?) -> Unit = { outer, onTap, onLongClick ->
        ListCapsule(
            modifier = outer.fillMaxWidth(),
            onClick = onTap,
            onLongClick = onLongClick,
            face = { Avatar(url = row.avatarUrl, name = row.name ?: row.handle, size = ItemLeadingAvatarSize) },
            mark = {
                Column(Modifier.padding(start = CARD_END_GAP), horizontalAlignment = Alignment.End) {
                    Text(
                        row.lastPostMillis?.let(::relativeTime) ?: "Not read yet",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // The folder is a control, not a label: tapping the card opens
                    // the account, tapping this files it.
                    if (onFile != null) {
                        AssistChip(
                            onClick = { if (onTap != null) onFile() },
                            label = { Text(row.folder, modifier = Modifier.padding(vertical = 6.dp)) },
                            leadingIcon = { Icon(MtgaIcons.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.widthIn(max = 140.dp)
                        )
                    }
                }
            }
        ) {
            // The name whole on the lines it needs, in its own direction (point 80).
            val style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content)
            WholeText(row.name ?: "@${row.handle}", style = style)
            if (row.name != null) {
                Text(
                    "@${row.handle}",
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    Box(modifier) {
        zone(
            Modifier
                .onGloballyPositioned { bounds = it.boundsInWindow() }
                .graphicsLayer { alpha = if (menuOpen) 0f else 1f },
            { haptics.tick(); onClick() },
            { haptics.firm(); menuOpen = true }
        )
        if (menuOpen) {
            HoldMenu(
                bounds = bounds,
                actions = listOfNotNull(
                    HoldAction(MtgaIcons.Person, "Open", run = onClick),
                    onFile?.let { HoldAction(MtgaIcons.Folder, "File", run = it) },
                    HoldAction(MtgaIcons.Repost, if (row.hideReposts) "Show reposts" else "Hide reposts", run = onHideReposts),
                    HoldAction(MtgaIcons.Comment, if (row.hideReplies) "Show replies" else "Hide replies", run = onHideReplies),
                    HoldAction(MtgaIcons.Delete, "Unfollow", danger = true, run = onUnfollow)
                ),
                onDismiss = { menuOpen = false }
            ) { zone(Modifier, null, null) }
        }
    }
}

// The handle typed and not followed yet, on the same capsule in the accent; its zone gives the text its colour. The
// handle alone, as Frontr's CandidateCard: the card's tap opens the profile, no "Tap to" line.
// https://raw.githubusercontent.com/213YaZ786/LinkedOut/main/app/src/main/java/com/linkedout/app/feature/accounts/AccountsScreen.kt#CandidateCard
@Composable
internal fun CandidateCard(handle: String, onOpen: () -> Unit, onFollow: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    ListCapsule(
        modifier = modifier.fillMaxWidth(),
        accent = true,
        onClick = { haptics.tick(); onOpen() },
        face = { Avatar(url = null, name = handle, size = ItemLeadingAvatarSize) },
        end = { BoldButton(onClick = onFollow, filled = true) { Text("Follow") } }
    ) {
        WholeText("@$handle", style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content))
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(24.dp)
    )
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    EmptyZone(
        title = "No accounts yet",
        message = "Type a handle or paste a link",
        icon = MtgaIcons.Person,
        modifier = modifier
    )
}

/**
 * Undoes the list's side padding for a row that brings its own, the banner,
 * so it keeps the width it has on every other screen.
 */
private fun Modifier.fullBleed(side: Dp) = layout { measurable, constraints ->
    val extra = side.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.minWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra)
    )
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}
