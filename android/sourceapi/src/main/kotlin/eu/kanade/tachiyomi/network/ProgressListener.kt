// Adapted from Mihon (Apache-2.0); see android/sourceapi/NOTICE.md.
package eu.kanade.tachiyomi.network

interface ProgressListener {
    fun update(bytesRead: Long, contentLength: Long, done: Boolean)
}
