package shiori.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Owns the pinned Suwayomi JAR and child process lifecycle. */
internal class SuwayomiProcess(
    private val config: SuwayomiEngineConfig,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .callTimeout(5, TimeUnit.MINUTES)
        .build(),
) : AutoCloseable {
    private val _state = MutableStateFlow<EngineState>(EngineState.Stopped)
    val state: StateFlow<EngineState> = _state.asStateFlow()
    private val lifecycleMutex = Mutex()
    private val hookInstalled = AtomicBoolean(false)
    private val shutdownHook = Thread(::stopBlocking, "shiori-suwayomi-shutdown")

    @Volatile
    private var child: Process? = null

    @Volatile
    var endpoint: HttpUrl? = null
        private set

    private val appDataDirectory = config.appDataDirectory.toAbsolutePath().normalize()
    private val dataDirectory = appDataDirectory.resolve("suwayomi")
    private val jarCache = appDataDirectory.resolve("cache").resolve("suwayomi")
        .resolve("Suwayomi-Server-$VERSION.jar")
    private val logFile = dataDirectory.resolve("logs").resolve("launcher.log")
    private val tempDirectory = dataDirectory.resolve("tmp")

    suspend fun start() {
        lifecycleMutex.withLock {
            if (child?.isAlive == true && state.value is EngineState.Ready) return
            try {
                val jar = withContext(Dispatchers.IO) { resolveJar() }
                validateRuntime()
                withContext(Dispatchers.IO) {
                    Files.createDirectories(dataDirectory)
                    Files.createDirectories(dataDirectory.resolve("logs"))
                    Files.createDirectories(tempDirectory)
                }
                val port = pickFreePort()
                val serverUrl = "http://127.0.0.1:$port".toHttpUrl()
                _state.value = EngineState.Starting
                val process = withContext(Dispatchers.IO) { launch(jar, port) }
                child = process

                val deadline = System.nanoTime() + config.startupTimeout.toNanos()
                var lastFailure: EngineException? = null
                while (System.nanoTime() < deadline) {
                    if (!process.isAlive) {
                        throw EngineException(
                            EngineError.Other("Suwayomi exited during startup. See $logFile"),
                        )
                    }
                    try {
                        withContext(Dispatchers.IO) { probeGraphQl(serverUrl) }
                        endpoint = serverUrl
                        _state.value = EngineState.Ready(serverUrl.toString())
                        installShutdownHook()
                        return
                    } catch (exception: EngineException) {
                        lastFailure = exception
                    } catch (exception: IOException) {
                        lastFailure = EngineException(EngineError.NetworkUnavailable, exception)
                    }
                    delay(config.readinessPollInterval.toMillis().coerceAtLeast(1))
                }
                throw EngineException(
                    lastFailure?.error ?: EngineError.ServerNotReady,
                    lastFailure,
                )
            } catch (exception: EngineException) {
                stopChildAfterFailure()
                _state.value = EngineState.Failed(exception.error)
                throw exception
            } catch (exception: kotlinx.coroutines.CancellationException) {
                stopChildAfterFailure()
                _state.value = EngineState.Stopped
                throw exception
            } catch (exception: Throwable) {
                stopChildAfterFailure()
                val error = mapStartupError(exception)
                _state.value = EngineState.Failed(error)
                throw EngineException(error, exception)
            }
        }
    }

    suspend fun stop() {
        lifecycleMutex.withLock {
            withContext(Dispatchers.IO) { stopBlocking() }
            endpoint = null
            _state.value = EngineState.Stopped
        }
    }

    override fun close() {
        stopBlocking()
        endpoint = null
        _state.value = EngineState.Stopped
    }

    private fun resolveJar(): Path {
        config.jarOverride?.let { override ->
            val path = override.toAbsolutePath().normalize()
            if (!Files.isRegularFile(path)) {
                throw EngineException(EngineError.Other("SHIORI_SUWAYOMI_JAR does not name a JAR file: $path"))
            }
            return path
        }

        Files.createDirectories(jarCache.parent)
        if (Files.isRegularFile(jarCache) && hasPinnedHash(jarCache)) return jarCache

        Files.deleteIfExists(jarCache)
        val temporaryFile = jarCache.resolveSibling("${jarCache.fileName}.part")
        Files.deleteIfExists(temporaryFile)
        _state.value = EngineState.Downloading(null)
        try {
            downloadJar(temporaryFile)
            if (!hasPinnedHash(temporaryFile)) {
                throw EngineException(EngineError.Other("Downloaded Suwayomi JAR failed SHA-256 verification"))
            }
            Files.move(temporaryFile, jarCache, StandardCopyOption.ATOMIC_MOVE)
            return jarCache
        } catch (exception: EngineException) {
            Files.deleteIfExists(temporaryFile)
            throw exception
        } catch (exception: Throwable) {
            Files.deleteIfExists(temporaryFile)
            throw EngineException(mapStartupError(exception), exception)
        }
    }

    private fun downloadJar(destination: Path) {
        val request = Request.Builder().url(JAR_URL).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 429) throw EngineException(EngineError.RateLimited)
            if (!response.isSuccessful) {
                throw EngineException(EngineError.Other("Suwayomi download returned HTTP ${response.code}"))
            }
            val body = response.body ?: throw EngineException(EngineError.Other("Suwayomi download had no response body"))
            val totalBytes = body.contentLength().takeIf { it > 0 }
            val digest = MessageDigest.getInstance("SHA-256")
            var downloadedBytes = 0L
            body.byteStream().use { input ->
                Files.newOutputStream(destination).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        downloadedBytes += count
                        _state.value = EngineState.Downloading(
                            totalBytes?.let { (downloadedBytes.toDouble() / it).coerceIn(0.0, 1.0) },
                        )
                    }
                }
            }
            val downloadedHash = digest.digest().toHex()
            if (downloadedHash != JAR_SHA256) {
                throw EngineException(EngineError.Other("Downloaded Suwayomi JAR failed SHA-256 verification"))
            }
        }
    }

    private fun launch(jar: Path, port: Int): Process {
        if (!Files.isExecutable(config.javaExecutable)) {
            throw EngineException(EngineError.Other("Java executable not found: ${config.javaExecutable}"))
        }
        val command = listOf(
            config.javaExecutable.toString(),
            "-Xms128m",
            "-Xmx768m",
            "-Dsuwayomi.tachidesk.config.server.rootDir=$dataDirectory",
            "-Dsuwayomi.tachidesk.config.server.ip=127.0.0.1",
            "-Dsuwayomi.tachidesk.config.server.port=$port",
            "-Dsuwayomi.tachidesk.config.server.webUIEnabled=false",
            "-Dsuwayomi.tachidesk.config.server.initialOpenInBrowserEnabled=false",
            "-Dsuwayomi.tachidesk.config.server.systemTrayEnabled=false",
            "-Djava.io.tmpdir=$tempDirectory",
            "-jar",
            jar.toString(),
        )
        return ProcessBuilder(command)
            .redirectErrorStream(true)
            .redirectOutput(logFile.toFile())
            .start()
    }

    private fun probeGraphQl(serverUrl: HttpUrl) {
        val request = Request.Builder()
            .url(serverUrl.newBuilder().addPathSegments("api/graphql").build())
            .post("{\"query\":\"{ __typename }\"}".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 429) throw EngineException(EngineError.RateLimited)
            if (!response.isSuccessful) throw EngineException(EngineError.ServerNotReady)
            val body = response.body?.string().orEmpty()
            if (!body.contains("\"data\"")) throw EngineException(EngineError.ServerNotReady)
        }
    }

    private fun pickFreePort(): Int = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private fun validateRuntime() {
        val version = System.getProperty("java.specification.version", "0").toIntOrNull() ?: 0
        if (version < 21) throw EngineException(EngineError.Other("Suwayomi requires Java 21 or newer"))
    }

    private fun hasPinnedHash(path: Path): Boolean = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().toHex() == JAR_SHA256
    }.getOrDefault(false)

    private fun installShutdownHook() {
        if (hookInstalled.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(shutdownHook)
        }
    }

    private suspend fun stopChildAfterFailure() {
        withContext(NonCancellable) { withContext(Dispatchers.IO) { stopBlocking() } }
        endpoint = null
    }

    private fun stopBlocking() {
        val running = child
        child = null
        if (running != null && running.isAlive) {
            running.destroy()
            try {
                if (!running.waitFor(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS)) {
                    running.destroyForcibly()
                    running.waitFor(SHUTDOWN_FORCE_SECONDS, TimeUnit.SECONDS)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                running.destroyForcibly()
            }
        }
        if (hookInstalled.compareAndSet(true, false)) {
            runCatching { Runtime.getRuntime().removeShutdownHook(shutdownHook) }
        }
    }

    private fun mapStartupError(throwable: Throwable): EngineError = when (throwable) {
        is EngineException -> throwable.error
        is IOException -> EngineError.NetworkUnavailable
        else -> EngineError.Other(throwable.message ?: "Suwayomi startup failed")
    }

    private fun ByteArray.toHex(): String {
        val digits = "0123456789abcdef"
        val output = StringBuilder(size * 2)
        for (byte in this) {
            val value = byte.toInt() and 0xff
            output.append(digits[value ushr 4]).append(digits[value and 0x0f])
        }
        return output.toString()
    }

    private companion object {
        const val VERSION = "v2.4.2366"
        const val JAR_URL = "https://github.com/Suwayomi/Suwayomi-Server/releases/download/$VERSION/Suwayomi-Server-$VERSION.jar"
        const val JAR_SHA256 = "af9feb20af9d7ebe9e30769e6c6ebc7fc7ab1c447388d42e0280b1da5fe07bfd"
        const val SHUTDOWN_GRACE_SECONDS = 5L
        const val SHUTDOWN_FORCE_SECONDS = 2L
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
