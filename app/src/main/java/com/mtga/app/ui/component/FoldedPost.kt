package com.mtga.app.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * A post that holds a muted word, folded in place: one glass row the post card's width, "Muted word: <word>" and Show,
 * which unfolds the post (Bluesky's PostHider: a Pressable row with the cause's name, then "Show"; the post is
 * `override`n by the tap). The name and Show sit as one group, centred; Show drops under the text when the row is
 * too narrow (the 200 % font).
 *
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/components/moderation/PostHider.tsx#PostHider
 * not ported: PostHider (it is this function, FoldedPost, named for the app)
 * not ported: the Link, href, testID and onBeforePress (the card of a reader opens its own screen), the cause's icon and
 * the learn more tap with its ModerationDetailsDialog, useModerationCauseDescription (the cause is the word), the
 * LayoutAnimation, disabled and noOverride (a muted word can always be shown), the Hide label (a shown post is the
 * post itself, the fold comes back when the screen is left), interpretFilterAsBlur and getBlurrableFilter (no
 * filters, only the word), hiderStyle, iconSize, iconStyles and the profile cache
 *
 * The row is Compose's own FlowRow, the corner Material 3's ShapeDefaults, the text style its Typography: used as they
 * are, their code is not ported again.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation-layout/src/commonMain/kotlin/androidx/compose/foundation/layout/FlowLayout.kt#FlowRow
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Shapes.kt#ShapeDefaults
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Typography.kt#Typography
 * not ported: FlowRow (called as it is)
 * not ported: ShapeDefaults (its ExtraLarge is used)
 * not ported: Typography (its bodyMedium is used)
 * not ported: copy (a member of Typography, which this row does not make)
 * not ported: equals (a member of Typography and Shapes, which this row does not make)
 * not ported: hashCode (a member of Typography and Shapes, which this row does not make)
 * not ported: toString (a member of Typography and Shapes, which this row does not make)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FoldedPost(word: String, onShow: () -> Unit) {
    ZoneSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = ShapeDefaults.ExtraLarge) {
        FlowRow(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(0.dp, Alignment.CenterVertically),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text("Muted word: $word", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            QuietButton(onClick = onShow) { Text("Show", maxLines = 1, softWrap = false) }
        }
    }
}
