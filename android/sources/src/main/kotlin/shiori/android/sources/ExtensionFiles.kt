package shiori.android.sources

import shiori.engine.EngineError
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.ExtensionSigner
import shiori.engine.TrustCheck
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.ConcurrentHashMap

/**
 * Installed extension files: private, read-only, each pinned to its content and signer. Nothing in here runs extension
 * code. Not thread-safe but for [download]; [AndroidSources] calls the rest under its lock, and nothing of that uses
 * the network.
 */
internal class ExtensionFiles(
    private val directory: File,
    private val store: SourcesStore,
    private val fetcher: HttpsFetcher,
    private val manifests: ManifestReader,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val staging = File(directory, "staging")
    /** Finished downloads by offer. Every download has a file of its own that nobody ever writes again. */
    private val downloads = ConcurrentHashMap<String, File>()

    class Staged(val file: File, val apk: InspectedApk, val manifest: ExtensionManifest)

    /**
     * Once at the start, before anything is downloaded: when the state was lost, installed extensions are found again,
     * otherwise what an interrupted run left behind is removed.
     */
    fun tidy() {
        if (store.isUnreadable) return // Then every file looks unknown.
        if (store.isFresh) recover()
        staging.deleteRecursively()
        removeUnknown()
    }

    /** Finding an extension again trusts nothing: it does not load until its signer is confirmed again. */
    private fun recover() {
        val found = directory.listFiles().orEmpty().filter { it.isFile }.mapNotNull { file ->
            val apk = try {
                ApkInspector.inspect(file)
            } catch (_: RejectedApkException) {
                return@mapNotNull null
            }
            val manifest = manifests.read(file) ?: return@mapNotNull null
            InstallRecord(
                packageName = manifest.packageName,
                name = cleanName(manifest.label.orEmpty()).ifEmpty { manifest.packageName },
                language = "all",
                versionCode = manifest.versionCode,
                versionName = cleanName(manifest.versionName, RepositoryIndex.MAX_WORD),
                isNsfw = manifest.contentWarning != ContentWarning.SAFE,
                sha256 = apk.sha256,
                fingerprint = apk.fingerprint,
                repositoryIndexUrl = "",
                installedAt = file.lastModified(),
                recovered = true,
            ).takeIf { it.fileName == file.name }
        }
        val installs = found.sortedBy { it.versionCode }.associateBy { it.packageName }
        store.update { it.copy(installs = it.installs + installs).withKnownSigners() }
    }

    private fun removeUnknown() {
        val known = store.state.value.installs.values.map { it.fileName }.toSet()
        directory.listFiles().orEmpty().filter { it.isFile && it.name !in known }.forEach { it.delete() }
        // What Android compiled from files that are gone.
        val stems = known.map { it.removeSuffix(".apk") }
        File(directory, "oat").walkBottomUp()
            .filter { file -> file.isFile && stems.none { file.name.startsWith(it) } }
            .forEach { it.delete() }
    }

    /** Verifies the [download] of [offer], and says whether its signer is trusted. */
    fun check(offer: Catalog.Offer, download: File): TrustCheck {
        val staged = try {
            stage(offer, download)
        } catch (e: RejectedApkException) {
            return TrustCheck.Rejected(e.reason)
        }
        return trustOf(offer, staged.apk.fingerprint)
    }

    /** @throws ExtensionNotTrustedException unless the signer is trusted and the file is what it claims to be. */
    fun install(offer: Catalog.Offer, download: File): InstallRecord {
        val staged = try {
            stage(offer, download)
        } catch (e: RejectedApkException) {
            throw ExtensionNotTrustedException(TrustCheck.Rejected(e.reason))
        }
        val trust = trustOf(offer, staged.apk.fingerprint)
        if (trust !is TrustCheck.Trusted) throw ExtensionNotTrustedException(trust)
        val old = store.state.value.installs[offer.entry.packageName]
        if (old != null && staged.manifest.versionCode < old.versionCode) {
            throw ExtensionNotTrustedException(TrustCheck.Rejected("The installed version is newer."))
        }
        val record = InstallRecord(
            packageName = offer.entry.packageName,
            name = offer.entry.name,
            language = offer.entry.language,
            versionCode = staged.manifest.versionCode,
            versionName = cleanName(staged.manifest.versionName, RepositoryIndex.MAX_WORD),
            isNsfw = staged.manifest.contentWarning != ContentWarning.SAFE ||
                offer.entry.contentWarning != ContentWarning.SAFE,
            sha256 = staged.apk.sha256,
            fingerprint = staged.apk.fingerprint,
            repositoryIndexUrl = offer.repository.indexUrl,
            iconUrl = offer.entry.iconUrl,
            installedAt = old?.installedAt ?: now(),
        )
        val target = File(directory, record.fileName)
        // Android refuses to load code from a writable file.
        if (!staged.file.setReadOnly()) throw IOException("Cannot make the extension read-only")
        Files.move(staged.file.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        try {
            store.update {
                it.copy(
                    installs = it.installs + (record.packageName to record),
                    signers = it.signers + (record.packageName to record.fingerprint),
                )
            }
        } catch (e: IOException) {
            removeUnknown()
            throw e
        }
        if (old != null && old.fileName != record.fileName) removeUnknown()
        return record
    }

    /** The file to load, after every check passed again. */
    fun verified(record: InstallRecord): Staged {
        val file = File(directory, record.fileName)
        val apk = try {
            ApkInspector.inspect(file)
        } catch (e: RejectedApkException) {
            throw ExtensionNotTrustedException(TrustCheck.Rejected(e.reason))
        }
        val signer = signer(record, apk.fingerprint)
        if (apk.fingerprint != record.fingerprint) {
            throw ExtensionNotTrustedException(TrustCheck.SignatureChanged(record.fingerprint, signer))
        }
        if (apk.sha256 != record.sha256) {
            throw ExtensionNotTrustedException(TrustCheck.Rejected("The extension file changed after it was installed."))
        }
        if (!store.state.value.isTrusted(apk.fingerprint)) {
            throw ExtensionNotTrustedException(TrustCheck.NeedsConfirmation(signer))
        }
        val manifest = manifests.read(file)
        if (manifest == null || manifest.packageName != record.packageName) {
            throw ExtensionNotTrustedException(TrustCheck.Rejected("The file is not the extension it claims to be."))
        }
        if (!isSupportedLib(manifest.libVersion)) fail(EngineError.IncompatibleExtension(manifest.libVersion))
        if (file.canWrite() && !file.setReadOnly()) throw IOException("Cannot make the extension read-only")
        return Staged(file, apk, manifest)
    }

    fun uninstall(packageName: String) {
        val record = store.state.value.installs[packageName] ?: return
        store.update { it.copy(installs = it.installs - packageName) }
        removeUnknown()
    }

    /** Downloads without judging the result; [check] and [install] do that, and take the file. */
    suspend fun download(offer: Catalog.Offer): File {
        val entry = offer.entry
        if (!isSupportedLib(entry.libVersion)) fail(EngineError.IncompatibleExtension(entry.libVersion))
        // Two repositories may offer the same version of one package, so the address is part of the name.
        val key = "${entry.packageName} ${entry.versionCode} ${entry.apkUrl}"
        downloads[key]?.let { if (it.isFile) return it }
        if (!staging.isDirectory && !staging.mkdirs()) throw IOException("Cannot create the extension directory")
        val file = File.createTempFile("download-", ".apk", staging)
        try {
            fetcher.file(entry.apkUrl, file, ApkInspector.MAX_APK_BYTES)
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
        downloads[key] = file
        return file
    }

    private fun stage(offer: Catalog.Offer, file: File): Staged {
        val entry = offer.entry
        if (!file.isFile) fail(EngineError.Other("The download is gone, it may have been installed already. Try again."))
        try {
            if (!RepositoryIndex.isPackageName(entry.packageName)) throw RejectedApkException("The package name is not valid.")
            val apk = ApkInspector.inspect(file)
            val key = offer.repository.signingKey
            if (key != null && key != apk.fingerprint) {
                throw RejectedApkException("The extension is not signed with the key its repository names.")
            }
            val manifest = manifests.read(file) ?: throw RejectedApkException("The file is not an extension.")
            if (manifest.packageName != entry.packageName || manifest.versionCode != entry.versionCode) {
                throw RejectedApkException("The file is not the extension its repository lists.")
            }
            if (!isSupportedLib(manifest.libVersion)) fail(EngineError.IncompatibleExtension(manifest.libVersion))
            if (manifest.sourceClasses.isEmpty()) throw RejectedApkException("The extension names no source.")
            return Staged(file, apk, manifest)
        } catch (e: Throwable) {
            file.delete() // The next attempt must download it again.
            throw e
        }
    }

    private fun trustOf(offer: Catalog.Offer, fingerprint: String): TrustCheck {
        val entry = offer.entry
        val signer = ExtensionSigner(
            entry.packageName, entry.name, offer.repository.indexUrl, offer.repository.name, fingerprint,
        )
        return store.state.value.trustOf(signer)
    }

    private fun signer(record: InstallRecord, fingerprint: String) = ExtensionSigner(
        record.packageName,
        record.name,
        record.repositoryIndexUrl,
        store.state.value.repositories.firstOrNull { it.indexUrl == record.repositoryIndexUrl }?.name
            ?: record.repositoryIndexUrl.ifEmpty { "unknown" },
        fingerprint,
    )
}
