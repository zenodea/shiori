package shiori.android.ui.repositories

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
fun RepositoriesScreen(container: AppContainer, navigator: Navigator) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Repositories", onBack = navigator::back)
        EmptyState(ShioriIcons.Plus, "Repositories", "This screen is not built yet.")
    }
}
