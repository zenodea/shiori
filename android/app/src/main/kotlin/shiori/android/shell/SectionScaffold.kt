package shiori.android.shell

import shiori.android.design.motion.pressScale
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import shiori.android.R
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.motion.Motion
import shiori.android.design.parts.Badge
import shiori.android.design.parts.Divider
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.nav.LocalSectionShown
import shiori.android.nav.Navigator
import shiori.android.nav.Route

private data class SectionItem(val route: Route.Section, val label: String, val icon: ImageVector)

/** The numbers on the bar. */
data class SectionBadges(val updates: Int = 0, val downloads: Int = 0) {
    fun of(section: Route.Section): Int = when (section) {
        Route.Updates -> updates
        Route.Activity -> downloads
        else -> 0
    }
}

private val items = listOf(
    SectionItem(Route.Shelf, "Library", ShioriIcons.Shelf),
    SectionItem(Route.Browse, "Browse", ShioriIcons.Compass),
    SectionItem(Route.Home, "Home", ShioriIcons.Home),
    SectionItem(Route.Updates, "Updates", ShioriIcons.Bell),
    SectionItem(Route.Activity, "Downloads", ShioriIcons.Activity),
)

/** The sections with the bar at the bottom (narrow) or the rail at the side (wide). */
@Composable
fun SectionScaffold(navigator: Navigator, selected: Route.Section, badges: SectionBadges, section: @Composable (Route.Section) -> Unit) {
    val content = @Composable { Sections(selected, section) }
    // The same content moves between the two layouts, so folding keeps what it remembers.
    val current by rememberUpdatedState(content)
    val moving = remember { movableContentOf { current() } }
    if (LocalWindowLayout.current.useRail) {
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
        Row(Modifier.fillMaxSize()) {
            Rail(navigator, selected, badges, Modifier.windowInsetsPadding(sides))
            Box(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(sides)) { moving() }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) { moving() }
            BottomBar(navigator, selected, badges)
        }
    }
}

/** Sections that were opened stay built; only [selected] is placed, so a switch is one quick crossfade. */
@Composable
private fun Sections(selected: Route.Section, section: @Composable (Route.Section) -> Unit) {
    val all = Navigator.sections
    var opened by rememberSaveable { mutableStateOf(listOf(all.indexOf(selected))) }
    if (all.indexOf(selected) !in opened) opened = opened + all.indexOf(selected)
    Box(Modifier.fillMaxSize()) {
        all.forEachIndexed { index, each ->
            if (index in opened) key(index) {
                val shown = each == selected
                val alpha = animateFloatAsState(if (shown) 1f else 0f, Motion.spec(Motion.TAB_MS), label = "section")
                val isShown = rememberUpdatedState(shown)
                CompositionLocalProvider(LocalSectionShown provides { isShown.value }) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .zIndex(if (shown) 1f else 0f)
                            .graphicsLayer { this.alpha = alpha.value }
                            .layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints)
                                layout(placeable.width, placeable.height) { if (isShown.value || alpha.value > 0f) placeable.place(0, 0) }
                            },
                    ) { section(each) }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(navigator: Navigator, selected: Route.Section, badges: SectionBadges) {
    val colors = Shiori.colors
    Column(Modifier.background(colors.surface)) {
        Divider()
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .selectableGroup(),
        ) {
            items.forEach { SectionButton(it, it.route == selected, badges, Modifier.weight(1f)) { navigator.select(it.route) } }
        }
    }
}

@Composable
private fun Rail(navigator: Navigator, selected: Route.Section, badges: SectionBadges, modifier: Modifier) {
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
            items.forEach { SectionButton(it, it.route == selected, badges, Modifier) { navigator.select(it.route) } }
        }
        ShioriIconButton(ShioriIcons.Sliders, "Settings", { navigator.open(Route.Settings) }, tint = Shiori.colors.textMuted)
    }
}

@Composable
private fun SectionButton(item: SectionItem, selected: Boolean, badges: SectionBadges, modifier: Modifier, onClick: () -> Unit) {
    val colors = Shiori.colors
    val on by animateFloatAsState(if (selected) 1f else 0f, Motion.spec(Motion.TAB_MS), label = "tab")
    val color = lerp(colors.textMuted, colors.text, on)
    val badge = badges.of(item.route)
    Column(
        modifier
            .pressScale(0.94f)
            .clip(Radius.group)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) { if (badge > 0) stateDescription = if (item.route == Route.Updates) "$badge new" else "$badge downloading" }
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            Box(
                Modifier
                    .size(60.dp, 32.dp)
                    .drawBehind {
                        val width = size.width * (0.5f + 0.5f * on)
                        drawRoundRect(colors.accent.copy(alpha = on), Offset((size.width - width) / 2, 0f), Size(width, size.height), CornerRadius(size.height / 2))
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(item.icon, null, Modifier.size(20.dp), tint = lerp(colors.textMuted, colors.onAccent, on)) }
            // Selected, the pill is rose too: the badge would not show on it.
            androidx.compose.animation.AnimatedVisibility(
                badge > 0 && !selected, Modifier.align(Alignment.TopEnd),
                enter = scaleIn(Motion.spec(Motion.FADE_MS)) + fadeIn(Motion.spec(Motion.FADE_MS)),
                exit = scaleOut(Motion.spec(Motion.TAB_MS)) + fadeOut(Motion.spec(Motion.TAB_MS)),
            ) { Badge(maxOf(badge, 1), Modifier.clearAndSetSemantics {}) }
        }
        // One word never breaks: with very large text it shrinks to fit instead.
        Text(
            item.label,
            color = color,
            style = ShioriType.nav,
            textAlign = TextAlign.Center,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 5.sp, maxFontSize = ShioriType.nav.fontSize),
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
