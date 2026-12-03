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
            "${prompt.name} was refused", onDismiss,
            actions = { SecondaryButton("Close", onDismiss) },
        ) {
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
        Body(
            "${signer.extensionName} is a program. It runs inside Shiori and can do whatever Shiori can: use the internet and " +
                "read or change Shiori’s files.",
        )
        Fact("Extension", signer.extensionName)
        Fact("Repository", listOf(signer.repositoryName, signer.repositoryIndexUrl).filter { it.isNotBlank() }.joinToString("\n"))
        Fact("Signature (SHA-256 fingerprint)", signer.fingerprint.grouped(), monospace = true)
        Body(
            "If the author publishes this fingerprint, compare the two. Once you trust it, other extensions with the same " +
                "signature install without asking.",
        )
    }
}

/** There is no way round this one. */
@Composable
private fun ChangedDialog(prompt: TrustPrompt.Refused, check: TrustCheck.SignatureChanged, onDismiss: () -> Unit) {
    PaneDialog(
        "${prompt.name} was refused", onDismiss,
        actions = { SecondaryButton("Close", onDismiss) },
    ) {
        Body(
            "This copy is signed by someone else than the one you trusted, so it may not come from the same author. " +
                "Shiori did not install it. What you had before is unchanged.",
        )
        Fact("Repository", listOf(check.signer.repositoryName, check.signer.repositoryIndexUrl).filter { it.isNotBlank() }.joinToString("\n"))
        Fact("Signature you trusted", check.trustedFingerprint.grouped(), monospace = true)
        Fact("Signature now", check.signer.fingerprint.grouped(), monospace = true)
        Body("If you know that the author changed the signature, you can move to the new one. Otherwise leave it as it is.")
        check.recoverySteps().forEach { Body(it) }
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
        Fact("First trusted for", signer.extensionName)
        Fact("Repository", listOf(signer.repositoryName, signer.repositoryIndexUrl).filter { it.isNotBlank() }.joinToString("\n"))
        Fact("Signature (SHA-256 fingerprint)", signer.fingerprint.grouped(), monospace = true)
        Body("Extensions with this signature stop working until you trust it again.")
    }
}

@Composable
internal fun Body(text: String) = Text(text, color = Shiori.colors.text2, style = ShioriType.body)

@Composable
private fun Fact(label: String, value: String, monospace: Boolean = false) {
    Column(
        Modifier.fillMaxWidth().clip(Radius.row).background(Shiori.colors.sunken).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, color = Shiori.colors.textMuted, style = ShioriType.label)
        SelectionContainer {
            Text(value, color = Shiori.colors.text, style = if (monospace) ShioriType.body.copy(fontFamily = FontFamily.Monospace) else ShioriType.body)
        }
    }
}

/** "5f5f 5f5f …": all of it, in groups that can be compared. */
internal fun String.grouped(): String = chunked(4).joinToString(" ")
