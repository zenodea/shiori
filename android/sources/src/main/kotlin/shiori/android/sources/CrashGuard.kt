package shiori.android.sources

import android.os.Looper

/**
 * Extensions run in this process and may start their own threads. An exception nobody catches there would end the app;
 * this drops it when it happened off the main thread in a class an extension brought along. Everything else goes to the
 * handler that was there before.
 */
internal object CrashGuard {
    private var installed = false

    @Synchronized
    fun install(loaders: () -> List<ClassLoader>) {
        if (installed) return
        installed = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val isMain = thread === Looper.getMainLooper().thread
            if (isMain || error is OutOfMemoryError || !comesFrom(error, loaders())) {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    internal fun comesFrom(error: Throwable, loaders: List<ClassLoader>): Boolean =
        generateSequence(error) { it.cause }.take(10)
            .flatMap { it.stackTrace.asSequence() }
            .map { it.className }
            .distinct()
            .any { name -> loaders.any { loader -> definedBy(loader, name) } }

    private fun definedBy(loader: ClassLoader, name: String): Boolean = try {
        val isOwn = Class.forName(name, false, loader).classLoader === loader
        // A name the app has as well says nothing about whose class was on the stack.
        isOwn && runCatching { Class.forName(name, false, loader.parent) }.isFailure
    } catch (_: Throwable) {
        false
    }
}
