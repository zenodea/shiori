package shiori.engine

import kotlinx.coroutines.flow.Flow

/** Who signed an extension, and the repository it came from. Shown to the user before they trust it. */
data class ExtensionSigner(
    val packageName: String,
    val extensionName: String,
    val repositoryIndexUrl: String,
    val repositoryName: String,
    /** SHA-256 of the signing certificate, lower-case hex without separators. */
    val fingerprint: String,
)

/** Outcome of checking an extension's signature. None of these runs any extension code. */
sealed interface TrustCheck {
    /** The user has confirmed this signature; the extension may be installed and loaded. */
    data class Trusted(val signer: ExtensionSigner) : TrustCheck

    /** The user has to confirm this signature first. */
    data class NeedsConfirmation(val signer: ExtensionSigner) : TrustCheck

    /** Signed differently from the copy the user trusted. It must be refused. */
    data class SignatureChanged(val trustedFingerprint: String, val signer: ExtensionSigner) : TrustCheck

    /** Unsigned, unreadable, or not what its repository says it is. It must be refused. */
    data class Rejected(val reason: String) : TrustCheck
}

/** An install, update or load was refused because of its signature. */
class ExtensionNotTrustedException(val check: TrustCheck) : Exception("The extension is not trusted")

/**
 * Explicit, per-signature trust. [RepositoryManager.installExtension] and
 * [RepositoryManager.updateExtension] throw [ExtensionNotTrustedException] unless [check] is
 * [TrustCheck.Trusted]. The signature is checked again whenever an extension is loaded.
 */
interface ExtensionTrust {
    /** Every signature the user has confirmed. */
    val trustedSigners: Flow<List<ExtensionSigner>>

    /** Fetches and verifies an extension without installing or running it. */
    suspend fun check(packageName: String): TrustCheck

    /** Records that the user confirmed this repository and fingerprint. */
    suspend fun trust(signer: ExtensionSigner)

    /** Forgets a confirmation; extensions signed with it stop loading. */
    suspend fun revoke(signer: ExtensionSigner)
}
