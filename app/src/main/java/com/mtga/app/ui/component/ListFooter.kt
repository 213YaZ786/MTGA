package com.mtga.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// The footer's states, as Frontr's FeedScreen footer (its FeedFooter enum, local to that file).
// https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/feed/FeedScreen.kt#FeedFooter
enum class FeedFooter {
    Loading, Retry, More, End;

    companion object {
        fun of(loadingMore: Boolean, canMore: Boolean, pagingFailed: Boolean): FeedFooter = when {
            loadingMore -> Loading
            canMore -> if (pagingFailed) Retry else More
            else -> End
        }
    }
}

/**
 * The end of a list read page by page, shared by a profile and a post's replies: the mark while a page comes, "Try
 * again" after a failure, [more] when a page waits, nothing at the end.
 */
// Moved whole from the profile's own footer:
// https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/feed/FeedScreen.kt#FeedScreen
// The states (mark, button, nothing) cross through nothing (no Crossfade: it makes the height jump): animateContentSize
// is the one animator of the height, so AnimatedContent's own size change snaps (requests.md point 82, Frontr's point 70).
// The fades read the theme's expressive effects springs (Suite U19).
// not ported: FeedScreen (in app/src/main/java/com/mtga/app/feature/feed/FeedScreen.kt#FeedScreen)
// not ported: opensAnotherProfile (in app/src/main/java/com/mtga/app/feature/feed/FeedScreen.kt#opensAnotherProfile)
// not ported: simpleAnimatedContentSample, foo, bar, baz (platform: the sample's own demo functions)
@Composable
fun ListFooter(footer: FeedFooter, more: String, onLoadMore: () -> Unit, modifier: Modifier = Modifier) {
    val motionScheme = MaterialTheme.motionScheme
    Box(
        modifier = modifier.fillMaxWidth().animateContentSize(motionScheme.defaultSpatialSpec()).padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = footer,
            // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/animation/animation/samples/src/main/java/androidx/compose/animation/samples/AnimatedContentSamples.kt#SimpleAnimatedContentSample
            transitionSpec = {
                (fadeIn(motionScheme.defaultEffectsSpec()) togetherWith fadeOut(motionScheme.fastEffectsSpec()))
                    .using(SizeTransform(clip = false) { _, _ -> snap() })
            },
            label = "feedFooter"
        ) { shown ->
            when (shown) {
                FeedFooter.Loading -> LoadingMark(size = 28.dp)
                FeedFooter.Retry, FeedFooter.More -> BoldButton(onClick = onLoadMore) {
                    Text(if (shown == FeedFooter.Retry) "Try again" else more)
                }
                // The end of a list says nothing (requests.md point 62).
                FeedFooter.End -> Spacer(Modifier.height(0.dp))
            }
        }
    }
}
