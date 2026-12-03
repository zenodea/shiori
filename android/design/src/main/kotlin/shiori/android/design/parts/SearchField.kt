package shiori.android.design.parts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/**
 * Pill search field. Keep the text with `rememberTextFieldState()`, which survives folding and
 * process death. [placeholder] is also the accessible name; [busy] shows the small spinner.
 */
@Composable
fun SearchField(
    state: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    onSearch: () -> Unit = {},
) {
    val colors = Shiori.colors
    val focus = LocalFocusManager.current
    val modes = LocalInputModeManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .surface(Radius.pill, border = colors.fieldBorder)
            .heightIn(min = 48.dp)
            .padding(start = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(ShioriIcons.Search, null, Modifier.size(18.dp), tint = colors.textMuted)
        Box(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (state.text.isEmpty() && !focused) Text(placeholder, color = colors.textMuted, style = ShioriType.input, maxLines = 1)
            BasicTextField(
                state = state,
                modifier = Modifier.fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent {
                        // With a real keyboard, focus that is cleared jumps to the first button of the screen.
                        val enter = it.key == Key.Enter || it.key == Key.NumPadEnter
                        if (enter && it.type == KeyEventType.KeyDown) {
                            keyboard?.hide()
                            onSearch()
                        }
                        enter
                    }
                    .semantics { contentDescription = placeholder },
                textStyle = ShioriType.input.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = {
                    // Some on-screen keyboards turn a real keyboard's Enter into this; then the focus stays too.
                    if (modes.inputMode == InputMode.Touch) focus.clearFocus() else keyboard?.hide()
                    onSearch()
                },
            )
        }
        when {
            busy -> Box(Modifier.size(48.dp), Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), color = colors.accentText, strokeWidth = 2.dp)
            }
            state.text.isNotEmpty() -> ShioriIconButton(ShioriIcons.Close, "Clear search", { state.clearText() }, iconSize = 18.dp)
        }
    }
}
