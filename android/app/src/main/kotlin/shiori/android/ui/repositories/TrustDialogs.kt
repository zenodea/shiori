package shiori.android.ui.repositories

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import shiori.android.catalog.recoverySteps
import shiori.android.design.parts.Radius
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.engine.ExtensionSigner
import shiori.engine.TrustCheck

@Composable
fun TrustDialog(prompt: TrustPrompt, onConfirm: (TrustPrompt.Confirm) -> Unit, onDismiss: () -> Unit) = when (prompt) {
    is TrustPrompt.Confirm -> ConfirmDialog(prompt.signer, { onConfirm(prompt) }, onDismiss)
    is TrustPrompt.Refused -> when (val check = prompt.check) {
        is TrustCheck.SignatureChanged -> ChangedDialog(prompt, check, onDismiss)
        is TrustCheck.Rejected -> PaneDialog(
            "This extension was refused", onDismiss,
            actions = { SecondaryButton("Close", onDismiss) },
        ) {
            Name("Extension, as it calls itself", prompt.name)
            Body(check.reason)
            Body("Nothing was installed or changed.")
        }
        else -> {}
    }
}

/** Both buttons look alike and neither is preselected; a touch outside answers nothing. */
@Composable
private fun ConfirmDialog(signer: ExtensionSigner, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    PaneDialog(
        "Trust this signature?", onDismiss,
        dismissOutside = false,
        actions = {
            SecondaryButton("Don’t trust", onDismiss)
            SecondaryButton("Trust and continue", onConfirm)
        },
    ) {
        Address(signer.repositoryIndexUrl)
        Fact("Signature (SHA-256 fingerprint)", signer.fingerprint.grouped(), monospace = true)
        Body(
            "An extension is a program. It runs inside Shiori and can do whatever Shiori can: use the internet and " +
                "read or change Shiori’s files.",
        )
        Name("Extension, as it calls itself", signer.extensionName)
        Name("Repository, as it calls itself", signer.repositoryName)
        Body(
            "If the author publishes this fingerprint, compare the two. Once you trust it, other extensions with the same " +
                "signature install without asking.",
        )
        WholeAddress(signer.repositoryIndexUrl)
    }
}

/** There is no way round this one. */
@Composable
private fun ChangedDialog(prompt: TrustPrompt.Refused, check: TrustCheck.SignatureChanged, onDismiss: () -> Unit) {
    PaneDialog(
        "This extension was refused", onDismiss,
        actions = { SecondaryButton("Close", onDismiss) },
    ) {
        Address(check.signer.repositoryIndexUrl)
        Fact("Signature now", check.signer.fingerprint.grouped(), monospace = true)
        Fact("Signature you trusted", check.trustedFingerprint.grouped(), monospace = true)
        Body(
            "This copy is signed by someone else than the one you trusted, so it may not come from the same author. " +
                "Shiori did not install it. What you had before is unchanged.",
        )
        Name("Extension, as it calls itself", prompt.name)
        Name("Repository, as it calls itself", check.signer.repositoryName)
        Body("If you know that the author changed the signature, you can move to the new one. Otherwise leave it as it is.")
        check.recoverySteps().forEach { Body(it) }
        WholeAddress(check.signer.repositoryIndexUrl)
    }
}

@Composable
fun SignerDialog(signer: ExtensionSigner, onRevoke: () -> Unit, onDismiss: () -> Unit) {
    PaneDialog(
        "Trusted signature", onDismiss,
        actions = {
            SecondaryButton("Close", onDismiss)
            SecondaryButton("Stop trusting", onRevoke)
        },
    ) {
        Address(signer.repositoryIndexUrl)
        Fact("Signature (SHA-256 fingerprint)", signer.fingerprint.grouped(), monospace = true)
        Name("First trusted for", signer.extensionName)
        Name("Repository, as it calls itself", signer.repositoryName)
        Body("Extensions with this signature stop working until you trust it again. If one is running, Shiori restarts to stop it.")
        WholeAddress(signer.repositoryIndexUrl)
    }
}

@Composable
internal fun Body(text: String) = Text(text, color = Shiori.colors.text2, style = ShioriType.body)

// Address and signature come first and take a few lines at most, whatever an index calls things: that is what is
// compared before anything runs.

@Composable
private fun Fact(label: String, value: String, monospace: Boolean = false) = Facts(label) {
    Text(value, color = Shiori.colors.text, style = if (monospace) ShioriType.meta.copy(fontFamily = FontFamily.Monospace) else ShioriType.meta)
}

@Composable
private fun Address(url: String) {
    val (host, path) = shownAddress(url)
    if (host.isEmpty() && path.isEmpty()) return
    Facts("Repository address") {
        // The end of a host says whose it is, the start of a path says where on it.
        if (host.isNotEmpty()) {
            Text(if (host.length <= HOST) host else "…" + host.takeLast(HOST - 1), color = Shiori.colors.text, style = ShioriType.label)
        }
        if (path.isNotEmpty()) Text(if (path.length <= PATH) path else path.take(PATH - 1) + "…", color = Shiori.colors.text, style = ShioriType.meta)
    }
}

/** All of an address too long for [Address]. */
@Composable
private fun WholeAddress(url: String) {
    val (host, path) = shownAddress(url)
    if (host.length > HOST || path.length > PATH) Fact("The whole address", (if (host.isEmpty()) "" else "https://") + host + path)
}

private const val HOST = 48
private const val PATH = 48

/** What an index calls something, on one line. */
@Composable
private fun Name(label: String, name: String) {
    val shown = name.shownName()
    if (shown.isNotEmpty()) Facts(label) {
        Text(shown, color = Shiori.colors.text, style = ShioriType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Facts(label: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(Radius.row).background(Shiori.colors.sunken).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, color = Shiori.colors.textMuted, style = ShioriType.label)
        SelectionContainer { Column { content() } }
    }
}

/** "5f5f 5f5f …": all of it, in groups that can be compared. */
internal fun String.grouped(): String = chunked(4).joinToString(" ")
