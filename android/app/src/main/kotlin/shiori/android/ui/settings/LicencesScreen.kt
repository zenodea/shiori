package shiori.android.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.ShioriIcons
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator

/** Placeholder. Keep the signature. */
@Composable
fun LicencesScreen(container: AppContainer, navigator: Navigator) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Licences", onBack = navigator::back)
        EmptyState(ShioriIcons.Book, "Licences", "This screen is not built yet.")
    }
}
