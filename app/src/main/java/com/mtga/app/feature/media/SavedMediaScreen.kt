package com.mtga.app.feature.media

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import com.mtga.app.R
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mtga.app.navigation.LocalReadableInset
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.ui.component.EmptyZone
import com.mtga.app.ui.component.PageGutter
import com.mtga.app.ui.component.BoldIconButton
import com.mtga.app.ui.component.QuietButton
import com.mtga.app.ui.component.BarTitle
import com.mtga.app.ui.component.FloatingTopBar
import com.mtga.app.ui.component.pageCanScroll
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.mtga.app.ui.component.plus
import com.mtga.app.ui.icon.MtgaIcons
import org.koin.androidx.compose.koinViewModel

/**
 * What the app has saved so posts can be read with no network.
 *
 * A lazy grid of small pictures, an account's heading above its media: with
 * thousands of saved videos only the cells in view exist, each picture is
 * decoded at the size of its cell (Coil reads the size from the layout), and
 * a video shows its saved still, never a frame decoded for the grid. A tap
 * opens the post. Google Photos and Apple Photos list saved items the same
 * way, lazily and with small thumbnails.
 *
 * The copies in the app's own folder sit where Android 11 and later keep them
 * out of the Files app; the ones saved by hand are in Downloads/MTGA and are
 * listed here too, but only the app's own copies are deleted from this screen.
 *
 * Built on this screen's own previous version, https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/feature/media/SavedMediaScreen.kt
 * and Compose's lazy grid (https://developer.android.com/develop/ui/compose/lists#lazy-grids).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedMediaScreen(
    onBack: () -> Unit,
    onOpenPost: (String) -> Unit,
    viewModel: SavedMediaViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    // The bar folds away going down and returns only at the grid's top, the grid full screen.
    // The grid's state is made here: it stays at "cannot scroll" while no grid is drawn (pageCanScroll).
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#exitUntilCollapsedScrollBehavior
    // not ported: exitUntilCollapsedScrollBehavior (Material 3's TopAppBarDefaults function is called as it is)
    val gridState = rememberLazyGridState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = { pageCanScroll(gridState) })
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        // The page's ground is painted under the whole app, see MainActivity.
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            FloatingTopBar(
                scrollBehavior = scrollBehavior,
                title = { BarTitle("Saved media") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MtgaIcons.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (state.rows.isEmpty()) {
                if (state.loading) {
                    Text(
                        "Reading the folder",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp)
                    )
                } else {
                    // The state alone, one title and one instruction (requests.md point 62).
                    EmptyZone(
                        title = "Nothing saved yet",
                        message = "Turn on saving in Settings, Media.",
                        modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = LocalReadableInset.current)
                    )
                }
                return@Box
            }

            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(CELL_MIN),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = LocalReadableInset.current + PageGutter,
                    end = LocalReadableInset.current + PageGutter,
                    bottom = 24.dp
                ).plus(padding),
                horizontalArrangement = Arrangement.spacedBy(GAP),
                verticalArrangement = Arrangement.spacedBy(GAP)
            ) {
                item(key = "total", span = { GridItemSpan(maxLineSpan) }, contentType = "total") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                        Text(
                            pluralStringResource(R.plurals.files, state.fileCount, state.fileCount),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (state.appBytes > 0) {
                            Text(
                                Formatter.formatShortFileSize(context, state.appBytes) + " in the app's folder",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                items(
                    state.rows,
                    key = { it.key },
                    span = { row ->
                        if (row is SavedCell) GridItemSpan(1) else GridItemSpan(maxLineSpan)
                    },
                    contentType = {
                        when (it) {
                            is SavedHeader -> "header"
                            is SavedPostBar -> "post"
                            is SavedCell -> "cell"
                        }
                    }
                ) { row ->
                    when (row) {
                        is SavedHeader -> AccountHeader(row) { viewModel.deleteAccount(row.handle) }
                        is SavedPostBar -> PostBar(row, { onOpenPost(row.postId) }) { viewModel.deletePost(row.postId) }
                        is SavedCell -> Cell(row) { onOpenPost(row.postId) }
                    }
                }
            }
        }
    }
}

/** An account's name and count above its cells, with the delete of its copies when it has any. */
@Composable
private fun AccountHeader(header: SavedHeader, onDelete: () -> Unit) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text("@${header.handle}", style = MaterialTheme.typography.titleSmall)
            Text(
                pluralStringResource(R.plurals.files, header.files, header.files) +
                    if (header.appFiles > 0) ", " + Formatter.formatShortFileSize(context, header.appBytes) + " in the app" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (header.appFiles > 0) {
            BoldButton(onClick = onDelete) { Text("Delete copies") }
        }
    }
}

/**
 * A post's line: its file count opens the post, the bin deletes its copies in
 * the app's folder. Same buttons and words as the previous version of this
 * screen, https://github.com/213YaZ786/MTGA/blob/main/app/src/main/java/com/mtga/app/feature/media/SavedMediaScreen.kt
 */
@Composable
private fun PostBar(bar: SavedPostBar, onOpen: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        QuietButton(onClick = onOpen) {
            Text(
                pluralStringResource(R.plurals.files, bar.files, bar.files) +
                    if (bar.appBytes > 0) ", " + Formatter.formatShortFileSize(context, bar.appBytes) else ""
            )
        }
        BoldIconButton(onClick = onDelete) {
            Icon(MtgaIcons.Delete, contentDescription = "Delete this post's media")
        }
    }
}

/**
 * One saved media. Its picture is drawn by Coil at the cell's size through the
 * isolated decoder like every picture of the app. The cell has a shape (a
 * square, as wide as the grid gives) and no text, so nothing in it can break.
 */
@Composable
private fun Cell(cell: SavedCell, onOpen: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onOpen),
        contentAlignment = Alignment.Center
    ) {
        if (cell.thumb != null) {
            AsyncImage(
                model = cell.thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (cell.video) {
            Icon(
                MtgaIcons.Play,
                contentDescription = "Video",
                tint = if (cell.thumb != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

private val CELL_MIN = 104.dp
// SMS's TileGap (PersonActions.kt), the gap Connection check and Folders took: 4 dp let the cells touch.
private val GAP = 10.dp
