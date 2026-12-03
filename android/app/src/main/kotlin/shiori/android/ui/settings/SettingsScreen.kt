package shiori.android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import shiori.android.design.parts.Divider
import shiori.android.design.parts.ListRow
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.SectionLabel
import shiori.android.design.parts.SegmentedControl
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.SwitchRow
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.settings.ShioriSettings
import shiori.android.settings.ThemeMode

/** Placeholder that shows the shared controls and the settings store. Keep the signature. */
@Composable
fun SettingsScreen(container: AppContainer, navigator: Navigator) {
    val stored by container.settings.settings.collectAsStateWithLifecycle()
    val settings = stored ?: ShioriSettings()
    val scope = rememberCoroutineScope()
    fun change(block: (ShioriSettings) -> ShioriSettings) {
        scope.launch { container.settings.update(block) }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Settings", onBack = navigator::back)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .windowInsetsPadding(WindowInsets.navigationBars),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionLabel("Appearance")
            SegmentedControl(
                listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"),
                settings.theme,
                { theme -> change { it.copy(theme = theme) } },
                label = "Appearance",
            )
            SectionLabel("Downloaded")
            Column(Modifier.surface(Radius.group)) {
                SwitchRow("Download on Wi-Fi only", settings.downloadOnWifiOnly, { on -> change { it.copy(downloadOnWifiOnly = on) } })
            }
            SectionLabel("Sources")
            Column(Modifier.surface(Radius.group)) {
                ListRow("Repositories and extensions", onClick = { navigator.open(Route.Repositories) }, trailing = {
                    Icon(ShioriIcons.Forward, null, Modifier.padding(end = 16.dp), tint = Shiori.colors.accentText)
                })
                Divider()
                ListRow("Licences", onClick = { navigator.open(Route.Licences) })
            }
        }
    }
}
