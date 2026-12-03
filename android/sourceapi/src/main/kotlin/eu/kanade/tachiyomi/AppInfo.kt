// Adapted from Mihon (Apache-2.0); see android/sourceapi/NOTICE.md.
package eu.kanade.tachiyomi

/**
 * Used by extensions.
 */
@Suppress("UNUSED")
object AppInfo {

    internal var versionCode: Int = 1
    internal var versionName: String = "1.0"

    /**
     * Version code of the host application. May be useful for sharing as User-Agent information.
     * Note that this value differs between forks so logic should not rely on it.
     *
     * @since extension-lib 1.3
     */
    fun getVersionCode(): Int = versionCode

    /**
     * Version name of the host application. May be useful for sharing as User-Agent information.
     * Note that this value differs between forks so logic should not rely on it.
     *
     * @since extension-lib 1.3
     */
    fun getVersionName(): String = versionName

    /**
     * A list of supported image MIME types by the reader.
     * e.g. ["image/jpeg", "image/png", ...]
     *
     * @since extension-lib 1.5
     */
    fun getSupportedImageMimeTypes(): List<String> = listOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/avif")
}
