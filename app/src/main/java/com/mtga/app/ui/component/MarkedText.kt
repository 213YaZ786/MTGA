package com.mtga.app.ui.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle

/**
 * The typed words marked in a text (requests.md point 72): every match of every word, in any case, drawn with the
 * SpanStyle given, as Gmail and Google Keep mark a match. Frontr's ui/component/MarkedText.kt line for line, itself
 * ported from https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui-text/samples/src/main/java/androidx/compose/ui/text/samples/AnnotatedStringBuilderSamples.kt#AnnotatedStringBuilderWithStyleSample
 * (buildAnnotatedString, withStyle(SpanStyle) around append, toAnnotatedString).
 * not ported: the sample's Color.Green (the theme's colours come in through the SpanStyle).
 */
fun annotatedStringWithStyle(text: String, typed: String, style: SpanStyle): AnnotatedString {
    // Which characters sit inside a match; matches of several words, or one inside another, merge by themselves.
    val matched = BooleanArray(text.length)
    for (word in typed.split(' ', '\n', '\t')) {
        if (word.isEmpty()) continue
        for (start in 0..text.length - word.length) {
            if (text.regionMatches(start, word, 0, word.length, ignoreCase = true)) {
                for (at in start until start + word.length) matched[at] = true
            }
        }
    }
    return buildAnnotatedString {
        var from = 0
        while (from < text.length) {
            var to = from
            while (to < text.length && matched[to] == matched[from]) to++
            if (matched[from]) {
                withStyle(style) {
                    // The marked run
                    append(text.substring(from, to))
                }
            } else {
                append(text.substring(from, to))
            }
            from = to
        }
        toAnnotatedString()
    }
}

/** [annotatedStringWithStyle] with the theme's mark: primaryContainer behind, onPrimaryContainer text. */
@Composable
fun rememberMarkedText(text: String, typed: String): AnnotatedString {
    val style = SpanStyle(
        background = MaterialTheme.colorScheme.primaryContainer,
        color = MaterialTheme.colorScheme.onPrimaryContainer
    )
    return remember(text, typed, style) { annotatedStringWithStyle(text, typed, style) }
}
