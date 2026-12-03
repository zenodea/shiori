package shiori.android.ui.repositories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import shiori.android.catalog.forUser
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.ExtensionRepository
import shiori.engine.ExtensionSigner
import shiori.engine.SourceExtension
import shiori.engine.SourcesFacade
import shiori.engine.TrustCheck

/** What the user asked for; it continues once they trust the signature. */
enum class ExtensionAction { INSTALL, UPDATE, RETRY }

/** What runs right now, as shown in the extension's row. */
enum class Work(val label: String) {
    CHECKING("Checking the signature…"),
    INSTALLING("Installing…"),
    UPDATING("Updating…"),
    LOADING("Loading…"),
    REMOVING("Removing…"),
}

/** A question or a refusal about one extension's signature. Only fresh checks end up here. */
sealed interface TrustPrompt {
    val packageName: String
    val action: ExtensionAction

    data class Confirm(override val packageName: String, override val action: ExtensionAction, val signer: ExtensionSigner) : TrustPrompt

    data class Refused(
        override val packageName: String,
        override val action: ExtensionAction,
        val name: String,
        val check: TrustCheck,
    ) : TrustPrompt
}

data class RepositoriesState(
    val repositories: List<ExtensionRepository>? = null,
    val extensions: List<SourceExtension>? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val work: Map<String, Work> = emptyMap(),
    /** Why the last action on an extension failed, by package name. */
    val failures: Map<String, String> = emptyMap(),
    val prompts: List<TrustPrompt> = emptyList(),
    val adding: Boolean = false,
    val addError: String? = null,
)

class RepositoriesViewModel(private val sources: SourcesFacade) : ViewModel() {
    private val mutableState = MutableStateFlow(RepositoriesState())
    val state: StateFlow<RepositoriesState> = mutableState.asStateFlow()
    val trustedSigners: Flow<List<ExtensionSigner>> = sources.trustedSigners
    private var loading: Job? = null

    init {
        load()
    }

    fun load(refresh: Boolean = false) {
        loading?.cancel()
        loading = viewModelScope.launch { reload(refresh) }
    }

    private suspend fun reload(refresh: Boolean = false) {
        mutableState.update { it.copy(loading = true, error = null) }
        try {
            val repositories = sources.listRepositories().distinctBy { it.indexUrl }
            mutableState.update { it.copy(repositories = repositories) }
            val extensions = (if (refresh) sources.refreshExtensions() else sources.listExtensions()).distinctBy { it.packageName }
            mutableState.update { it.copy(extensions = extensions, loading = false) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutableState.update { it.copy(loading = false, error = failure.forUser()) }
        }
    }

    fun addRepository(address: String, onAdded: () -> Unit) {
        val url = when (val checked = checkRepositoryAddress(address)) {
            is RepositoryAddress.Bad -> return mutableState.update { it.copy(addError = checked.reason) }
            is RepositoryAddress.Good -> checked.url
        }
        if (mutableState.value.adding) return
        mutableState.update { it.copy(adding = true, addError = null) }
        viewModelScope.launch {
            try {
                sources.addRepository(url)
                mutableState.update { it.copy(adding = false) }
                onAdded()
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { it.copy(adding = false, addError = failure.forUser()) }
            }
        }
    }

    fun clearAddError() = mutableState.update { it.copy(addError = null) }

    fun removeRepository(repository: ExtensionRepository) {
        viewModelScope.launch {
            try {
                sources.removeRepository(repository.indexUrl)
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { it.copy(error = failure.forUser()) }
            }
        }
    }

    /** Checks the signature first; only a trusted one goes on. */
    fun run(packageName: String, action: ExtensionAction) = working(packageName, if (action == ExtensionAction.RETRY) Work.LOADING else Work.CHECKING) {
        if (action == ExtensionAction.RETRY) {
            perform(packageName, action)
        } else {
            answer(packageName, action, sources.check(packageName))
        }
    }

    private suspend fun answer(packageName: String, action: ExtensionAction, check: TrustCheck) {
        val prompt = when (check) {
            is TrustCheck.Trusted -> return perform(packageName, action)
            is TrustCheck.NeedsConfirmation -> TrustPrompt.Confirm(packageName, action, check.signer)
            is TrustCheck.SignatureChanged, is TrustCheck.Rejected -> TrustPrompt.Refused(packageName, action, nameOf(packageName), check)
        }
        mutableState.update { it.copy(prompts = it.prompts.filterNot { old -> old.packageName == packageName } + prompt) }
    }

    /** Once it started it finishes, even when the user leaves the screen. */
    private suspend fun perform(packageName: String, action: ExtensionAction) {
        val work = when (action) {
            ExtensionAction.INSTALL -> Work.INSTALLING
            ExtensionAction.UPDATE -> Work.UPDATING
            ExtensionAction.RETRY -> Work.LOADING
        }
        mutableState.update { it.copy(work = it.work + (packageName to work)) }
        try {
            withContext(NonCancellable) {
                when (action) {
                    ExtensionAction.INSTALL -> sources.installExtension(packageName)
                    ExtensionAction.UPDATE -> sources.updateExtension(packageName)
                    ExtensionAction.RETRY -> sources.retryExtension(packageName)
                }
            }
        } catch (refused: ExtensionNotTrustedException) {
            // Trusted a moment ago, or an installed copy that needs a new look.
            if (refused.check is TrustCheck.Trusted) throw refused
            answer(packageName, action, refused.check)
        }
    }

    /** The user confirmed exactly this signer. */
    fun confirm(prompt: TrustPrompt.Confirm) {
        if (prompt !in mutableState.value.prompts) return
        dismiss(prompt)
        working(prompt.packageName, Work.CHECKING) {
            sources.trust(prompt.signer)
            perform(prompt.packageName, prompt.action)
        }
    }

    fun dismiss(prompt: TrustPrompt) = mutableState.update { it.copy(prompts = it.prompts - prompt) }

    fun uninstall(packageName: String) = working(packageName, Work.REMOVING) {
        withContext(NonCancellable) { sources.uninstallExtension(packageName) }
    }

    fun revoke(signer: ExtensionSigner) {
        viewModelScope.launch {
            try {
                sources.revoke(signer)
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { it.copy(error = failure.forUser()) }
            }
        }
    }

    private fun working(packageName: String, work: Work, block: suspend () -> Unit) {
        if (packageName in mutableState.value.work) return
        mutableState.update { it.copy(work = it.work + (packageName to work), failures = it.failures - packageName) }
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { it.copy(failures = it.failures + (packageName to failure.forUser())) }
            } finally {
                mutableState.update { it.copy(work = it.work - packageName) }
            }
            load()
        }
    }

    private fun nameOf(packageName: String): String =
        mutableState.value.extensions?.firstOrNull { it.packageName == packageName }?.name ?: "This extension"
}
