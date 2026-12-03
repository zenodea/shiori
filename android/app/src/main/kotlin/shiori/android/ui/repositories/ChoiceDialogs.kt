package shiori.android.ui.repositories

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.Radius
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

@Composable
internal fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, selected: T, onDismiss: () -> Unit, onChoose: (T) -> Unit) {
    PaneDialog(title, onDismiss, actions = { SecondaryButton("Cancel", onDismiss) }) {
        Column(Modifier.selectableGroup()) {
            options.forEach { (value, label) ->
                val on = value == selected
                OptionRow(label, Modifier.opensHere(on).selectable(on, role = Role.RadioButton) { onChoose(value) }) {
                    if (on) Icon(ShioriIcons.Check, null, Modifier.size(18.dp), tint = Shiori.colors.accentText)
                }
            }
        }
    }
}

/** A list that opens scrolls to this when it is the [current] choice. */
@Composable
internal fun Modifier.opensHere(current: Boolean): Modifier {
    val view = remember { BringIntoViewRequester() }
    if (current) {
        LaunchedEffect(view) {
            // Once it is laid out.
            withFrameNanos {}
            view.bringIntoView()
        }
    }
    return bringIntoViewRequester(view)
}

@Composable
internal fun MultiChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf(selected.toList()) }
    PaneDialog(title, onDismiss, dismissOutside = false, actions = {
        SecondaryButton("Cancel", onDismiss)
        PrimaryButton("Save", { onSave(chosen.toSet()) })
    }) {
        Column {
            options.forEach { (value, label) ->
                val on = value in chosen
                OptionRow(label, Modifier.toggleable(on, role = Role.Checkbox) { chosen = if (it) chosen + value else chosen - value }) { CheckMark(on) }
            }
        }
    }
}

@Composable
internal fun TextDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val text = rememberTextFieldState(initial)
    PaneDialog(title, onDismiss, dismissOutside = false, actions = {
        SecondaryButton("Cancel", onDismiss)
        PrimaryButton("Save", { onSave(text.text.toString()) })
    }) { LineField(text, title) { onSave(text.text.toString()) } }
}

@Composable
private fun OptionRow(label: String, modifier: Modifier, mark: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Radius.row).then(modifier).heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = Shiori.colors.text, style = ShioriType.body)
        mark()
    }
}

@Composable
private fun CheckMark(on: Boolean) {
    val colors = Shiori.colors
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.size(22.dp).background(if (on) colors.accent else Color.Transparent, shape)
            .border(2.dp, if (on) colors.accent else colors.textMuted, shape),
        Alignment.Center,
    ) { if (on) Icon(ShioriIcons.Check, null, Modifier.size(14.dp), tint = colors.onAccent) }
}
