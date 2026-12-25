package com.mtga.app.feature.accounts

import com.mtga.app.ui.component.ZoneAlertDialog
import com.mtga.app.ui.component.ZoneSurface
import androidx.compose.ui.graphics.Color
import com.mtga.app.ui.component.rememberHaptics
import com.mtga.app.ui.component.BoldButton
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.heightIn
import com.mtga.app.ui.component.HoldAction
import com.mtga.app.ui.component.HoldMenu
import com.mtga.app.ui.component.QuietButton
import com.mtga.app.ui.component.rememberGroupLabelSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mtga.app.core.model.FollowedAccount
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.Avatar
import com.mtga.app.ui.component.BarTitle
import com.mtga.app.ui.component.MovableAction
import com.mtga.app.ui.component.TopActionSize
import com.mtga.app.ui.component.DialogNameField
import com.mtga.app.ui.component.rememberDialogNameState
import com.mtga.app.data.settings.SettingsStore
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.icon.MtgaIcons
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * Folders, and what is in them.
 *
 * A folder exists as soon as it is created, empty, and Home can show it at
 * once. One folder holds an account, never two, so filing is moving: opening
 * a folder lists every account you follow, a tap moves one in, a second tap
 * sends it back to Main. Main is where an account lands when it has been put
 * nowhere, so it can be neither renamed nor deleted.
 *
 * The page as Frontr's (point 73): "New folder" as the extended button at the bottom centre, each folder one row that
 * opens and closes, its long press on HoldMenu.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/accounts/FoldersScreen.kt#FoldersScreen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("UNUSED_PARAMETER")
fun FoldersScreen(
    // Kept for the caller: the system back gesture does the going back now, the arrow is gone.
    onBack: () -> Unit,
    viewModel: AccountsViewModel = koinViewModel(),
    store: SettingsStore = koinInject()
) {
    val rows by viewModel.rows.collectAsState()
    val folders by viewModel.folders.collectAsState()
    var open by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val haptics = rememberHaptics()

    if (creating) {
        NameDialog(
            title = "New folder",
            initial = "",
            confirm = "Create",
            onConfirm = { name ->
                creating = false
                // Written now, empty, so Home can offer it before anything is
                // filed in it, and opened so filing can start right away.
                open = viewModel.createFolder(name)
            },
            onDismiss = { creating = false }
        )
    }

    renaming?.let { from ->
        NameDialog(
            title = "Rename $from",
            initial = from,
            confirm = "Rename",
            onConfirm = { name ->
                // The store answers with the name the folder really has now,
                // which after a merge is the other folder's spelling. LinkedOut
                // kept the typed name open and showed a folder that no longer
                // existed.
                val renamed = viewModel.renameFolder(from, name)
                if (open == from && renamed != null) open = renamed
                renaming = null
            },
            onDismiss = { renaming = null }
        )
    }

    deleting?.let { name ->
        DeleteFolderDialog(
            name = name,
            count = rows.count { it.folder == name },
            onDelete = {
                haptics.done()
                viewModel.deleteFolder(name)
                if (open == name) open = null
                deleting = null
            },
            onDismiss = { deleting = null }
        )
    }

    // The system gesture goes back, no bar and no arrow. The page's ground is painted under the whole app, see MainActivity.
    val settings by store.settings.collectAsState()
    FoldersContent(
        rows = rows,
        folders = folders,
        open = open,
        snapFraction = settings.foldersButtonSnap,
        onSnapFraction = { fraction -> store.update { it.copy(foldersButtonSnap = fraction) } },
        onToggle = { name -> open = if (open == name) null else name },
        onRename = { renaming = it },
        onDelete = { deleting = it },
        onFile = { row, name ->
            // Filing is moving, so it answers like something taken.
            haptics.firm()
            viewModel.setFolder(row.handle, if (row.folder == name) FollowedAccount.MAIN else name)
        },
        onCreate = { creating = true }
    )
}

/**
 * The page of [FoldersScreen] without its view model, dialogs or store: the same list and the same button, drawn from
 * what it is given, so the screenshot tests draw the real page. State hoisting, as Frontr's FoldersContent.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/accounts/FoldersScreen.kt#FoldersContent
 */
@Composable
internal fun FoldersContent(
    rows: List<AccountRow>,
    folders: List<String>,
    open: String?,
    snapFraction: Float?,
    onSnapFraction: (Float) -> Unit,
    onToggle: (String) -> Unit,
    onRename: (String) -> Unit,
    onDelete: (String) -> Unit,
    onFile: (AccountRow, String) -> Unit,
    onCreate: () -> Unit
) {
    val density = LocalDensity.current
    val statusTop = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
    val navigationBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    // The extended button's measured height (200 % text makes it taller): the room left under the last folder follows it.
    var buttonHeight by remember { mutableStateOf(with(density) { TopActionSize.roundToPx() }) }
    Box(Modifier.fillMaxSize()) {
        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp + LocalReadableInset.current,
                end = 16.dp + LocalReadableInset.current,
                top = 0.dp,
                // The button's measured height, its 16 dp margin and a 16 dp gap.
                bottom = navigationBottom + 16.dp + with(density) { buttonHeight.toDp() } + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // The title on the page, no zone, first in the list: it scrolls away with it.
            item(key = "title") {
                Box(
                    Modifier.fillMaxWidth().padding(top = statusTop + 16.dp, bottom = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) { BarTitle("Folders") }
                }
            }
            items(folders, key = { it }) { name ->
                FolderZone(
                    name = name,
                    rows = rows,
                    open = open == name,
                    onToggle = { onToggle(name) },
                    onRename = { onRename(name) },
                    onDelete = { onDelete(name) },
                    onFile = { row -> onFile(row, name) }
                )
            }
        }
        MovableAction(
            extended = true,
            onHeight = { buttonHeight = it },
            icon = MtgaIcons.Add,
            label = "New folder",
            snapFraction = snapFraction,
            onSnapFraction = onSnapFraction,
            onClick = onCreate,
            // Never moved, it starts at the bottom centre (the bottom edge's middle on the snap ring), within both thumbs' reach.
            startFraction = 2.5f
        )
    }
}

// The long press menu is HoldMenu as PostActionsOverlay opens it: a flag, the row's bounds, the row drawn again as `held`.
// https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/accounts/FoldersScreen.kt#FolderZone
@Composable
private fun FolderZone(
    name: String,
    rows: List<AccountRow>,
    open: Boolean,
    onToggle: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onFile: (AccountRow) -> Unit
) {
    val editable = name != FollowedAccount.MAIN
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var menuOpen by remember { mutableStateOf(false) }
    if (menuOpen && editable) {
        val widthDp = with(LocalDensity.current) { bounds.width.toDp() }
        HoldMenu(
            bounds = bounds,
            actions = listOf(
                HoldAction(RenameIcon, "Rename", run = onRename),
                HoldAction(MtgaIcons.Delete, "Delete", danger = true, run = onDelete)
            ),
            onDismiss = { menuOpen = false }
        ) {
            Box(Modifier.width(widthDp)) { FolderBody(name, rows, open, editable, {}, {}, {}, {}, {}) }
        }
    }
    Box(
        Modifier
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .graphicsLayer { alpha = if (menuOpen) 0f else 1f }
    ) {
        FolderBody(name, rows, open, editable, onToggle, { menuOpen = editable }, onRename, onDelete, onFile)
    }
}

// The fades read the theme's expressive effects springs (Suite U19, 2026-12-03).
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#MotionScheme
// not ported: standard, expressive (the theme chooses the scheme, this reads the one it holds)
// https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/accounts/FoldersScreen.kt#FolderBody
@Composable
private fun FolderBody(
    name: String,
    rows: List<AccountRow>,
    open: Boolean,
    editable: Boolean,
    onToggle: () -> Unit,
    onHold: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onFile: (AccountRow) -> Unit
) {
    val motionScheme = MaterialTheme.motionScheme
    val count = rows.count { it.folder == name }
    val turn by animateFloatAsState(if (open) 180f else 0f, motionScheme.defaultSpatialSpec(), label = "chevron")
    ZoneSurface(
        shape = ShapeDefaults.ExtraLarge,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth()) {
            // A transparent tap target inside the zone: a tap opens or closes it, a long press holds it.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "$name, ${if (open) "open" else "closed"}" }
                    .combinedClickable(role = Role.Button, onClick = onToggle, onLongClick = onHold)
                    .heightIn(min = 64.dp)
                    .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    WrappedName(name, MaterialTheme.typography.titleMedium)
                    // https://github.com/androidx/androidx/blob/androidx-main/compose/animation/animation/samples/src/main/java/androidx/compose/animation/samples/AnimatedContentSamples.kt#SimpleAnimatedContentSample
                    // not ported: foo, bar, baz (the sample's own demo functions), simpleAnimatedContentSample (used here, inline)
                    // The count changes by fade through, never at once.
                    AnimatedContent(
                        targetState = when (count) {
                            0 -> "Empty"
                            1 -> "1 account"
                            else -> "$count accounts"
                        },
                        transitionSpec = {
                            (fadeIn(motionScheme.defaultEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec()))
                                .using(SizeTransform(clip = false, sizeAnimationSpec = { _, _ -> motionScheme.defaultSpatialSpec() }))
                        },
                        label = "folderCount"
                    ) { label ->
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    MtgaIcons.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 12.dp).size(24.dp).graphicsLayer { rotationZ = turn }
                )
            }

            AnimatedVisibility(
                visible = open,
                enter = expandVertically(motionScheme.defaultSpatialSpec()) + fadeIn(motionScheme.defaultEffectsSpec()),
                exit = shrinkVertically(motionScheme.defaultSpatialSpec()) + fadeOut(motionScheme.defaultEffectsSpec())
            ) {
                Column(Modifier.padding(bottom = 8.dp)) {
                    if (rows.isEmpty()) {
                        Text(
                            "Follow an account first",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(16.dp)
                        )
                    }
                    rows.forEach { row ->
                        val here = row.folder == name
                        // A row inside the folder's zone: androidx Surface(onClick), transparent, in
                        // TextButton's height, never a second glass zone.
                        Surface(
                            onClick = { onFile(row) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            // Large (16 dp), not TextButton's pill: a row of several lines is taller than wide at its
                            // ends, and a pill's half height radius clipped the avatar at its top left corner.
                            shape = ShapeDefaults.Large,
                            color = Color.Transparent,
                            // The zone is clear glass: the ink read over the halos.
                            contentColor = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = ButtonDefaults.MinHeight)
                                    .padding(ButtonDefaults.TextButtonContentPadding),
                                horizontalArrangement = Arrangement.Center,
                                // Top: the avatar stays at the first line when the text wraps; its box keeps 28 dp
                                // whatever the text column asks (a Row shrinks an unweighted child it cannot fit).
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(Modifier.size(28.dp).align(Alignment.Top)) {
                                    Avatar(url = row.avatarUrl, name = row.name ?: row.handle, size = 28.dp)
                                }
                                // The account's name, and under it the folder it is filed in when that is another one.
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    WrappedName(row.name ?: "@${row.handle}", MaterialTheme.typography.bodyMedium)
                                    if (!here) {
                                        WrappedName(
                                            row.folder,
                                            MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                // Same fade through (SimpleAnimatedContentSample).
                                AnimatedContent(
                                    targetState = here,
                                    transitionSpec = {
                                        (fadeIn(motionScheme.defaultEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec()))
                                            .using(SizeTransform(clip = false, sizeAnimationSpec = { _, _ -> motionScheme.defaultSpatialSpec() }))
                                    },
                                    label = "filedHere"
                                ) { isHere ->
                                    if (isHere) {
                                        Icon(MtgaIcons.Check, contentDescription = "Filed here", modifier = Modifier.padding(start = 8.dp).size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (editable) {
                        // Centred at the zone's bottom; the two buttons wrap under each other when they do not fit.
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            BoldButton(onClick = onRename) { Text("Rename") }
                            BoldButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A name that wraps between words and is never cut: its longest word shrinks, last, to the size at which it fits the
 * row, never under ReadableMinSize (rememberGroupLabelSize, TextAutoSize.StepBased's ladder asked of one label), so a
 * single long word is not broken across lines while a smaller size still holds it.
 */
@Composable
private fun WrappedName(text: String, style: TextStyle, color: Color = Color.Unspecified) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val size = rememberGroupLabelSize(listOf(text), style, maxWidth)
        Text(text, style = style.copy(fontSize = size), color = color)
    }
}

/**
 * Delete a folder: the title, the count of its accounts going back to Main as the one line (none for an empty folder),
 * Delete and Cancel. FoldersScreen's deleting dialog moved into a composable of its own, so a test reaches it from the
 * long press.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/accounts/FoldersScreen.kt#FoldersScreen
 */
@Composable
internal fun DeleteFolderDialog(name: String, count: Int, onDelete: () -> Unit, onDismiss: () -> Unit) {
    ZoneAlertDialog(
        onDismissRequest = onDismiss,
        // Drops touches while another app's window covers the dialog (Readers' security pass, 2026-11-25).
        refuseObscuredTaps = true,
        title = { Text("Delete $name?") },
        text = if (count == 0) null else {
            { Text("$count ${if (count == 1) "account goes" else "accounts go"} back to ${FollowedAccount.MAIN}") }
        },
        confirmButton = { BoldButton(filled = true, onClick = onDelete) { Text("Delete") } },
        dismissButton = { QuietButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// Internal so that the tests draw the app's own dialog.
// https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/accounts/FoldersScreen.kt#NameDialog
@Composable
internal fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val state = rememberDialogNameState(initial, selectAll = initial.isNotEmpty())
    val name = state.text.toString()
    ZoneAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            DialogNameField(state, "Folder name", onDone = { if (name.isNotBlank()) onConfirm(name) })
        },
        confirmButton = {
            BoldButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank(), filled = true) { Text(confirm) }
        },
        dismissButton = { QuietButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// Rename in the folder's long press menu: Material Symbols Rounded edit, as Frontr's FrontrIcons.Edit builds it.
// https://github.com/google/material-design-icons/blob/master/symbols/android/edit/materialsymbolsrounded/edit_24px.xml
private val RenameIcon: ImageVector by lazy {
    val pathData = "M200,760L257,760L648,369L591,312L200,703L200,760ZM160,840Q143,840 131.5,828.5Q120,817 120,800L120,703Q120,687 126,672.5Q132,658 143,647L648,143Q660,132 674.5,126Q689,120 705,120Q721,120 736,126Q751,132 762,144L817,200Q829,211 834.5,226Q840,241 840,256Q840,272 834.5,286.5Q829,301 817,313L313,817Q302,828 287.5,834Q273,840 257,840L160,840ZM760,256L760,256L704,200L704,200L760,256ZM619,341L591,312L591,312L648,369L648,369L619,341Z"
    ImageVector.Builder("Edit", 24.dp, 24.dp, viewportWidth = 960f, viewportHeight = 960f)
        .addPath(pathData = PathParser().parsePathString(pathData).toNodes(), fill = SolidColor(Color.White))
        .build()
}
