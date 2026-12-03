package shiori.android.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import shiori.android.R
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.parts.Badge
import shiori.android.design.parts.Divider
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.nav.Navigator
import shiori.android.nav.Route

private data class SectionItem(val route: Route.Section, val label: String, val icon: ImageVector)

private val items = listOf(
    SectionItem(Route.Shelf, "Downloaded", ShioriIcons.Shelf),
    SectionItem(Route.Browse, "Browse", ShioriIcons.Compass),
    SectionItem(Route.Activity, "Activity", ShioriIcons.Activity),
)

/** A section's screen with the bar at the bottom (narrow) or the rail at the side (wide). */
@Composable
fun SectionScaffold(navigator: Navigator, selected: Route.Section, running: Int, content: @Composable () -> Unit) {
    // The same content moves between the two layouts, so folding keeps what it remembers.
    val current by rememberUpdatedState(content)
    val moving = remember { movableContentOf { current() } }
    if (LocalWindowLayout.current.useRail) {
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
        Row(Modifier.fillMaxSize()) {
            Rail(navigator, selected, running, Modifier.windowInsetsPadding(sides))
            Box(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(sides)) { moving() }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) { moving() }
            BottomBar(navigator, selected, running)
        }
    }
}

@Composable
private fun BottomBar(navigator: Navigator, selected: Route.Section, running: Int) {
    val colors = Shiori.colors
    Column(Modifier.background(colors.surface)) {
        Divider()
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .selectableGroup(),
        ) {
            items.forEach { SectionButton(it, it.route == selected, running, Modifier.weight(1f)) { navigator.select(it.route) } }
        }
    }
}

@Composable
private fun Rail(navigator: Navigator, selected: Route.Section, running: Int, modifier: Modifier) {
    Column(
        modifier
            .fillMaxHeight()
            .widthIn(min = 88.dp, max = 112.dp)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Scrolls on short windows, so Settings is always reachable.
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).selectableGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!LocalWindowLayout.current.isShort) {
                Image(painterResource(R.drawable.shiori_icon), null, Modifier.size(36.dp))
                Spacer(Modifier.height(6.dp))
            }
            items.forEach { SectionButton(it, it.route == selected, running, Modifier) { navigator.select(it.route) } }
        }
        ShioriIconButton(ShioriIcons.Sliders, "Settings", { navigator.open(Route.Settings) }, tint = Shiori.colors.textMuted)
    }
}

@Composable
private fun SectionButton(item: SectionItem, selected: Boolean, running: Int, modifier: Modifier, onClick: () -> Unit) {
    val colors = Shiori.colors
    val color = if (selected) colors.text else colors.textMuted
    val badge = if (item.route == Route.Activity) running else 0
    Column(
        modifier
            .clip(Radius.group)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) { if (badge > 0) stateDescription = "$badge running" }
            .padding(vertical = 4.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            Box(
                Modifier.size(60.dp, 32.dp).clip(Radius.pill).background(if (selected) colors.accent else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) { Icon(item.icon, null, Modifier.size(20.dp), tint = if (selected) colors.onAccent else color) }
            // Selected, the pill is rose too: the badge would not show on it.
            if (badge > 0 && !selected) Badge(badge, Modifier.align(Alignment.TopEnd).clearAndSetSemantics {})
        }
        // One word never breaks: with very large text it shrinks to fit instead.
        Text(
            item.label,
            color = color,
            style = ShioriType.nav,
            textAlign = TextAlign.Center,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = ShioriType.nav.fontSize),
        )
    }
}

/** The Settings button of a section's header. The rail has its own, so it shows only with the bar. */
@Composable
fun HeaderSettingsButton(navigator: Navigator) {
    if (!LocalWindowLayout.current.useRail) {
        ShioriIconButton(ShioriIcons.Sliders, "Settings", { navigator.open(Route.Settings) })
    }
}

/** The app icon before a section's title; the rail has its own. */
@Composable
fun HeaderIcon() {
    if (!LocalWindowLayout.current.useRail) {
        Image(painterResource(R.drawable.shiori_icon), null, Modifier.padding(end = 10.dp).size(28.dp))
    }
}
