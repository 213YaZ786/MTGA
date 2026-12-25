package com.mtga.app.feature.feed

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.mtga.app.core.media.rememberMediaSource
import com.mtga.app.core.model.MediaItem
import com.mtga.app.core.model.MediaType
import com.mtga.app.core.model.Post
import com.mtga.app.data.mute.MutedWord
import com.mtga.app.data.mute.mutedWordIn
import com.mtga.app.ui.component.LoadingMark
import com.mtga.app.ui.component.MediaGridCell
import com.mtga.app.ui.component.MediaGridTile
import com.mtga.app.ui.component.mutedFields
import com.mtga.app.ui.component.rememberKnownMark
import com.mtga.app.ui.component.rememberMarkUI
import com.mtga.app.ui.component.rememberMediaPolicy
import com.mtga.app.ui.icon.MtgaIcons

/**
 * One media of a post, with its place in it, for the account's grid (requests.md point 96).
 * https://raw.githubusercontent.com/Teskann/QuaX/master/lib/profile/media_grid/media_grid_items/media_grid_item.dart#MediaGridItem
 * not ported: toWidget (in app/src/main/java/com/mtga/app/ui/component/MediaGrid.kt#MediaGridTile)
 */
internal class MediaGridItem(val post: Post, val mediaIndex: Int, val media: MediaItem) {
    val key: String get() = "${post.id} $mediaIndex"
}

/**
 * Every media of the posts the page holds, in their order. A post marked sensitive is left out as PostCard leaves it
 * out, and a post folded on a muted word until it is shown on the page.
 * https://raw.githubusercontent.com/Teskann/QuaX/master/lib/profile/media_grid/media_grid_items/media_grid_item.dart#mediaItemsFromChains
 */
internal fun mediaItemsFromChains(
    tweets: List<Post>,
    mutedWords: List<MutedWord>,
    revealed: Set<String>,
    marked: (String) -> Boolean
): List<MediaGridItem> {
    val out = mutableListOf<MediaGridItem>()
    for (tweet in tweets) {
        val medias = tweet.media
        if (medias.isEmpty() || (tweet.sensitive ?: marked(tweet.id))) continue
        if (tweet.id !in revealed && mutedWordIn(mutedWords, tweet.mutedFields()) != null) continue
        for (i in medias.indices) out.add(MediaGridItem(tweet, i, medias[i]))
    }
    return out
}

/**
 * A cell of the grid by the card's own rule: a post whose mark is not read draws no picture, only that it is being
 * checked, and asks for the mark while on screen; a check that failed is tried again by a tap.
 * https://raw.githubusercontent.com/Teskann/QuaX/master/lib/profile/media_grid/media_grid.dart#_MediaGridTile
 * not ported: _GifGridCell (platform: one player at a time in these lists)
 * https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/ui/component/PostCard.kt#ContentHider
 * not ported: ContentHider (in app/src/main/java/com/mtga/app/ui/component/PostCard.kt#ContentHider)
 */
@Composable
internal fun AccountMediaTile(item: MediaGridItem, onTap: () -> Unit) {
    val media = item.media
    val mark = item.post.sensitive ?: rememberKnownMark(item.post.id)
    val modui = rememberMarkUI(item.post.id, waits = mark == null)
    if (modui != null) {
        val labelName = modui.blurs.first()
        MediaGridCell(semanticLabel = labelName, onClickLabel = "Try again", onTap = modui.onRetry) {
            if (modui.running) {
                LoadingMark(size = 20.dp)
            } else {
                Icon(MtgaIcons.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    val typeLabel = mediaTypeLabel(media)
    MediaGridTile(
        thumbnailUrl = rememberMediaSource(item.post.id, item.mediaIndex, media).preview,
        semanticLabel = media.altText ?: typeLabel ?: "Photo",
        typeLabel = typeLabel,
        held = rememberMediaPolicy().hold,
        onTap = onTap
    )
}

/** A film's length, or its kind when the source gave none; nothing on a photo. */
private fun mediaTypeLabel(media: MediaItem): String? = when (media.type) {
    MediaType.PHOTO -> null
    MediaType.GIF -> media.durationLabel ?: "GIF"
    MediaType.VIDEO -> media.durationLabel ?: "Video"
}
