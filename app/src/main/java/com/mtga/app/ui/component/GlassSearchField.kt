package com.mtga.app.ui.component

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.mtga.app.ui.glass.LocalGlass
import com.mtga.app.ui.glass.glassLookOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * A search field of glass, as every zone of the app: the pane bends the
 * light behind it inside its shape, no rim, the field inside stays clear.
 * [onCard] says where the field stands: true inside a glass card or dialog pane, where it takes the filled field's colour.
 */
@Composable
fun GlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onCard: Boolean,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    focusRequester: FocusRequester? = null
) {
    val shape = androidx.compose.material3.ShapeDefaults.ExtraLarge
    val clear = Color.Transparent
    val outer = LocalGlass.current
    val scheme = MaterialTheme.colorScheme
    // A clear zone on a clear card has no shape: there the field's pane takes the quiet flat tint, surfaceContainerHighest,
    // the filled field's role. Its content keeps the outer look.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/FilledTextFieldTokens.kt#ContainerColor
    val filled = remember(scheme) { glassLookOf(scheme, quiet = true, liquidZones = false) }
    CompositionLocalProvider(LocalGlass provides if (onCard && outer != null) filled else outer) {
        ZoneSurface(shape = shape, modifier = modifier) {
            CompositionLocalProvider(LocalGlass provides outer) {
                TextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    shape = shape,
                    placeholder = { Text(placeholder) },
                    leadingIcon = leadingIcon,
                    trailingIcon = trailingIcon,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = clear,
                        unfocusedContainerColor = clear,
                        disabledContainerColor = clear,
                        focusedIndicatorColor = clear,
                        unfocusedIndicatorColor = clear,
                        disabledIndicatorColor = clear,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    modifier = Modifier.fillMaxWidth().then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                )
            }
        }
    }
}
