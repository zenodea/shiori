package shiori.android.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.ExtensionSigner
import shiori.engine.TrustCheck
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch

class ExtensionFilesTest {
    @get:Rule val folder = TemporaryFolder()
    private val web = FakeWeb()
    private val directory by lazy { File(folder.root, "extensions") }
    private val apks by lazy { TestApk(folder.newFolder()) }
    private val author by lazy { apks.key("author") }
    private val stranger by lazy { apks.key("stranger") }
    private val stateFile by lazy { File(folder.root, "sources.json") }
    private var diskIsFull = false
    private val store by lazy { SourcesStore(stateFile, ::write) }

    private fun write(file: File, bytes: ByteArray) {
        file.writeBytes(if (diskIsFull) bytes.copyOf(5) else bytes)
        if (diskIsFull) throw IOException("No space left on device")
    }

    /** The same directory in a new process. */
    private fun restarted(store: SourcesStore = SourcesStore(stateFile)) =
        store to ExtensionFiles(directory, store, web.fetcher, { manifest }, { 5 })
    private var manifest: ExtensionManifest? = manifest(1)
    private val files by lazy { ExtensionFiles(directory, store, web.fetcher, { manifest }, { 5 }) }

    private fun manifest(version: Long, name: String = "eu.example.one", lib: String = "1.6") =
        ExtensionManifest(name, version, "$lib.$version", lib, listOf("eu.example.One"), ContentWarning.SAFE, "One")

    private fun offer(version: Long = 1, signingKey: String? = author.fingerprint, lib: String = "1.6", name: String = "eu.example.one") =
        Catalog.Offer(
            CatalogEntry(name, "One", URL, null, lib, version, "$lib.$version", "en", ContentWarning.NSFW),
            RepositoryRecord("https://a.example/index.json", "A", signingKey),
        )

    private fun signer(key: TestApk.Key, name: String = "eu.example.one") =
        ExtensionSigner(name, "One", "https://a.example/index.json", "A", key.fingerprint)

    private fun trust(key: TestApk.Key, name: String = "eu.example.one") = store.update { it.confirm(signer(key, name)) }

    private suspend fun ExtensionFiles.check(offer: Catalog.Offer) = check(offer, download(offer))
    private suspend fun ExtensionFiles.install(offer: Catalog.Offer) = install(offer, download(offer))

    private fun refused(block: suspend () -> Unit): TrustCheck =
        assertThrows(ExtensionNotTrustedException::class.java) { runBlocking { block() } }.check

    private fun installV1(): InstallRecord {
        web.files[URL] = apks.signed(author)
        trust(author)
        return runBlocking { files.install(offer()) }
    }

    private fun installedFiles() = directory.listFiles().orEmpty().filter { it.isFile }

    @Before
    fun setUp() {
        web.files[URL] = apks.signed(author)
    }

    @Test
    fun `nothing installs before its signature is trusted`() = runBlocking {
        val check = files.check(offer())
        assertEquals(author.fingerprint, (check as TrustCheck.NeedsConfirmation).signer.fingerprint)
        assertEquals("A", check.signer.repositoryName)
        assertTrue(refused { files.install(offer()) } is TrustCheck.NeedsConfirmation)
        assertTrue(installedFiles().isEmpty())
        assertTrue(store.state.value.installs.isEmpty())
    }

    @Test
    fun `a trusted extension is stored read-only and loads`() = runBlocking {
        trust(author)
        assertTrue(files.check(offer()) is TrustCheck.Trusted)
        val record = files.install(offer())
        assertTrue(record.isNsfw)
        val file = installedFiles().single()
        assertFalse(file.canWrite())
        assertEquals(file, files.verified(record).file)
        assertEquals(1, web.requested.size) // checked and installed the very same download
    }

    @Test
    fun `a file changed after signing is refused`() {
        trust(author)
        val bytes = apks.signed(author)
        val at = String(bytes, Charsets.ISO_8859_1).indexOf("classes.dex") + "classes.dex".length + 3
        bytes[at] = (bytes[at] + 1).toByte()
        web.files[URL] = bytes
        assertTrue(runBlocking { files.check(offer()) } is TrustCheck.Rejected)
        assertTrue(refused { files.install(offer()) } is TrustCheck.Rejected)
        assertTrue(installedFiles().isEmpty())
    }

    @Test
    fun `an installed file that was altered does not load`() {
        val record = installV1()
        val file = installedFiles().single()
        file.setWritable(true)
        val bytes = file.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2] + 1).toByte()
        file.writeBytes(bytes)
        assertTrue(refused { files.verified(record) } is TrustCheck.Rejected)
    }

    @Test
    fun `an installed file swapped for another by the same author does not load`() {
        val record = installV1()
        val file = installedFiles().single()
        file.setWritable(true)
        file.writeBytes(apks.signed(author, content = 9))
        assertTrue(refused { files.verified(record) } is TrustCheck.Rejected)
    }

    @Test
    fun `an installed file swapped for one by somebody else does not load`() {
        val record = installV1()
        trust(stranger, "eu.example.other") // even a trusted stranger
        val file = installedFiles().single()
        file.setWritable(true)
        file.writeBytes(apks.signed(stranger))
        val check = refused { files.verified(record) } as TrustCheck.SignatureChanged
        assertEquals(author.fingerprint, check.trustedFingerprint)
        assertEquals(stranger.fingerprint, check.signer.fingerprint)
    }

    @Test
    fun `a missing file does not load`() {
        val record = installV1()
        installedFiles().single().delete()
        assertTrue(refused { files.verified(record) } is TrustCheck.Rejected)
    }

    @Test
    fun `an update signed with another key is refused, even when that key is trusted`() {
        val record = installV1()
        trust(stranger, "eu.example.other")
        web.files[URL] = apks.signed(stranger)
        manifest = manifest(2)
        val offer = offer(version = 2, signingKey = stranger.fingerprint)
        assertTrue(runBlocking { files.check(offer) } is TrustCheck.SignatureChanged)
        assertTrue(refused { files.install(offer) } is TrustCheck.SignatureChanged)
        assertEquals(record, store.state.value.installs.values.single())
        manifest = manifest(1)
        assertEquals(record.fileName, files.verified(record).file.name)
    }

    @Test
    fun `a new key for an extension confirmed before is a changed signature, not a new question`() {
        trust(author)
        web.files[URL] = apks.signed(stranger)
        val check = runBlocking { files.check(offer(signingKey = null)) } as TrustCheck.SignatureChanged
        assertEquals(author.fingerprint, check.trustedFingerprint)
    }

    @Test
    fun `a file not signed with the key its repository names is refused`() {
        trust(stranger)
        web.files[URL] = apks.signed(stranger)
        assertTrue(refused { files.install(offer()) } is TrustCheck.Rejected)
    }

    @Test
    fun `revoked trust stops loading`() {
        val record = installV1()
        store.update { it.copy(trust = emptyList()) }
        assertTrue(refused { files.verified(record) } is TrustCheck.NeedsConfirmation)
    }

    @Test
    fun `update replaces the file, downgrade is refused`() = runBlocking {
        val old = installV1()
        web.files[URL] = apks.signed(author, content = 2)
        manifest = manifest(2)
        val new = files.install(offer(version = 2))
        assertEquals(listOf(new.fileName), installedFiles().map { it.name })
        assertTrue(old.fileName != new.fileName)
        web.files[URL] = apks.signed(author, content = 1)
        manifest = manifest(1)
        assertTrue(refused { files.install(offer(version = 1)) } is TrustCheck.Rejected)
        assertEquals(new, store.state.value.installs.values.single())
    }

    @Test
    fun `unsigned, doubly signed, damaged and unsafe files are refused`() {
        val unsafe = listOf("../evil", "/evil", "a/../../evil", "a\\b")
            .map { apks.unsigned(mapOf("classes.dex" to ByteArray(1), it to ByteArray(1))).readBytes() }
        val bad = unsafe + listOf(
            apks.unsigned().readBytes(),
            apks.unsigned(emptyMap()).readBytes(),
            apks.signed(author, stranger),
            apks.signed(author).copyOf(200),
            ByteArray(0),
            "not a zip".encodeToByteArray(),
        )
        trust(author)
        trust(stranger, "eu.example.other")
        bad.forEach {
            web.files[URL] = it
            assertTrue(refused { files.install(offer(signingKey = null)) } is TrustCheck.Rejected)
        }
        assertTrue(installedFiles().isEmpty())
    }

    @Test
    fun `unsafe paths are named as the reason`() {
        val file = apks.unsigned(mapOf("classes.dex" to ByteArray(1), "../evil" to ByteArray(1)))
        val error = assertThrows(RejectedApkException::class.java) { ApkInspector.inspect(file) }
        assertEquals("The extension file contains an unsafe path.", error.reason)
    }

    @Test
    fun `a file that is another extension or another version is refused`() {
        trust(author)
        listOf(null, manifest(1, name = "eu.example.two"), manifest(7)).forEach {
            manifest = it
            assertTrue(refused { files.install(offer()) } is TrustCheck.Rejected)
        }
    }

    @Test
    fun `package names cannot leave the directory`() {
        trust(author)
        listOf("../evil", "a/b.c", "nodots", "a.b c", "").forEach { name ->
            assertTrue(refused { files.install(offer(name = name)) } is TrustCheck.Rejected)
        }
        assertTrue(folder.root.walk().none { it.isFile && "evil" in it.path })
    }

    @Test
    fun `unsupported lib versions are named, before and after the download`() {
        trust(author)
        val early = assertThrows(EngineException::class.java) { runBlocking { files.install(offer(lib = "2.0")) } }
        assertEquals(EngineError.IncompatibleExtension("2.0"), early.error)
        assertTrue(web.requested.isEmpty())
        manifest = manifest(1, lib = "1.2")
        val late = assertThrows(EngineException::class.java) { runBlocking { files.install(offer()) } }
        assertEquals(EngineError.IncompatibleExtension("1.2"), late.error)
    }

    @Test
    fun `files an interrupted install left behind are removed`() {
        val record = installV1()
        File(directory, "eu.example.old-0123.apk").writeText("old")
        File(directory, "staging").mkdirs()
        File(directory, "staging/x.apk.part").writeText("half")
        val compiled = File(directory, "oat/arm64").apply { mkdirs() }
        File(compiled, "eu.example.old-0123.odex").writeText("old")
        File(compiled, record.fileName.replace(".apk", ".odex")).writeText("current")
        files.tidy()
        assertEquals(listOf(record.fileName), installedFiles().map { it.name })
        assertEquals(listOf(record.fileName.replace(".apk", ".odex")), compiled.list()!!.toList())
        files.uninstall(record.packageName)
        assertTrue(directory.walk().none { it.isFile })
    }

    @Test
    fun `uninstalled, then offered under another trusted key, is refused`() {
        installV1()
        trust(stranger, "eu.example.other")
        files.uninstall("eu.example.one")
        web.files[URL] = apks.signed(stranger)
        val (store, files) = restarted() // It is remembered on disk.
        assertTrue(store.state.value.isTrusted(stranger.fingerprint))
        val offer = offer(signingKey = stranger.fingerprint)
        val check = runBlocking { files.check(offer) } as TrustCheck.SignatureChanged
        assertEquals(author.fingerprint, check.trustedFingerprint)
        assertTrue(refused { files.install(offer) } is TrustCheck.SignatureChanged)
        assertTrue(installedFiles().isEmpty())
    }

    @Test
    fun `confirmed but never installed, then offered under another trusted key, is refused`() {
        trust(author)
        trust(stranger, "eu.example.other")
        web.files[URL] = apks.signed(stranger)
        assertTrue(refused { files.install(offer(signingKey = null)) } is TrustCheck.SignatureChanged)
    }

    @Test
    fun `every package installed under a key is remembered, not only the one it was confirmed with`() = runBlocking {
        trust(author, "eu.example.first")
        files.install(offer()) // eu.example.one, accepted because its key is trusted
        files.uninstall("eu.example.one")
        trust(stranger, "eu.example.other")
        web.files[URL] = apks.signed(stranger)
        assertTrue(files.check(offer(signingKey = null)) is TrustCheck.SignatureChanged)
    }

    @Test
    fun `after uninstall and revoke another key is asked about, even when it is trusted for others`() = runBlocking {
        installV1()
        trust(stranger, "eu.example.other")
        web.files[URL] = apks.signed(stranger)
        val offer = offer(signingKey = stranger.fingerprint)

        store.update { it.revoke(author.fingerprint) }
        assertTrue(files.check(offer) is TrustCheck.SignatureChanged) // still installed
        files.uninstall("eu.example.one")
        assertTrue(files.check(offer) is TrustCheck.NeedsConfirmation)
        assertTrue(refused { files.install(offer) } is TrustCheck.NeedsConfirmation)

        trust(stranger)
        assertTrue(files.check(offer) is TrustCheck.Trusted)
        files.install(offer)
        web.files[URL] = apks.signed(author)
        assertTrue(files.check(offer()) is TrustCheck.SignatureChanged) // and there is no silent way back
    }

    @Test
    fun `an extension runs again when its revoked key is confirmed again`() {
        val record = installV1()
        store.update { it.revoke(author.fingerprint) }
        assertTrue(refused { files.verified(record) } is TrustCheck.NeedsConfirmation)
        assertTrue(runBlocking { files.check(offer()) } is TrustCheck.NeedsConfirmation)
        trust(author)
        assertEquals(record.fileName, files.verified(record).file.name)
    }

    @Test
    fun `state written by the first version keeps refusing changed keys`() {
        val (a, b) = author.fingerprint to stranger.fingerprint
        fun trust(key: String, name: String) =
            """{"fingerprint":"$key","packageName":"$name","extensionName":"X","repositoryIndexUrl":"https://a.example/i","repositoryName":"A"}"""
        stateFile.writeText(
            """{"repositories":[],"trust":[${trust(a, "eu.example.one")},${trust(b, "eu.example.other")}],"installs":{
            "eu.example.two":{"packageName":"eu.example.two","name":"Two","language":"en","versionCode":1,"versionName":"1.6.1",
            "isNsfw":false,"sha256":"${"0".repeat(64)}","fingerprint":"$a","repositoryIndexUrl":"https://a.example/i","installedAt":1}}}""",
        )
        assertEquals(
            mapOf("eu.example.one" to a, "eu.example.other" to b, "eu.example.two" to a),
            store.state.value.signers,
        )
        files.uninstall("eu.example.two")
        web.files[URL] = apks.signed(stranger)
        val (_, files) = restarted()
        listOf("eu.example.one", "eu.example.two").forEach { name ->
            manifest = manifest(1, name)
            assertTrue(refused { files.install(offer(signingKey = null, name = name)) } is TrustCheck.SignatureChanged)
        }
    }

    @Test
    fun `a damaged or missing state loses no extension and trusts none`() {
        val record = installV1()
        listOf<(File) -> Unit>({ it.writeText("{\"trust\":[{\"finger") }, { it.writeBytes(ByteArray(0)) }, { it.delete() })
            .forEach { damage ->
                damage(stateFile)
                val (store, files) = restarted()
                files.tidy()
                assertEquals(listOf(record.fileName), installedFiles().map { it.name })
                val found = store.state.value.installs.values.single()
                assertTrue(found.recovered)
                assertEquals(record.fingerprint, found.fingerprint)
                assertTrue(refused { files.verified(found) } is TrustCheck.NeedsConfirmation)

                // It can be confirmed again, and only with its own key.
                assertThrows(ExtensionNotTrustedException::class.java) { store.update { it.confirm(signer(stranger)) } }
                store.update { it.confirm(signer(author)) }
                assertEquals(record.fileName, files.verified(found).file.name)

                val (_, again) = restarted()
                again.tidy()
                assertEquals(listOf(record.fileName), installedFiles().map { it.name })
            }
    }

    @Test
    fun `a state that cannot be read is left alone, with the extensions`() {
        installV1()
        val before = stateFile.readText()
        stateFile.setReadable(false)
        try {
            val (store, files) = restarted()
            assertTrue(store.isUnreadable)
            assertTrue(store.state.value.trust.isEmpty())
            files.tidy()
            assertThrows(IOException::class.java) { store.update { it.confirm(signer(author)) } }
        } finally {
            stateFile.setReadable(true)
        }
        assertEquals(before, stateFile.readText())
        assertEquals(1, installedFiles().size)
        val (store, files) = restarted()
        files.verified(store.state.value.installs.values.single())
    }

    @Test
    fun `a full disk while tidying a lost state removes nothing`() {
        installV1()
        stateFile.delete()
        diskIsFull = true
        val (_, files) = restarted(SourcesStore(stateFile, ::write))
        assertThrows(IOException::class.java) { files.tidy() }
        assertEquals(1, installedFiles().size)
    }

    @Test
    fun `a full disk leaves the old version, trust and installs as they were`() {
        val old = installV1()
        web.files[URL] = apks.signed(author, content = 2)
        manifest = manifest(2)
        diskIsFull = true
        val before = store.state.value
        assertThrows(IOException::class.java) { runBlocking { files.install(offer(version = 2)) } }
        assertThrows(IOException::class.java) { files.uninstall("eu.example.one") }
        assertThrows(IOException::class.java) { trust(stranger, "eu.example.other") }
        assertThrows(IOException::class.java) { store.update { it.revoke(author.fingerprint) } }
        assertEquals(before, store.state.value)
        assertEquals(before, SourcesStore(stateFile).state.value)
        assertEquals(listOf(old.fileName), installedFiles().map { it.name })
        assertFalse(File(stateFile.path + ".tmp").exists())
        manifest = manifest(1)
        files.verified(old)
    }

    @Test
    fun `a slow second download cannot write into what was verified and installed`() = runBlocking {
        trust(author)
        val isFirstOpen = CountDownLatch(1)
        val mayFirstGoOn = CountDownLatch(1)
        val good = web.files.getValue(URL)
        // The first answer starts, waits until the second is installed, and then sends other bytes.
        val fetcher = HttpsFetcher(
            OkHttpClient.Builder().addInterceptor { chain ->
                val isFirst = synchronized(web) { web.requested.add(chain.request().url.toString()); web.requested.size == 1 }
                val body = object : Source {
                    var parts = 0
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        if (++parts > 1) return -1
                        if (isFirst) {
                            isFirstOpen.countDown()
                            mayFirstGoOn.await()
                        }
                        sink.write(if (isFirst) ByteArray(good.size) { 0x41 } else good)
                        return good.size.toLong()
                    }
                    override fun timeout() = Timeout.NONE
                    override fun close() = Unit
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("x")
                    .body(body.buffer().asResponseBody(null, -1)).build()
            }.build(),
        )
        val files = ExtensionFiles(directory, store, fetcher, { manifest }, { 5 })
        val first = async(Dispatchers.IO) { files.download(offer()) }
        isFirstOpen.await()
        val record = files.install(offer())
        val verified = files.verified(record)
        mayFirstGoOn.countDown()
        val other = first.await()
        assertArrayEquals(good, verified.file.readBytes())
        assertTrue(files.check(offer(), other) is TrustCheck.Rejected) // and what came late is judged on its own
        assertEquals(record.fileName, files.verified(record).file.name)
    }

    @Test
    fun `a download that is gone is a typed error, not another download`() = runBlocking {
        trust(author)
        val file = files.download(offer())
        files.install(offer(), file)
        assertThrows(EngineException::class.java) { files.install(offer(), file) }
        assertThrows(EngineException::class.java) { files.check(offer(), file) }
        assertEquals(1, web.requested.size)
        assertFalse(File(directory, "staging").listFiles()!!.any())
    }

    @Test
    fun `a failed download leaves no file`() {
        web.files.clear()
        assertThrows(EngineException::class.java) { runBlocking { files.download(offer()) } }
        assertFalse(File(directory, "staging").listFiles()!!.any())
    }

    @Test
    fun `names from a manifest and from an older state are one short line`() {
        val long = "One\n\n\u202e" + "x".repeat(5_000)
        manifest = manifest(1).copy(label = long, versionName = long)
        val record = installV1()
        assertTrue(record.versionName.length < 50 && '\n' !in record.versionName)
        stateFile.delete()
        val (recovered, files) = restarted()
        files.tidy()
        val name = recovered.state.value.installs.values.single().name
        assertTrue(name.length <= 101 && name.startsWith("One xxx"))

        stateFile.writeText(
            Json.encodeToString(SourcesState(repositories = listOf(RepositoryRecord("https://a.example/i", long)))),
        )
        val (old, _) = restarted()
        assertEquals(name, old.state.value.repositories.single().name)
    }

    private companion object {
        const val URL = "https://a.example/one.apk"
    }
}
