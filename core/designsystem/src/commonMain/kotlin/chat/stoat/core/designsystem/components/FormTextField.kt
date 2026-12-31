package chat.stoat.core.designsystem.components

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Convenience wrapper around [TextField] that sets the [KeyboardOptions] and [VisualTransformation]
 */
@Composable
fun FormTextField(
    value: String,
    label: String,
    onChange: (it: String) -> Unit,
    modifier: Modifier = Modifier,
    type: KeyboardType = KeyboardType.Text,
    action: ImeAction = ImeAction.Done,
    supportingText: @Composable (() -> Unit)? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    /** What the action of the keyboard does, which is Enter on a real one. Best with [rememberSubmit]. */
    onSubmit: (() -> Unit)? = null,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = action),
        keyboardActions = onSubmit?.let { KeyboardActions { it() } } ?: KeyboardActions.Default,
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        label = { Text(label) },
        supportingText = supportingText,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        colors = fieldColours(),
        modifier = modifier
    )
}

/**
 * For sending a form with Enter. Holding the key repeats it, which must not send the form again:
 * servers lock an account after too many wrong passwords.
 */
@Composable
fun rememberSubmit(enabled: Boolean = true, submit: () -> Unit): () -> Unit {
    val current by rememberUpdatedState(submit)
    val currentlyEnabled by rememberUpdatedState(enabled)
    return remember {
        var last: TimeSource.Monotonic.ValueTimeMark? = null
        {
            val held = last?.let { it.elapsedNow() < 1.seconds } ?: false
            last = TimeSource.Monotonic.markNow()
            if (!held && currentlyEnabled) current()
        }
    }
}

/** For a SecureTextField with an onKeyboardAction, which Enter doesn't start unless an action is named. */
val passwordKeyboard = KeyboardOptions(
    autoCorrectEnabled = false,
    keyboardType = KeyboardType.Password,
    imeAction = ImeAction.Go,
)

/** Filled fields without the underline; the label and cursor show focus. */
@Composable
fun fieldColours(): TextFieldColors = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
)
