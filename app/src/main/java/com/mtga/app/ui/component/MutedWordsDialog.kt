package com.mtga.app.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mtga.app.data.mute.MutedWord
import com.mtga.app.data.mute.MutedWordStore

private const val ONE_DAY = 24 * 60 * 60 * 1000L

/** How long a word is muted for: Bluesky's "forever", "24_hours", "7_days" and "30_days" (null is for ever). */
enum class MuteDuration(val label: String, val duration: Long?) {
    Forever("Forever", null),
    Hours24("24 hours", ONE_DAY),
    Days7("7 days", 7 * ONE_DAY),
    Days30("30 days", 30 * ONE_DAY)
}

/** What a word has left, as a row of the list says it: "Forever", "6 days left", "5 hours left", "Expired". */
fun timeLeft(expiresAt: Long?, now: Long): String {
    if (expiresAt == null) return "Forever"
    val left = expiresAt - now
    if (left <= 0) return "Expired"
    val (count, unit) = when {
        left >= ONE_DAY -> Pair((left + ONE_DAY - 1) / ONE_DAY, "day")
        left >= 60 * 60 * 1000L -> Pair((left + 60 * 60 * 1000L - 1) / (60 * 60 * 1000L), "hour")
        else -> Pair((left + 60 * 1000L - 1) / (60 * 1000L), "minute")
    }
    return "$count $unit${if (count == 1L) "" else "s"} left"
}

/**
 * The muted words as a dialog: the pane of [MutedWordsPane] in a window of its own. The list is the store's, newest
 * first. [timerIcon] is the app's own timer icon, drawn in the duration's pill.
 *
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/components/dialogs/MutedWords.tsx#MutedWordsInner
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AlertDialog.kt#BasicAlertDialog
 * not ported: MutedWordsInner (it is MutedWordsPane below)
 * not ported: MutedWordsDialog (Bluesky's own, Dialog.Outer with a global control: this function, same name, takes the store)
 * not ported: BasicAlertDialog (called as it is, for the window, the width and the pane title)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MutedWordsDialog(store: MutedWordStore, timerIcon: ImageVector, onDismiss: () -> Unit) {
    val items by store.items.collectAsState()
    val now = remember(items) { System.currentTimeMillis() }
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Box(Modifier.padding(horizontal = 8.dp)) {
            MutedWordsPane(
                words = items.asReversed(),
                now = now,
                timerIcon = timerIcon,
                onAdd = { field, rawDuration ->
                    store.addMutedWord(field, rawDuration.duration?.let { System.currentTimeMillis() + it })
                },
                onRemove = { store.removeMutedWord(it.value) },
                onDone = onDismiss
            )
        }
    }
}

/**
 * MutedWordsInner as one pane: a field and Add, the duration of the mute in a pill and a menu, the list of words each
 * with its time left and a remove button, Done. [words] come in the order they are shown; [onAdd] says whether the
 * word was taken (the field is cleared then). [pillModifier] reaches the duration pill, to anchor a menu drawn by a
 * test.
 *
 * https://raw.githubusercontent.com/bluesky-social/social-app/main/src/components/dialogs/MutedWords.tsx#MutedWordsInner
 * not ported: the explanation texts, the sanitizing of the value (the store's), the error box, the targets (tags and
 * text) and the "exclude following" toggle (muted words here are one list), the pending state and loader, the
 * preferences' loading and error states (a file is read at once), the Divider and the striped rows, Dialog.Close
 * not ported: MutedWordRow's renew menu, its confirmation prompt and the expired state (an expired word shows
 * "Expired" and is removed with its button), TargetToggle (no targets)
 * not ported: renew (an expired word is removed and added again)
 *
 * The rows and the column are Compose's own Row and LazyColumn's items, the texts Material 3's Typography: called as
 * they are, their code is not ported again.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation-layout/src/commonMain/kotlin/androidx/compose/foundation/layout/Row.kt#Row
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/lazy/LazyDsl.kt#items
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Typography.kt#Typography
 * not ported: Row, items, Typography (called as they are)
 * not ported: copy (a member of Typography, which this pane does not make)
 * not ported: equals (a member of Typography, which this pane does not make)
 * not ported: hashCode (a member of Typography, which this pane does not make)
 * not ported: toString (a member of Typography, which this pane does not make)
 */
@Composable
fun MutedWordsPane(
    words: List<MutedWord>,
    now: Long,
    timerIcon: ImageVector,
    onAdd: (String, MuteDuration) -> Boolean,
    onRemove: (MutedWord) -> Unit,
    onDone: () -> Unit,
    pillModifier: Modifier = Modifier
) {
    val field = rememberDialogNameState()
    var rawDuration by remember { mutableStateOf(MuteDuration.Forever) }
    var menuOpen by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val submit = {
        if (onAdd(field.text.toString(), rawDuration)) {
            haptics.tick()
            field.clearText()
        } else {
            haptics.reject()
        }
    }
    DialogPane {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Muted words", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Row(Modifier.padding(top = 16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    DialogNameField(
                        field, "Word or phrase", onDone = submit,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done)
                    )
                }
                BoldButton(onClick = submit, filled = true, modifier = Modifier.padding(start = 8.dp)) { Text("Add") }
            }
            Row(
                Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("For", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Box {
                    MenuPill(
                        icon = timerIcon, label = rawDuration.label, expanded = menuOpen, trailingIcon = MutedWordsIcons.ExpandMore,
                        modifier = pillModifier,
                        onClick = { menuOpen = true }
                    )
                    GlassMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuGroup(index = 0, count = 1) {
                            MuteDuration.entries.forEach { duration ->
                                SelectableDropdownMenuItem(
                                    selected = duration == rawDuration,
                                    onClick = {
                                        rawDuration = duration
                                        menuOpen = false
                                    },
                                    text = duration.label
                                )
                            }
                        }
                    }
                }
            }
            Box(Modifier.padding(vertical = 16.dp).fillMaxWidth().weight(1f, fill = false), contentAlignment = Alignment.Center) {
                if (words.isEmpty()) {
                    Text("No muted words", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(words, key = { it.value }) { word ->
                            MutedWordRow(word, timeLeft(word.expiresAt, now)) {
                                haptics.tick()
                                onRemove(word)
                            }
                        }
                    }
                }
            }
            BoldButton(onClick = onDone, filled = true, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
}

// One word with its time left, and the button that removes it.
// https://raw.githubusercontent.com/bluesky-social/social-app/main/src/components/dialogs/MutedWords.tsx#MutedWordRow
// not ported: MutedWordRow's Prompt.Basic confirmation, the renew Menu, the "in text & tags" label, the "Excludes users you follow" line
// Left-handed ([LocalLeftHanded]), the cross is laid before the word, on the thumb's side, as SearchPill's and as
// FlorisBoard's ImeUi lays its panel before or after the keyboard by OneHandedMode.
// https://raw.githubusercontent.com/florisboard/florisboard/v0.5.2/app/src/main/kotlin/dev/patrickgold/florisboard/FlorisImeService.kt#ImeUi
// not ported: ImeUi's keyboard, IME window and OneHandedPanel's sizes (only its rule: an element laid before or
// after the others of its row by OneHandedMode START or END)
@Composable
private fun MutedWordRow(word: MutedWord, left: String, remove: () -> Unit) {
    val oneHandedMode = if (LocalLeftHanded.current) OneHandedMode.START else OneHandedMode.END
    val cross: @Composable () -> Unit = {
        BoldIconButton(onClick = remove) { Icon(MutedWordsIcons.Close, contentDescription = "Remove ${word.value}", modifier = Modifier.size(24.dp)) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (oneHandedMode == OneHandedMode.START) cross()
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(word.value, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Text(left, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
        if (oneHandedMode == OneHandedMode.END) cross()
    }
}

// The dialog's own icons, so this file stands alone in every app: Material's close (24 dp grid) and Material Symbols'
// expand_more (viewport 960), the paths of the readers' icon sets.
// https://github.com/google/material-design-icons/blob/master/symbols/android/expand_more/materialsymbolsoutlined/expand_more_24px.xml
private object MutedWordsIcons {
    val Close: ImageVector by lazy {
        ImageVector.Builder("Close", 24.dp, 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(
                    "M19,6.41L17.59,5 12,10.59 6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 12,13.41 17.59,19 19,17.59 13.41,12z"
                ).toNodes(),
                fill = SolidColor(Color.Black)
            )
            .build()
    }

    val ExpandMore: ImageVector by lazy {
        ImageVector.Builder("ExpandMore", 24.dp, 24.dp, viewportWidth = 960f, viewportHeight = 960f)
            .addPath(
                pathData = PathParser().parsePathString("M480,615L240,375L296,319L480,503L664,319L720,375L480,615Z").toNodes(),
                fill = SolidColor(Color.White)
            )
            .build()
    }
}
