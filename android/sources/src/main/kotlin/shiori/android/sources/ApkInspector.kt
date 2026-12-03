package shiori.android.sources

import com.android.apksig.ApkVerifier
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** What a file proved about itself: its content hash and the SHA-256 of the one certificate that signed it. */
internal data class InspectedApk(val sha256: String, val fingerprint: String)

/** Checks a file without running anything in it. Every check happens again on each load. */
internal object ApkInspector {
    const val MAX_APK_BYTES = 64L * 1024 * 1024
    private const val MAX_UNPACKED_BYTES = 256L * 1024 * 1024
    private const val MAX_ENTRIES = 20_000

    /** @throws RejectedApkException when the file is not a plain, intact APK with exactly one valid signer. */
    fun inspect(file: File): InspectedApk {
        if (!file.isFile) throw RejectedApkException("The extension file is missing.")
        if (file.length() > MAX_APK_BYTES) throw RejectedApkException("The extension file is too large.")
        checkZip(file)
        return InspectedApk(sha256(file), signer(file))
    }

    private fun checkZip(file: File) = try {
        ZipFile(file).use { zip ->
            val names = HashSet<String>()
            var unpacked = 0L
            var hasCode = false
            zip.entries().asSequence().forEach { entry ->
                val name = entry.name
                val isUnsafe = name.startsWith("/") || '\\' in name || '\u0000' in name ||
                    name.split('/').any { it == ".." }
                if (isUnsafe) throw RejectedApkException("The extension file contains an unsafe path.")
                if (!names.add(name)) throw RejectedApkException("The extension file contains a path twice.")
                if (names.size > MAX_ENTRIES) throw RejectedApkException("The extension file has too many parts.")
                if (entry.size > 0) unpacked += entry.size
                if (unpacked > MAX_UNPACKED_BYTES) throw RejectedApkException("The extension file unpacks to too much.")
                if (name == "classes.dex") hasCode = true
            }
            if (!hasCode) throw RejectedApkException("The extension file contains no code.")
        }
    } catch (e: RejectedApkException) {
        throw e
    } catch (e: Exception) {
        throw RejectedApkException("The extension file is damaged.", e)
    }

    private fun signer(file: File): String {
        val result = try {
            // Below the app's minSdk on purpose: from 28 on, apksig checks only the v3 signature when there is one, so a
            // v2 signature by another key would go unnoticed.
            ApkVerifier.Builder(file).setMinCheckedPlatformVersion(26).build().verify()
        } catch (e: Exception) {
            throw RejectedApkException("The extension's signature cannot be read.", e)
        }
        if (!result.isVerified) throw RejectedApkException("The extension's signature does not match its content.")
        // Several signers, or none, leave no single fingerprint to show and compare.
        val certificate = result.signerCertificates.singleOrNull()
            ?: throw RejectedApkException("The extension is not signed by exactly one key.")
        return hex(MessageDigest.getInstance("SHA-256").digest(certificate.encoded))
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}
