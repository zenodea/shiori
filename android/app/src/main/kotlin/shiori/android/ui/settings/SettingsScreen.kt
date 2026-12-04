package shiori.android.ui.settings

import shiori.android.backcover.backScreenFailure
import shiori.android.backcover.rememberBackScreen
import shiori.android.backcover.BackScreen
import android.text.format.Formatter
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import shiori.android.BuildConfig
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.TwoPane
import shiori.android.design.parts.Divider
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.SectionLabel
import shiori.android.design.parts.SegmentedControl
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.SwitchRow
import shiori.android.design.parts.fadingEdges
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.settings.PageOrder
import shiori.android.settings.ShioriSettings
import shiori.android.settings.ThemeMode
import shiori.android.ui.manga.thisDevice
import shiori.app.library.LibraryState

@Composable
fun SettingsScreen(container: AppContainer, navigator: Navigator) {
    val stored by container.settings.settings.collectAsStateWithLifecycle()
    val settings = stored ?: ShioriSettings()
    val scroll = rememberScrollState()
    val secondScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    fun change(block: (ShioriSettings) -> ShioriSettings) {
        scope.launch { container.settings.update(block) }
    }
    val backScreen = rememberBackScreen()
    val reading = @Composable {
        Group("Appearance") {
            SegmentedControl(
                listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"),
                settings.theme,
                { theme -> change { it.copy(theme = theme) } },
                label = "Appearance",
            )
        }
        Group("Reading") {
            Column(Modifier.surface(Radius.group)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Reading mode", color = Shiori.colors.text, style = ShioriType.row)
                    SegmentedControl(
                        listOf(false to "Pages", true to "Long strip"),
                        settings.longStrip,
                        { strip -> change { it.copy(longStrip = strip) } },
                        label = "Reading mode",
                        track = Shiori.colors.sunken,
                    )
                    Text("Long strip scrolls down, for manhwa. The reader has a button to change one manga only.", color = Shiori.colors.textMuted, style = ShioriType.meta)
                }
                Divider()
                SwitchRow("Space between pages in a long strip", settings.stripGaps, { on -> change { it.copy(stripGaps = on) } })
                Divider()
                SwitchRow("Long strip fills a wide screen", settings.stripFullWidth, { on -> change { it.copy(stripFullWidth = on) } })
                Divider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Page order", color = Shiori.colors.text, style = ShioriType.row)
                    SegmentedControl(
                        listOf(PageOrder.RIGHT_TO_LEFT to "Right to left", PageOrder.LEFT_TO_RIGHT to "Left to right"),
                        settings.pageOrder,
                        { order -> change { it.copy(pageOrder = order) } },
                        label = "Page order",
                        track = Shiori.colors.sunken,
                    )
                }
                Divider()
                SwitchRow("Two pages when unfolded or sideways", settings.twoPagesWhenWide, { on -> change { it.copy(twoPagesWhenWide = on) } })
                Divider()
                SwitchRow("Trim page margins", settings.trimMargins, { on -> change { it.copy(trimMargins = on) } })
                Divider()
                SwitchRow("Volume keys turn pages", settings.volumeKeysTurnPages, { on -> change { it.copy(volumeKeysTurnPages = on) } })
                Divider()
                if (backScreen != BackScreen.NOT_OFFERED) {
                    SwitchRow("Cover on the back", settings.coverOnBack, { on -> change { it.copy(coverOnBack = on) } })
                    Divider()
                }
                SwitchRow("Keep screen on", settings.keepScreenOn, { on -> change { it.copy(keepScreenOn = on) } })
            }
        }
    }
    val rest = @Composable {
        val library by container.downloads.library.collectAsStateWithLifecycle()
        Group("Downloaded") {
            Column(Modifier.surface(Radius.group)) {
                TextPair("On ${thisDevice()}", summary(library), Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
                Divider()
                SwitchRow("Download on Wi-Fi only", settings.downloadOnWifiOnly, { on -> change { it.copy(downloadOnWifiOnly = on) } })
            }
        }
        Group("Sources") {
            LinkCard("Repositories and extensions", sourcesSummary(container)) { navigator.open(Route.Repositories) }
        }
        Group("About") {
            Column(Modifier.surface(Radius.group)) {
                TextPair("Shiori", "Version ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
                Divider()
                TextPair(
                    "Cover on the back",
                    when (backScreen) {
                        BackScreen.NOT_OFFERED -> "Not offered by this device"
                        BackScreen.FOLDED -> "Offered, while unfolded"
                        BackScreen.READY -> backScreenFailure?.let { "Ready, but the last try failed: $it" } ?: "Ready"
                        BackScreen.ACTIVE -> "Showing now"
                    },
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
                Divider()
                LinkRow("Open source licences") { navigator.open(Route.Licences) }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Settings", onBack = navigator::back)
        if (LocalWindowLayout.current.twoPane) {
            TwoPane(
                first = { Pane(scroll, inner = Modifier.padding(start = 32.dp, end = 20.dp)) { reading() } },
                second = { Pane(secondScroll, inner = Modifier.padding(start = 20.dp, end = 32.dp)) { rest() } },
                modifier = Modifier.weight(1f),
            )
        } else {
            Pane(scroll, Modifier.weight(1f), Modifier.padding(horizontal = 16.dp)) {
                reading()
                rest()
            }
        }
    }
}

@Composable
private fun Pane(scroll: ScrollState, modifier: Modifier = Modifier, inner: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.fillMaxSize().fadingEdges(scroll).verticalScroll(scroll).then(inner)
            .windowInsetsPadding(WindowInsets.navigationBars).padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun Group(label: String, content: @Composable () -> Unit) {
    Column(Modifier.widthIn(max = 640.dp)) {
        SectionLabel(label)
        content()
    }
}

@Composable
private fun TextPair(title: String, detail: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = Shiori.colors.text, style = ShioriType.row)
        if (detail.isNotEmpty()) Text(detail, color = Shiori.colors.textMuted, style = ShioriType.meta.tabular())
    }
}

@Composable
private fun LinkRow(title: String, modifier: Modifier = Modifier, detail: String = "", onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextPair(title, detail, Modifier.weight(1f))
        Icon(ShioriIcons.Forward, null, Modifier.size(18.dp), tint = Shiori.colors.textMuted)
    }
}

@Composable
private fun LinkCard(title: String, detail: String, onClick: () -> Unit) =
    LinkRow(title, Modifier.surface(Radius.group).heightIn(min = 64.dp), detail, onClick)

@Composable
private fun summary(library: LibraryState): String {
    if (!library.loaded) return ""
    if (library.manga.isEmpty()) return "Nothing saved yet"
    val chapters = library.manga.sumOf { it.chapters.size }
    val size = Formatter.formatShortFileSize(LocalContext.current, library.manga.sumOf { it.sizeBytes })
    return "${library.manga.size} manga · ${if (chapters == 1) "1 chapter" else "$chapters chapters"} · $size"
}

@Composable
private fun sourcesSummary(container: AppContainer): String {
    val sources by container.sources.installedSources.collectAsStateWithLifecycle()
    val repositories by produceState<Int?>(null, sources) {
        value = try {
            container.sources.listRepositories().size
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    val sourceCount = sources?.distinctBy { it.extensionPackageName ?: it.id }?.size ?: return ""
    val sourcePart = if (sourceCount == 1) "1 source installed" else "$sourceCount sources installed"
    val repositoryPart = when (val count = repositories) {
        null -> return sourcePart
        1 -> "1 repository"
        else -> "$count repositories"
    }
    return "$repositoryPart · $sourcePart"
}
