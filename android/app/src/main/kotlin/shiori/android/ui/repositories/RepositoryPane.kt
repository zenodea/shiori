package shiori.android.ui.repositories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.drop
import shiori.android.design.parts.Divider
import shiori.android.design.parts.ListRow
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.Radius
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.parts.SectionLabel
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.SkeletonRows
import shiori.android.design.parts.fadingEdges
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.engine.ExtensionRepository

@Composable
internal fun RepositoryPane(state: RepositoriesState, model: RepositoriesViewModel, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val signers by model.trustedSigners.collectAsStateWithLifecycle(emptyList())
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    var shownSigner by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().fadingEdges(scroll).verticalScroll(scroll).then(modifier)
            .windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "A repository is a web address that lists extensions. Extensions are small programs that bring in manga.",
            Modifier.padding(horizontal = 4.dp).widthIn(max = 560.dp),
            color = Shiori.colors.textMuted,
            style = ShioriType.body,
        )
        val repositories = state.repositories
        when {
            repositories == null -> SkeletonRows(1)
            repositories.isNotEmpty() -> Column(Modifier.fillMaxWidth().surface(Radius.group)) {
                repositories.forEachIndexed { index, repository ->
                    if (index > 0) Divider()
                    ListRow(
                        repository.name,
                        detail = repository.indexUrl,
                        titleLines = 2,
                        trailing = {
                            ShioriIconButton(ShioriIcons.Trash, "Remove ${repository.name}", { removing = repository.indexUrl }, iconSize = 20.dp)
                        },
                    )
                }
            }
        }
        PrimaryButton("Add repository", onAdd, Modifier.fillMaxWidth(), ShioriIcons.Plus)
        if (signers.isNotEmpty()) Column {
            SectionLabel("Signatures you trust")
            Column(Modifier.fillMaxWidth().surface(Radius.group)) {
                signers.forEachIndexed { index, signer ->
                    if (index > 0) Divider()
                    ListRow(
                        signer.repositoryName.ifBlank { signer.extensionName },
                        detail = signer.fingerprint.take(16).grouped() + " …",
                        titleLines = 2,
                        onClick = { shownSigner = signer.fingerprint },
                    )
                }
            }
        }
    }
    state.repositories?.firstOrNull { it.indexUrl == removing }?.let { repository ->
        RemoveDialog(repository, { removing = null }) {
            removing = null
            model.removeRepository(repository)
        }
    }
    signers.firstOrNull { it.fingerprint == shownSigner }?.let { signer ->
        SignerDialog(signer, onRevoke = {
            shownSigner = null
            model.revoke(signer)
        }, onDismiss = { shownSigner = null })
    }
}

@Composable
private fun RemoveDialog(repository: ExtensionRepository, onDismiss: () -> Unit, onRemove: () -> Unit) {
    PaneDialog("Remove this repository?", onDismiss, actions = {
        SecondaryButton("Keep", onDismiss)
        PrimaryButton("Remove", onRemove)
    }) { Body("Extensions you installed from ${repository.name} keep working, but they get no more updates from it.") }
}

@Composable
internal fun AddRepositoryDialog(state: RepositoriesState, model: RepositoriesViewModel, onDismiss: () -> Unit) {
    val address = rememberTextFieldState()
    LaunchedEffect(address) { snapshotFlow { address.text.toString() }.drop(1).collect { model.clearAddError() } }
    val add = { model.addRepository(address.text.toString(), onDismiss) }
    PaneDialog(
        "Add a repository", onDismiss,
        dismissOutside = false,
        actions = {
            SecondaryButton("Cancel", onDismiss)
            PrimaryButton(if (state.adding) "Adding…" else "Add", add, enabled = !state.adding)
        },
    ) {
        Body(
            "Extensions are programs other people wrote. They run inside Shiori and can do whatever Shiori can. " +
                "Add only repositories you trust.",
        )
        LineField(
            address, "Address",
            placeholder = "https://",
            error = state.addError,
            enabled = !state.adding,
            keyboard = KeyboardType.Uri,
            onDone = add,
        )
    }
}
