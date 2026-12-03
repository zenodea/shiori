package shiori.android.ui.browse

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.ShioriIcons
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator
import shiori.android.shell.HeaderIcon
import shiori.android.shell.HeaderSettingsButton

/** Placeholder. Keep the signature. */
@Composable
fun BrowseScreen(container: AppContainer, navigator: Navigator) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Browse", leading = { HeaderIcon() }, actions = { HeaderSettingsButton(navigator) })
        EmptyState(ShioriIcons.Compass, "Browse", "This screen is not built yet.")
    }
}
