package shiori.android.sources

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive

/**
 * The work of every extension whose code has started in this process. [stop] cancels what it is doing for Shiori;
 * threads, timers and handlers it made itself go on until the process ends, so after [forget] a restart is needed.
 */
internal class RunningExtensions {
    class Work(val packageName: String, val fingerprint: String, val scope: CoroutineScope)

    private val works = HashMap<String, Work>()
    private val mutableRestartNeeded = MutableStateFlow(false)
    val restartNeeded: StateFlow<Boolean> = mutableRestartNeeded.asStateFlow()

    /** The scope for everything [packageName] does; an update keeps it, so that it can be stopped with what came before. */
    @Synchronized
    fun start(packageName: String, fingerprint: String): CoroutineScope =
        (works[packageName]?.takeIf { it.fingerprint == fingerprint && it.scope.isActive }
            ?: Work(packageName, fingerprint, newScope(packageName)))
            .also { works[packageName] = it }.scope

    @Synchronized
    fun stop(which: (Work) -> Boolean) = works.values.filter(which).forEach { it.scope.cancel() }

    /** Once it is saved that they are not wanted any more; a restart before that would bring them back. */
    @Synchronized
    fun forget(which: (Work) -> Boolean) {
        if (works.values.any(which)) mutableRestartNeeded.value = true
    }

    /** Caps the threads, so that a stuck extension cannot starve the others. */
    private fun newScope(packageName: String) =
        CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(THREADS_PER_EXTENSION, packageName))

    private companion object {
        const val THREADS_PER_EXTENSION = 6
    }
}
