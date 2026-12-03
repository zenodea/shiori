package shiori.android.sources

import android.content.Context
import android.content.pm.PackageManager
import java.io.File

/** What an extension's AndroidManifest says. Reading it runs no extension code. */
internal data class ExtensionManifest(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val libVersion: String,
    /** Fully qualified names of the source or factory classes. */
    val sourceClasses: List<String>,
    val contentWarning: ContentWarning,
    val label: String?,
)

/** Reads a manifest, or returns null when the file is not an extension. Replaced in unit tests. */
internal fun interface ManifestReader {
    fun read(file: File): ExtensionManifest?
}

internal class PackageManagerManifestReader(private val context: Context) : ManifestReader {
    @Suppress("DEPRECATION")
    override fun read(file: File): ExtensionManifest? {
        val info = context.packageManager.getPackageArchiveInfo(
            file.path,
            PackageManager.GET_META_DATA or PackageManager.GET_CONFIGURATIONS,
        ) ?: return null
        if (info.reqFeatures.orEmpty().none { it.name == "tachiyomi.extension" }) return null
        val meta = info.applicationInfo?.metaData ?: return null
        val versionName = info.versionName ?: return null
        val lib = meta.getFloat("tachiyomix.extensionLib").takeUnless { it == 0f }?.toString()
            ?: versionName.substringBeforeLast('.')
        val warning = when {
            meta.containsKey("tachiyomix.contentWarning") -> when (meta.getInt("tachiyomix.contentWarning")) {
                1 -> ContentWarning.MIXED
                2 -> ContentWarning.NSFW
                else -> ContentWarning.SAFE
            }
            meta.getInt("tachiyomi.extension.nsfw") == 1 -> ContentWarning.NSFW
            else -> ContentWarning.SAFE
        }
        return ExtensionManifest(
            packageName = info.packageName,
            versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong(),
            versionName = versionName,
            libVersion = lib,
            sourceClasses = meta.getString("tachiyomi.extension.class").orEmpty().split(';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { if (it.startsWith('.')) info.packageName + it else it },
            contentWarning = warning,
            label = meta.getString("tachiyomix.name"),
        )
    }
}

/** The extension-lib versions `:android:sourceapi` provides, as Mihon supports them. */
internal fun isSupportedLib(version: String) = version.toDoubleOrNull() in setOf(1.4, 1.6)
