package shiori.android.sources

import shiori.engine.EngineError
import shiori.engine.EngineException

internal fun fail(error: EngineError, cause: Throwable? = null): Nothing = throw EngineException(error, cause)

/** A downloaded or installed file that must not be used. */
internal class RejectedApkException(val reason: String, cause: Throwable? = null) : Exception(reason, cause)
