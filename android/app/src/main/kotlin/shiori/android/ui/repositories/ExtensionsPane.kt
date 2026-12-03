package shiori.android.ui.repositories

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import shiori.android.catalog.forUser
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ErrorState
import shiori.android.design.parts.Radius
import shiori.android.design.parts.SearchField
import shiori.android.design.parts.SectionLabel
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.SkeletonRows
import shiori.android.design.parts.TextAction
import shiori.android.design.parts.fadingEdges
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.engine.SourceExtension

@Composable
internal fun ExtensionsPane(
    state: RepositoriesState,
    model: RepositoriesViewModel,
    search: TextFieldState,
    list: LazyListState,
    edge: PaddingValues,
    selected: String?,
    onOpen: (SourceExtension) -> Unit,
    onAddRepository: () -> Unit,
) {
    var language by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val query = search.text.toString()
    val rows by produceState<List<ExtensionRow>?>(null, state.extensions, query, language) {
        val extensions = state.extensions ?: return@produceState
        // Typing quickly filters once. The first list shows at once.
        if (value != null) delay(120)
        value = withContext(Dispatchers.Default) { extensionRows(extensions, query, language) }
    }
    val languages = remember(state.extensions) { extensionLanguages(state.extensions.orEmpty()) }

    val controls = @Composable {
        Column(Modifier.padding(edge).padding(bottom = 8.dp)) {
            SearchField(search, "Search extensions", busy = state.loading && state.extensions != null)
            if (languages.size > 1) {
                Row(
                    Modifier
                        .padding(top = 8.dp)
                        .surface(Radius.row, elevation = 2.dp)
                        .clickable(role = Role.DropdownList) { choosing = true }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(languageName(language ?: "all"), color = Shiori.colors.text, style = ShioriType.control)
                    Icon(ShioriIcons.Down, null, Modifier.size(14.dp), tint = Shiori.colors.accentText)
                }
            }
        }
    }
    val shown = rows
    val message: (@Composable () -> Unit)? = when {
        state.repositories?.isEmpty() == true && state.extensions.isNullOrEmpty() && state.error == null -> {
            {
                EmptyState(
                    ShioriIcons.Plus, "No repository yet",
                    "Extensions come from repositories: web addresses that list them. Add one you trust to see what it offers.",
                    actionLabel = "Add a repository", onAction = onAddRepository,
                )
            }
        }
        state.error != null && state.extensions == null -> {
            { ErrorState("Extensions can’t be loaded", state.error) { model.load(refresh = true) } }
        }
        shown == null -> {
            { SkeletonRows(6, Modifier.padding(edge)) }
        }
        shown.isEmpty() -> {
            { EmptyState(ShioriIcons.Search, "Nothing found", "No extension matches. Check the spelling or choose all languages.") }
        }
        else -> null
    }
    // Filters stay in place while the list scrolls, unless they would take most of the room.
    val scrollsAway = LocalWindowLayout.current.isShort || LocalDensity.current.fontScale > 1.3f
    Column(Modifier.fillMaxSize()) {
        if (!scrollsAway || message != null) controls()
        if (message != null) {
            Box(Modifier.weight(1f)) { message() }
        } else {
            LazyColumn(
                Modifier.weight(1f).fadingEdges(list).testTag("extensions"),
                list,
                contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            ) {
                if (scrollsAway) item(key = "controls") { controls() }
                if (state.error != null) {
                    item(key = "error") {
                        Text(state.error, Modifier.padding(edge).padding(4.dp), color = Shiori.colors.accentText, style = ShioriType.meta)
                    }
                }
                items(shown.orEmpty(), key = { it.key }, contentType = { it::class }) { row ->
                    when (row) {
                        is ExtensionRow.Header -> SectionLabel(row.title, Modifier.padding(edge).padding(top = 10.dp))
                        is ExtensionRow.Item -> {
                            val id = row.extension.packageName
                            ExtensionItem(
                                row, state.work[id], state.failures[id], selected == id, model, onOpen, Modifier.padding(edge),
                            )
                        }
                    }
                }
            }
        }
    }
    if (choosing) {
        ChoiceDialog(
            "Language",
            options = listOf<Pair<String?, String>>(null to "All languages") + languages.map { it to languageName(it) },
            selected = language,
            onDismiss = { choosing = false },
        ) {
            language = it
            choosing = false
        }
    }
}

@Composable
private fun ExtensionItem(
    row: ExtensionRow.Item,
    work: Work?,
    failure: String?,
    selected: Boolean,
    model: RepositoriesViewModel,
    onOpen: (SourceExtension) -> Unit,
    modifier: Modifier,
) {
    val colors = Shiori.colors
    val extension = row.extension
    val problem = failure ?: extension.loadError?.forUser()
    Row(
        modifier
            .fillMaxWidth()
            .background(if (selected) colors.rowSelected else androidx.compose.ui.graphics.Color.Transparent, Radius.row)
            .then(if (extension.isInstalled) Modifier.clickable(role = Role.Button) { onOpen(extension) } else Modifier)
            .heightIn(min = 64.dp)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SourceIcon(extension.name, extension.iconUrl, size = 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    extension.name, Modifier.weight(1f, fill = false),
                    color = colors.text, style = ShioriType.row, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (extension.isNsfw) AdultLabel()
            }
            Text(
                work?.label ?: problem ?: row.detail,
                color = if (work == null && problem != null) colors.accentText else colors.textMuted,
                style = ShioriType.meta.tabular(),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val id = extension.packageName
        when {
            work != null -> Box(Modifier.size(48.dp), Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), color = colors.accentText, strokeWidth = 2.dp)
            }
            extension.hasUpdate -> RowAction("Update", extension.name) { model.run(id, ExtensionAction.UPDATE) }
            !extension.isInstalled -> RowAction("Install", extension.name) { model.run(id, ExtensionAction.INSTALL) }
            extension.loadError != null -> RowAction("Try again", extension.name) { model.run(id, ExtensionAction.RETRY) }
            else -> Icon(ShioriIcons.Forward, null, Modifier.padding(15.dp).size(18.dp), tint = colors.textMuted)
        }
    }
}

@Composable
private fun RowAction(label: String, name: String, onClick: () -> Unit) =
    TextAction(label, onClick, Modifier.semantics { contentDescription = "$label $name" })

@Composable
internal fun AdultLabel() {
    Text(
        "18+",
        Modifier.background(Shiori.colors.pillTint, Radius.pill).padding(horizontal = 7.dp, vertical = 1.dp)
            .semantics { contentDescription = "Adult content" },
        color = Shiori.colors.onPillTint,
        style = ShioriType.small,
        maxLines = 1,
    )
}
