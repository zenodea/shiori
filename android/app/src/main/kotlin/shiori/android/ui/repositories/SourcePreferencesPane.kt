package shiori.android.ui.repositories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import shiori.android.catalog.forUser
import shiori.android.design.parts.Divider
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ErrorState
import shiori.android.design.parts.ListRow
import shiori.android.design.parts.Radius
import shiori.android.design.parts.RoseSwitch
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.SkeletonRows
import shiori.android.design.parts.SwitchRow
import shiori.android.design.parts.fadingEdges
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.core.Source
import shiori.engine.SourcePreference
import shiori.engine.SourcePreferenceValue
import shiori.engine.SourcesFacade

internal data class PreferencesState(
    val preferences: List<SourcePreference>? = null,
    val error: String? = null,
)

internal class SourcePreferencesViewModel(private val sources: SourcesFacade, private val sourceId: String) : ViewModel() {
    private val mutableState = MutableStateFlow(PreferencesState())
    val state: StateFlow<PreferencesState> = mutableState.asStateFlow()

    init {
        load()
    }

    fun load() = attempt { read() }

    fun set(key: String, value: SourcePreferenceValue) = attempt {
        sources.setSourcePreference(sourceId, key, value)
        // The source may change other settings with it.
        read()
    }

    private suspend fun read() {
        val list = sources.sourcePreferences(sourceId)
        mutableState.update { it.copy(preferences = list) }
    }

    private fun attempt(block: suspend () -> Unit) {
        viewModelScope.launch {
            mutableState.update { it.copy(error = null) }
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { it.copy(error = failure.forUser()) }
            }
        }
    }
}

/** What the source itself lets people set. */
@Composable
internal fun SourcePreferencesPane(facade: SourcesFacade, source: Source, modifier: Modifier = Modifier) {
    val model = viewModel(key = "preferences:${source.id}") { SourcePreferencesViewModel(facade, source.id) }
    val state by model.state.collectAsStateWithLifecycle()
    var editing by rememberSaveable(source.id) { mutableStateOf<String?>(null) }
    val preferences = state.preferences
    when {
        preferences == null && state.error != null -> ErrorState("Settings can’t be loaded", state.error.orEmpty(), onAction = { model.load() })
        preferences == null -> SkeletonRows(3, modifier)
        preferences.isEmpty() -> EmptyState(ShioriIcons.Sliders, "No settings", "${source.name} has nothing to set.")
        else -> {
            val scroll = rememberScrollState()
            Column(
                Modifier.fillMaxSize().fadingEdges(scroll).verticalScroll(scroll).then(modifier)
                    .windowInsetsPadding(WindowInsets.navigationBars).padding(top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.error?.let {
                    Text(it, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = Shiori.colors.accentText, style = ShioriType.body)
                }
                Column(Modifier.fillMaxWidth().surface(Radius.group)) {
                    preferences.forEachIndexed { index, preference ->
                        if (index > 0) Divider()
                        PreferenceRow(preference, { editing = preference.key }) { model.set(preference.key, it) }
                    }
                }
            }
        }
    }
    preferences?.firstOrNull { it.key == editing && it.enabled }?.let { preference ->
        val close = { editing = null }
        fun save(value: SourcePreferenceValue) {
            editing = null
            model.set(preference.key, value)
        }
        when (preference) {
            is SourcePreference.Choice -> ChoiceDialog(
                preference.title, preference.entries.map { (label, value) -> value to label }, preference.selected.orEmpty(), close,
            ) { save(SourcePreferenceValue.Text(it)) }
            is SourcePreference.MultiChoice -> MultiChoiceDialog(
                preference.title, preference.entries.map { (label, value) -> value to label }, preference.selected, close,
            ) { save(SourcePreferenceValue.Choices(it)) }
            is SourcePreference.Text -> TextDialog(preference.title, preference.value, close) { save(SourcePreferenceValue.Text(it)) }
            is SourcePreference.Toggle -> {}
        }
    }
}

@Composable
private fun PreferenceRow(preference: SourcePreference, onEdit: () -> Unit, onSet: (SourcePreferenceValue) -> Unit) {
    if (preference is SourcePreference.Toggle && preference.enabled) {
        SwitchRow(
            preference.title, preference.checked, { onSet(SourcePreferenceValue.Bool(it)) },
            detail = preference.summary?.takeIf { it.isNotBlank() },
        )
        return
    }
    ListRow(
        preference.title,
        if (preference.enabled) Modifier.padding(start = 4.dp) else Modifier.padding(start = 4.dp).alpha(0.5f).semantics { disabled() },
        detail = preference.shownValue(),
        titleLines = 4,
        minHeight = 56.dp,
        onClick = onEdit.takeIf { preference.enabled },
        trailing = { if (preference is SourcePreference.Toggle) RoseSwitch(preference.checked, Modifier.padding(horizontal = 16.dp)) },
    )
}

/** "%s" in a summary stands for the value, as in Android's own settings. */
internal fun SourcePreference.shownValue(): String? {
    val value = when (this) {
        is SourcePreference.Choice -> entries.firstOrNull { it.second == selected }?.first
        is SourcePreference.MultiChoice -> entries.filter { it.second in selected }.joinToString { it.first }
        is SourcePreference.Text, is SourcePreference.Toggle -> null
    }
    val text = summary?.takeIf { it.isNotBlank() } ?: return value?.takeIf { it.isNotBlank() }
    return if ("%s" in text) text.replace("%s", value.orEmpty()) else text
}
