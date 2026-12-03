package shiori.android.ui.repositories

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.TwoPane
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.SegmentedControl
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator
import shiori.core.Source
import shiori.engine.SourceExtension

private enum class Tab { EXTENSIONS, REPOSITORIES }

private sealed interface Detail {
    data object Repositories : Detail
    data class Extension(val extension: SourceExtension, val sources: List<Source>) : Detail
    data class Preferences(val source: Source) : Detail
}

/** Narrow: extensions or repositories, then one extension, then one source's settings. Wide: extensions at the left, the rest at the right. */
@Composable
fun RepositoriesScreen(container: AppContainer, navigator: Navigator) {
    val model = viewModel { RepositoriesViewModel(container.sources) }
    val state by model.state.collectAsStateWithLifecycle()
    val installed by container.sources.installedSources.collectAsStateWithLifecycle()
    val twoPane = LocalWindowLayout.current.twoPane

    var chosenTab by rememberSaveable { mutableStateOf<Tab?>(null) }
    val tab = chosenTab ?: if (state.repositories?.isEmpty() == true) Tab.REPOSITORIES else Tab.EXTENSIONS
    var openExtension by rememberSaveable { mutableStateOf<String?>(null) }
    var openSource by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val search = rememberTextFieldState()
    val list = rememberLazyListState()

    val extension = state.extensions?.firstOrNull { it.packageName == openExtension && it.isInstalled }
    val sources = installed.orEmpty().filter { it.extensionPackageName == extension?.packageName }
    val source = sources.firstOrNull { it.id == openSource }
    val closeDetail = { if (source != null) openSource = null else openExtension = null }
    BackHandler(enabled = extension != null) { closeDetail() }

    // After process death the question is asked again, from a fresh check.
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(model) {
        val (id, action) = asked?.split('|') ?: return@LaunchedEffect
        if (model.state.value.prompts.isEmpty()) model.run(id, ExtensionAction.valueOf(action))
    }
    val prompt = state.prompts.firstOrNull()
    LaunchedEffect(prompt) { asked = prompt?.let { "${it.packageName}|${it.action}" } }

    val detailTitle = source?.name ?: extension?.name
    // Movable: folding from one layout to the other keeps filters, scroll positions and dialogs.
    val extensions = remember(model) {
        movableContentOf { edge: PaddingValues, selected: String? ->
            ExtensionsPane(
                state, model, search, list, edge, selected,
                onOpen = {
                    openSource = null
                    openExtension = it.packageName
                },
                onAddRepository = { adding = true },
            )
        }
    }
    val detail = remember(model) {
        movableContentOf { shown: Detail, modifier: Modifier ->
            when (shown) {
                is Detail.Preferences -> SourcePreferencesPane(container.sources, shown.source, modifier)
                is Detail.Extension -> ExtensionDetail(shown.extension, shown.sources, state, model, { openSource = it.id }, modifier)
                Detail.Repositories -> RepositoryPane(state, model, { adding = true }, modifier)
            }
        }
    }
    val shown = when {
        source != null -> Detail.Preferences(source)
        extension != null -> Detail.Extension(extension, sources)
        else -> Detail.Repositories
    }

    Column(Modifier.fillMaxSize()) {
        val showsDetail = extension != null && !twoPane
        ScreenHeader(
            if (showsDetail) detailTitle.orEmpty() else "Sources",
            onBack = if (showsDetail) ({ navigator.backButton(closeDetail) }) else navigator::back,
            actions = {
                if (!showsDetail) ShioriIconButton(ShioriIcons.Retry, "Check for updates", { model.load(refresh = true) }, enabled = !state.loading)
            },
        )
        if (twoPane) {
            TwoPane(
                first = { extensions(PaddingValues(start = 20.dp, end = 16.dp), extension?.packageName) },
                second = {
                    Column(Modifier.fillMaxSize()) {
                        PaneHeader(detailTitle ?: "Repositories", closeDetail.takeIf { extension != null })
                        Box(Modifier.weight(1f)) { detail(shown, Modifier.padding(start = 16.dp, end = 32.dp)) }
                    }
                },
                modifier = Modifier.weight(1f),
            )
        } else {
            if (!showsDetail) {
                SegmentedControl(
                    listOf(Tab.EXTENSIONS to "Extensions", Tab.REPOSITORIES to "Repositories"),
                    tab,
                    { chosenTab = it },
                    label = "Show",
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }
            Box(Modifier.weight(1f)) {
                if (!showsDetail && tab == Tab.EXTENSIONS) extensions(PaddingValues(horizontal = 16.dp), null) else detail(shown, Modifier.padding(horizontal = 16.dp))
            }
        }
    }
    if (adding) {
        AddRepositoryDialog(state, model) {
            adding = false
            model.clearAddError()
        }
    }
    if (prompt != null) TrustDialog(prompt, model::confirm) { model.dismiss(prompt) }
}

@Composable
private fun PaneHeader(title: String, onBack: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = if (onBack == null) 20.dp else 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) ShioriIconButton(ShioriIcons.Back, "Back to repositories", onBack, tint = Shiori.colors.text)
        Text(title, Modifier.weight(1f).semantics { heading() }, color = Shiori.colors.text, style = ShioriType.paneTitle)
    }
}
