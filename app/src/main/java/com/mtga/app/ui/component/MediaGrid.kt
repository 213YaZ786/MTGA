package com.mtga.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

/**
 * An account's media as a grid of squares: [columns] of them, [mediaGridColumns] for the room there is, 2 dp apart, on
 * the page's one gutter. The rows are items of the page's own list, so its header scrolls away above them, and its
 * paging, its footer and its empty state stay the page's.
 *
 * https://raw.githubusercontent.com/Teskann/QuaX/master/lib/profile/media_grid/media_grid.dart#MediaGrid
 * Changed: rows of squares where QuaX lays a masonry of each picture's own ratio. The rows are laid as SMS lays the
 * pictures of a person's page (chunked, each line a Row of weights, spacers on the last):
 * https://raw.githubusercontent.com/213YaZ786/SMS/main/app/src/main/java/com/yaz/sms/feature/thread/PersonPage.kt#L312-L322
 *
 * Shared across the apps of this base: edit Modules/shared, then run sync.
 */
fun <T> LazyListScope.mediaGrid(
    items: List<T>,
    columns: Int,
    key: (T) -> String,
    modifier: Modifier = Modifier,
    itemBuilder: @Composable (T) -> Unit
) {
    items(items.chunked(columns), key = { "media " + key(it.first()) }, contentType = { "media" }) { line ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = modifier.fillMaxWidth().padding(horizontal = PageGutter).padding(bottom = 2.dp)
        ) {
            line.forEach { item -> Box(Modifier.weight(1f)) { itemBuilder(item) } }
            repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Three columns, QuaX's own count, more once each would pass 160 dp. */
fun mediaGridColumns(width: Dp): Int = (width / 160.dp).toInt().coerceAtLeast(3)

/**
 * One media of the grid: its picture cropped to the square and decoded at its size, a film's or a GIF's play mark in the
 * middle and [typeLabel] (its length) in the corner. [semanticLabel] is its name for TalkBack. [held] (mobile data,
 * Wi-Fi only): nothing is fetched until a first tap, the next one opens it.
 *
 * https://raw.githubusercontent.com/Teskann/QuaX/master/lib/profile/media_grid/media_grid.dart#_MediaGridTile
 * https://raw.githubusercontent.com/213YaZ786/SMS/main/app/src/main/java/com/yaz/sms/feature/thread/Shared.kt#PictureCell
 * not ported: _GifGridCell (platform: one player at a time in these lists)
 */
@Composable
fun MediaGridTile(
    thumbnailUrl: Any?,
    semanticLabel: String,
    typeLabel: String?,
    held: Boolean,
    onTap: () -> Unit
) {
    var open by remember(thumbnailUrl, held) { mutableStateOf(!held) }
    MediaGridCell(
        semanticLabel = semanticLabel,
        onClickLabel = if (open) null else "Load",
        onTap = { if (open) onTap() else open = true }
    ) {
        if (open) {
            AsyncImage(model = thumbnailUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (typeLabel != null) {
            LabelAndIcon(
                icon = {
                    Icon(
                        PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface, CircleShape).padding(8.dp).size(24.dp)
                    )
                },
                label = {
                    Text(
                        typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier
                            .padding(4.dp)
                            .background(MaterialTheme.colorScheme.surface, ShapeDefaults.ExtraSmall)
                            .padding(horizontal = 4.dp)
                    )
                }
            )
        }
    }
}

/**
 * The mark in the middle of the tile, the word in its bottom corner. Where the two do not fit (a narrow tile, a large font)
 * the word is measured but not placed, as the label of a NavigationBarItem that is not selected: TalkBack still says it.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/NavigationBar.kt#placeLabelAndIcon
 * not ported: the indicator, its ripple and the animated offset (platform: a tile is never selected)
 */
@Composable
private fun LabelAndIcon(icon: @Composable () -> Unit, label: @Composable () -> Unit) {
    Layout(contents = listOf(icon, label), modifier = Modifier.fillMaxSize()) { (iconMeasurables, labelMeasurables), constraints ->
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val iconPlaceable = iconMeasurables.first().measure(looseConstraints)
        val labelPlaceable = labelMeasurables.first().measure(looseConstraints)
        val containerWidth = constraints.maxWidth
        val height = constraints.maxHeight
        val iconX = ((containerWidth - iconPlaceable.width) / 2f).roundToInt()
        val iconY = ((height - iconPlaceable.height) / 2f).roundToInt()
        val labelX = 0
        val labelY = height - labelPlaceable.height
        val alwaysShowLabel = labelX + labelPlaceable.width <= iconX || labelY >= iconY + iconPlaceable.height
        layout(containerWidth, height) {
            if (alwaysShowLabel) {
                labelPlaceable.placeRelative(labelX, labelY)
            }
            iconPlaceable.placeRelative(iconX, iconY)
        }
    }
}

/**
 * The square a media is drawn in, or what stands in its place: rounded, a button whole when [onTap] is given.
 * https://raw.githubusercontent.com/213YaZ786/SMS/main/app/src/main/java/com/yaz/sms/feature/thread/Shared.kt#PictureCell
 */
@Composable
fun MediaGridCell(
    semanticLabel: String,
    modifier: Modifier = Modifier,
    onClickLabel: String? = null,
    onTap: (() -> Unit)? = null,
    body: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(ShapeDefaults.Small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (onTap != null) Modifier.clickable(onClickLabel = onClickLabel, onClick = onTap) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = semanticLabel },
        contentAlignment = Alignment.Center,
        content = body
    )
}

// Material's play_arrow, from google/material-design-icons, 24 dp grid.
private val PlayArrow: ImageVector by lazy {
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(PathParser().parsePathString("M8,5v14l11,-7z").toNodes(), fill = SolidColor(Color.Black))
        .build()
}
