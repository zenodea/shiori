package shiori.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Small, session-only metadata cache. Lazy rows retain work only while composed. */
internal class VisibleMetadataLoader<T>(
    private val scope: CoroutineScope,
    private val fetch: suspend (String) -> T,
    private val onResult: (String, Result<T>) -> Unit,
    private val onLoading: (String, Boolean) -> Unit = { _, _ -> },
    concurrency: Int = 2,
    private val cacheLimit: Int = 256,
    private val settleMillis: Long = 150,
) {
    private val lock = Any()
    private val permits = Semaphore(concurrency)
    private val references = mutableMapOf<String, Int>()
    private val jobs = mutableMapOf<String, Job>()
    private val cache = LinkedHashMap<String, T>(16, 0.75f, true)

    fun retain(id: String) = synchronized(lock) {
        references[id] = (references[id] ?: 0) + 1
        if (cache.containsKey(id)) {
            @Suppress("UNCHECKED_CAST")
            onResult(id, Result.success(cache[id] as T))
        } else if (id !in jobs) {
            onLoading(id, true)
            val job = scope.launch(start = CoroutineStart.LAZY) {
                val ownJob = currentCoroutineContext()[Job]
                try {
                    delay(settleMillis)
                    val value = permits.withPermit { fetch(id) }
                    currentCoroutineContext().ensureActive()
                    synchronized(lock) {
                        if (jobs[id] === ownJob && id in references) {
                            cache[id] = value
                            while (cache.size > cacheLimit) cache.remove(cache.keys.first())
                            onResult(id, Result.success(value))
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    synchronized(lock) {
                        if (jobs[id] === ownJob && id in references) onResult(id, Result.failure(error))
                    }
                } finally {
                    synchronized(lock) {
                        if (jobs[id] === ownJob) {
                            jobs.remove(id)
                            onLoading(id, false)
                        }
                    }
                }
            }
            jobs[id] = job
            job.start()
        }
        Unit
    }

    fun release(id: String) = synchronized(lock) {
        val count = references[id] ?: return@synchronized
        if (count > 1) references[id] = count - 1
        else {
            references.remove(id)
            jobs.remove(id)?.cancel()
            onLoading(id, false)
        }
    }

    fun close() = synchronized(lock) {
        jobs.values.forEach(Job::cancel)
        jobs.clear()
        references.clear()
        cache.clear()
    }
}
