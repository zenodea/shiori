package shiori.android.sources

import shiori.engine.ExtensionNotTrustedException
import shiori.engine.ExtensionSigner
import shiori.engine.TrustCheck

// A key is trusted as a whole, but each package stays with the key it was first installed or confirmed with.

internal fun SourcesState.isTrusted(fingerprint: String) = trust.any { it.fingerprint == fingerprint }

/**
 * The only key this package may be signed with. An installed package is bound to its key in any case, one that is gone
 * for as long as the key is trusted: revoking the key is how the user lets go of it.
 */
private fun SourcesState.boundTo(packageName: String): String? =
    installs[packageName]?.fingerprint ?: signers[packageName]?.takeIf(::isTrusted)

internal fun SourcesState.trustOf(signer: ExtensionSigner): TrustCheck {
    val bound = boundTo(signer.packageName)
    val known = signers[signer.packageName]
    return when {
        bound != null && bound != signer.fingerprint -> TrustCheck.SignatureChanged(bound, signer)
        // A package that had another key is asked about again, even when the new key is trusted for others.
        isTrusted(signer.fingerprint) && (known == null || known == signer.fingerprint) -> TrustCheck.Trusted(signer)
        else -> TrustCheck.NeedsConfirmation(signer)
    }
}

/** @throws ExtensionNotTrustedException when the package is bound to another key. */
internal fun SourcesState.confirm(signer: ExtensionSigner): SourcesState {
    val check = trustOf(signer)
    if (check is TrustCheck.SignatureChanged) throw ExtensionNotTrustedException(check)
    val record = TrustRecord(
        signer.fingerprint, signer.packageName, signer.extensionName, signer.repositoryIndexUrl, signer.repositoryName,
    )
    return copy(
        trust = if (isTrusted(signer.fingerprint)) trust else trust + record,
        signers = signers + (signer.packageName to signer.fingerprint),
    )
}

/** Which key each package had stays known, so that the same key is recognised and another one is asked about. */
internal fun SourcesState.revoke(fingerprint: String): SourcesState =
    copy(trust = trust.filterNot { it.fingerprint.equals(fingerprint, ignoreCase = true) })

/** Fills in what a state written before [SourcesState.signers] existed still says. */
internal fun SourcesState.withKnownSigners(): SourcesState = copy(
    signers = buildMap {
        trust.forEach { putIfAbsent(it.packageName, it.fingerprint) }
        putAll(signers)
        installs.values.forEach { put(it.packageName, it.fingerprint) }
    },
)
