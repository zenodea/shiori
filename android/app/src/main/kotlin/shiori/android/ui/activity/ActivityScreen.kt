package shiori.android.ui.activity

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
fun ActivityScreen(container: AppContainer, navigator: Navigator) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Activity", leading = { HeaderIcon() }, actions = { HeaderSettingsButton(navigator) })
        EmptyState(ShioriIcons.Activity, "Activity", "This screen is not built yet.")
    }
}
