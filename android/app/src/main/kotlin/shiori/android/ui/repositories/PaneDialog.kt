package shiori.android.ui.repositories

import shiori.android.design.motion.Motion
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.parts.Radius
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/**
 * A dialog that stays off a half-opened hinge: in the right or bottom half. All of it scrolls, so
 * large text on a short screen never hides a button. [actions] are its buttons.
 */
@Composable
fun PaneDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissOutside: Boolean = true,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val hinge = LocalWindowLayout.current.hinge?.takeIf { it.isSeparating }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        val view = LocalView.current
        // No other app may draw over a question about trust.
        SideEffect { (view.parent as? View)?.filterTouchesWhenObscured = true }
        val half = when {
            hinge == null -> Modifier
            hinge.isVertical -> Modifier.absolutePadding(left = hinge.bounds.right)
            else -> Modifier.padding(top = hinge.bounds.bottom)
        }
        val appear = remember { Animatable(0f) }
        val come = Motion.spec<Float>(Motion.PANEL_MS)
        LaunchedEffect(Unit) { appear.animateTo(1f, come) }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = appear.value
                scaleX = 0.95f + 0.05f * appear.value
                scaleY = scaleX
            },
        ) {
            if (dismissOutside) {
                Box(
                    Modifier.fillMaxSize().clearAndSetSemantics {}
                        .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
                )
            }
            Box(half.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(16.dp), Alignment.Center) {
                Column(
                    modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .surface(Radius.pane)
                        // The surface takes touches, so only those outside dismiss. Not clickable: that would make one
                        // text of all of it for a screen reader.
                        .pointerInput(Unit) { detectTapGestures {} }
                        .semantics { paneTitle = title }
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(title, Modifier.semantics { heading() }, color = Shiori.colors.text, style = ShioriType.screenTitle)
                    content()
                    DialogActions(actions)
                }
            }
        }
    }
}

/** Side by side while they fit, otherwise one below the other. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DialogActions(actions: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { actions() }
}
