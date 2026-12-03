package shiori.android.ui.repositories

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import shiori.android.design.parts.Radius
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/** A labelled text field; [error] is shown and announced below it. */
@Composable
fun LineField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    error: String? = null,
    enabled: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text,
    onDone: () -> Unit = {},
) {
    val colors = Shiori.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = colors.textMuted, style = ShioriType.label)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(Radius.row)
                .background(colors.sunken)
                .border(1.dp, if (error == null) colors.controlBorder else colors.accentText, Radius.row)
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (state.text.isEmpty()) Text(placeholder, color = colors.textMuted, style = ShioriType.input)
            BasicTextField(
                state = state,
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent {
                    // A real keyboard's Enter would start a second line.
                    val enter = it.key == Key.Enter || it.key == Key.NumPadEnter
                    if (enter && it.type == KeyEventType.KeyDown) onDone()
                    enter
                }.semantics {
                    contentDescription = label
                    if (error != null) error(error)
                },
                enabled = enabled,
                textStyle = ShioriType.input.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                // An address wraps, so all of it can be read before it is added.
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = keyboard,
                    imeAction = ImeAction.Done,
                ),
                onKeyboardAction = { onDone() },
            )
        }
        if (error != null) {
            val inView = remember { BringIntoViewRequester() }
            LaunchedEffect(error) { inView.bringIntoView() }
            Text(error, Modifier.bringIntoViewRequester(inView).semantics { liveRegion = LiveRegionMode.Polite }, color = colors.accentText, style = ShioriType.meta)
        }
    }
}
