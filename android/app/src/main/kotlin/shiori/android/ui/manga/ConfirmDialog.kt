package shiori.android.ui.manga

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.WindowLayout
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.Radius
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/** Asks before something is deleted. Keeps clear of a separating hinge. */
@Composable
internal fun ConfirmDialog(title: String, message: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val colors = Shiori.colors
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
                .padding(beyondHinge(LocalWindowLayout.current))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .surface(Radius.pane)
                    .pointerInput(Unit) { detectTapGestures {} } // not a tap outside
                    .semantics { paneTitle = title }
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(title, Modifier.semantics { heading() }, color = colors.text, style = ShioriType.paneTitle)
                Text(message, Modifier.padding(bottom = 10.dp), color = colors.textMuted, style = ShioriType.body)
                PrimaryButton(confirm, onConfirm, Modifier.fillMaxWidth())
                SecondaryButton("Cancel", onDismiss, Modifier.fillMaxWidth())
            }
        }
    }
}

/** Leaves free only the pane after a hinge nothing may sit on. */
private fun beyondHinge(layout: WindowLayout): PaddingValues {
    val hinge = layout.hinge?.takeIf { it.isSeparating } ?: return PaddingValues()
    return if (hinge.isVertical) PaddingValues(start = hinge.bounds.right) else PaddingValues(top = hinge.bounds.bottom)
}
