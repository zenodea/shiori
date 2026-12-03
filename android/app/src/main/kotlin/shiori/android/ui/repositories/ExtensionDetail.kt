package shiori.android.ui.repositories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import shiori.android.catalog.forUser
import shiori.android.design.parts.Divider
import shiori.android.design.parts.ListRow
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.Radius
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.parts.SectionLabel
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.fadingEdges
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.ui.manga.thisDevice
import shiori.core.Source
import shiori.engine.SourceExtension

/** An installed extension: update, remove, and its sources' own settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExtensionDetail(
    extension: SourceExtension,
    sources: List<Source>,
    state: RepositoriesState,
    model: RepositoriesViewModel,
    onSource: (Source) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Shiori.colors
    val id = extension.packageName
    val work = state.work[id]
    var removing by rememberSaveable(id) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().fadingEdges(scroll).verticalScroll(scroll).then(modifier)
            .windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            SourceIcon(extension.name, extension.iconUrl, size = 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(extension.name, Modifier.weight(1f, fill = false), color = colors.text, style = ShioriType.paneTitle)
                    if (extension.isNsfw) AdultLabel()
                }
                Text(extension.detail(), color = colors.textMuted, style = ShioriType.meta.tabular())
            }
        }
        val problem = state.failures[id] ?: extension.loadError?.forUser()
        when {
            work != null -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = colors.accentText, strokeWidth = 2.dp)
                Text(work.label, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.textMuted, style = ShioriType.body)
            }
            problem != null -> Text(problem, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.accentText, style = ShioriType.body)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (extension.hasUpdate) PrimaryButton("Update", { model.run(id, ExtensionAction.UPDATE) }, enabled = work == null)
            if (extension.loadError != null) SecondaryButton("Try again", { model.run(id, ExtensionAction.RETRY) }, enabled = work == null)
            SecondaryButton("Remove", { removing = true }, icon = ShioriIcons.Trash, enabled = work == null)
        }
        if (sources.isNotEmpty()) Column {
            SectionLabel(if (sources.size == 1) "Source settings" else "Source settings, by language")
            Column(Modifier.fillMaxWidth().surface(Radius.group)) {
                sources.forEachIndexed { index, source ->
                    if (index > 0) Divider()
                    ListRow(
                        source.name,
                        detail = languageName(source.lang),
                        titleLines = 2,
                        onClick = { onSource(source) },
                        trailing = { Icon(ShioriIcons.Forward, null, Modifier.padding(16.dp).size(18.dp), tint = colors.textMuted) },
                    )
                }
            }
        }
        val repository = state.repositories?.firstOrNull { it.indexUrl == extension.repositoryIndexUrl }
        if (extension.repositoryIndexUrl != null) Column {
            SectionLabel("Repository")
            ListRow(repository?.name ?: "Removed", Modifier.surface(Radius.group), detail = extension.repositoryIndexUrl, titleLines = 2)
        }
    }
    if (removing) {
        PaneDialog("Remove ${extension.name}?", { removing = false }, actions = {
            SecondaryButton("Keep", { removing = false })
            PrimaryButton("Remove", {
                removing = false
                model.uninstall(id)
            })
        }) { Body("You can’t browse it until you install it again. Chapters on ${thisDevice()} stay. If it is running, Shiori restarts to stop it.") }
    }
}
