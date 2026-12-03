package shiori.android.sources

import com.android.apksig.ApkSigner
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Small signed APKs. They hold a manifest and a few bytes that are not real code. */
internal class TestApk(private val directory: File) {
    class Key(val key: PrivateKey, val certificate: X509Certificate) {
        val fingerprint: String = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString("") { "%02x".format(it) }
    }

    fun key(name: String): Key {
        val file = File(directory, "$name.p12")
        val command = listOf(
            File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "a", "-keyalg", "EC",
            "-dname", "CN=$name", "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "secret1", "-validity", "9999",
        )
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output }
        val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "secret1".toCharArray()) } }
        return Key(store.getKey("a", "secret1".toCharArray()) as PrivateKey, store.getCertificate("a") as X509Certificate)
    }

    fun unsigned(entries: Map<String, ByteArray> = mapOf("classes.dex" to ByteArray(100) { it.toByte() })): File {
        val file = File.createTempFile("unsigned", ".apk", directory)
        ZipOutputStream(file.outputStream()).use { zip ->
            (mapOf("AndroidManifest.xml" to MANIFEST) + entries).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    fun signed(vararg keys: Key, content: Byte = 0): ByteArray {
        val target = File.createTempFile("signed", ".apk", directory)
        ApkSigner.Builder(keys.mapIndexed { i, it -> ApkSigner.SignerConfig.Builder("key$i", it.key, listOf(it.certificate)).build() })
            .setInputApk(unsigned(mapOf("classes.dex" to ByteArray(100) { content })))
            .setOutputApk(target)
            .setMinSdkVersion(26)
            .setV3SigningEnabled(keys.size == 1) // v3 does not allow several signers
            .build()
            .sign()
        return target.readBytes()
    }

    private companion object {
        /** A compiled manifest: package eu.example.one, versionCode 1, minSdk 26, targetSdk 36. */
        val MANIFEST: ByteArray = GZIPInputStream(
            ByteArrayInputStream(
                Base64.getDecoder().decode(
                    "H4sIAAAAAAAC/5WTu24TQRSG/9mNE5M4YXMpuKSgsCiQcJQmQlQIKBFCQqJEsmKHrGKb1e4GQYd4ijxCCgqegEfhCVIhevjmeMyu" +
                    "V1kJxvp3Zv5zP8cTqyt1JKd9XUXSnqo1qZ174AF4Dt6CL+AS/ABX4BdYddI98ARcgK/gO/gJ7uP7FZiAFc001FRjbDbZU+6vNdKZ" +
                    "3sDlKmDew0kb+rDEPOM7Mrum5OVfj4lKzrnecStb/G7rmNNUGcwE2fVat/9Ba5FRVVFHhxroCBxyi/gesa8hn6GZo5+y+wqGeM7w" +
                    "nBJnSK6LuFv4Ocd+rI/mNbPoA5OObQ6naJfwj3XAr8D+FMkU7QK95UiDUMWBxTtjz9Et7L6cUdc8zLidmEZpeWdwx9gNraPSLcvH" +
                    "53uCZY7NU7L1HRq19OZ/bKo57tocfWWpPlkFaehJaf2u5tTDV2EZP7TMfZxzq9LXVMkKm5/02XXVZ4/lXC9y7i7YBxnIO84VQC4h" +
                    "a/8upN+sG+ENRPDfarxfm/LvZo9eVW8lCnJeV+ICF1s/fU6K1wLXqen1A7c61zG9bpBv2T9mzm0E7mbD1p+TGpeEfF808t0N+Ua1" +
                    "fF3N7k7gVhr+40ZPFr58jEcNfifEcLUYspc3r2G7xd9O8Ndv8OvB32JdZ7vewvv5uJZ5/gHRsdzaAAUAAA==",
                ),
            ),
        ).readBytes()
    }
}
