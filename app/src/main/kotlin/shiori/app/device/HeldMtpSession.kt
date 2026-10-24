package shiori.app.device

import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Keeps one MTP session open while a Kindle is plugged in.
 *
 * A Kindle leaves "Connected to computer" as soon as a session closes, and opening a session
 * in the first moment after it enumerates fails and makes libmtp reset the device. So this
 * waits until the Kindle has been on the bus for [settleMillis], opens once, keeps the session
 * alive with a storage query, and closes it only on eject, unplug or [close].
 */
internal class HeldMtpSession(
    private val native: LibMtp,
    private val presence: () -> Boolean,
    private val onStatus: (KindleDeviceStatus) -> Unit,
    private val massStorage: () -> KindleDevice.MassStorage? = { null },
    private val holderDetector: MtpDeviceHolderDetector = MtpDeviceHolderDetector(),
    private val settleMillis: Long = 3_000,
    private val pollMillis: Long = 1_000,
    private val heartbeatMillis: Long = 5_000,
) {
    /** One thread owns every libmtp call; the bus check runs on it as a periodic task between other work. */
    private val thread: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "shiori-mtp-session").apply { isDaemon = true }
    }
    private val closed = AtomicBoolean(false)
    private var watcher: Future<*>? = null

    // Owned by the session thread.
    private var device: Pointer? = null
    private var documents: LibMtpFolderRef? = null
    private var presentSince = 0L
    private var lastHeartbeat = 0L
    private var suppressedUntilUnplug = false
    private var lastStatus: KindleDeviceStatus? = null

    fun start() {
        if (watcher != null) return
        thread.execute { runCatching { native.LIBMTP_Init() } }
        watcher = thread.scheduleWithFixedDelay({ if (!closed.get()) runCatching { tick() } }, 0, pollMillis, TimeUnit.MILLISECONDS)
    }

    /** Called by the session thread about once a second. */
    private fun tick() {
        val now = System.currentTimeMillis()
        if (device == null) massStorage()?.let { mounted ->
            publish(KindleDeviceStatus.Connected(mounted))
            return
        }
        if (!presence()) {
            presentSince = 0L
            suppressedUntilUnplug = false
            if (device != null) release()
            publish(KindleDeviceStatus.Disconnected)
            return
        }
        if (presentSince == 0L) presentSince = now
        if (suppressedUntilUnplug) return
        val open = device
        if (open == null) {
            if (now - presentSince >= settleMillis) openSession()
            return
        }
        if (now - lastHeartbeat >= heartbeatMillis) {
            lastHeartbeat = now
            if (native.LIBMTP_Get_Storage(open, LIBMTP_STORAGE_SORTBY_NOTSORTED) != 0) {
                release()
                publish(KindleDeviceStatus.Unavailable(SESSION_LOST_MESSAGE))
                suppressedUntilUnplug = true
            }
        }
    }

    private fun openSession() {
        val list = PointerByReference()
        val count = IntByReference()
        if (native.LIBMTP_Detect_Raw_Devices(list, count) != 0 || count.value <= 0) return
        val raw = list.value ?: return
        val rawDevice = LibMtpRawDevice(raw)
        if ((rawDevice.vendorId.toInt() and 0xffff) != AMAZON_USB_VENDOR_ID) {
            Native.free(Pointer.nativeValue(raw))
            return
        }
        val opened = native.LIBMTP_Open_Raw_Device_Uncached(raw)
        Native.free(Pointer.nativeValue(raw))
        if (opened == null) {
            // A failed open makes libmtp reset the device, which drops the Kindle out of USB mode.
            // Never retry on our own; the user replugs or presses Check again.
            suppressedUntilUnplug = true
            val holder = kotlinx.coroutines.runBlocking { holderDetector.findHolder("Kindle") }
            publish(KindleDeviceStatus.Unavailable(if (holder != null) deviceBusyMessage(holder) else OPEN_FAILED_MESSAGE))
            return
        }
        // Keep the session even if the folder lookup fails: releasing it would drop the Kindle out of USB mode.
        device = opened
        documents = runCatching { findDocumentsFolder(opened) }.getOrNull()
        log("session open; documents=${documents ?: "not found"}")
        lastHeartbeat = System.currentTimeMillis()
        publish(KindleDeviceStatus.Connected(KindleDevice.MtpHeld(modelName(opened), this)))
    }

    private fun modelName(open: Pointer): String {
        val pointer = native.LIBMTP_Get_Modelname(open) ?: return "Kindle"
        return pointer.getString(0).trim().ifBlank { "Kindle" }.also { Native.free(Pointer.nativeValue(pointer)) }
    }

    /** Lists the top level of every storage (the uncached way), falling back to libmtp's folder tree. */
    private fun findDocumentsFolder(open: Pointer): LibMtpFolderRef? {
        var found: LibMtpFolderRef? = null
        var node: Pointer? = native.LIBMTP_Get_Files_And_Folders(open, LIBMTP_ALL_STORAGE, LIBMTP_FILES_AND_FOLDERS_ROOT)
        while (node != null) {
            val entry = LibMtpFileView(node)
            if (found == null && entry.filetype == LIBMTP_FILETYPE_FOLDER && entry.filename.equals("documents", ignoreCase = true)) {
                found = LibMtpFolderRef(entry.itemId, entry.storageId)
            }
            val next = entry.next
            native.LIBMTP_destroy_file_t(node)
            node = next
        }
        if (found != null) return found
        native.LIBMTP_Clear_Errorstack(open)
        val root = native.LIBMTP_Get_Folder_List(open) ?: return null
        var folderNode: Pointer? = root
        while (folderNode != null && found == null) {
            val folder = LibMtpFolder(folderNode)
            if (folder.name.equals("documents", ignoreCase = true)) found = LibMtpFolderRef(folder.folderId, folder.storageId)
            folderNode = folder.sibling
        }
        native.LIBMTP_destroy_folder_t(root)
        return found
    }

    private fun release() {
        val open = device ?: return
        device = null
        documents = null
        runCatching { native.LIBMTP_Release_Device(open) }
    }

    /** Appends one line to a small diagnostic log in the temp directory. */
    private fun log(message: String) {
        runCatching {
            Files.writeString(
                Path.of(System.getProperty("java.io.tmpdir"), "shiori-kindle.log"),
                "${java.time.LocalTime.now()} $message\n",
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND,
            )
        }
    }

    private fun publish(status: KindleDeviceStatus) {
        log("status: $status")
        if (status == lastStatus) return
        lastStatus = status
        onStatus(status)
    }

    /** Lets the Kindle go back to normal; it is not grabbed again until it is unplugged. */
    fun eject() {
        thread.execute {
            release()
            suppressedUntilUnplug = true
            publish(KindleDeviceStatus.Unavailable(EJECTED_MESSAGE))
        }
    }

    /** Allows one more open attempt after a failure, without needing a replug. */
    fun retry() {
        thread.execute {
            if (device == null && presence()) {
                suppressedUntilUnplug = false
                presentSince = System.currentTimeMillis() - settleMillis
                lastStatus = null
            }
        }
    }

    /** Sends files into the documents folder over the held session, one at a time. */
    suspend fun send(files: List<Path>, onProgress: (KindleCopyProgress) -> Unit) {
        files.forEachIndexed { index, file ->
            currentCoroutineContext().ensureActive()
            val name = file.fileName.toString()
            onProgress(KindleCopyProgress(index, files.size, name, 0.0))
            val cancelled = AtomicBoolean(false)
            val result = onSessionThread(cancelled) {
                val open = device ?: throw KindleCopyException(NOT_CONNECTED_MESSAGE)
                val folder = documents ?: runCatching { findDocumentsFolder(open) }.getOrNull()?.also { documents = it }
                    ?: throw KindleCopyException(NO_DOCUMENTS_MESSAGE)
                val metadata = LibMtpFile().apply {
                    parentId = folder.folderId
                    storageId = folder.storageId
                    filename = name
                    filesize = Files.size(file)
                    modificationDate = NativeLong(Files.getLastModifiedTime(file).toMillis() / 1000)
                    filetype = LIBMTP_FILETYPE_UNKNOWN
                }
                val progress = LibMtpProgress { sent, total, _ ->
                    if (total > 0) onProgress(KindleCopyProgress(index, files.size, name, (sent.toDouble() / total).coerceIn(0.0, 1.0)))
                    if (cancelled.get()) 1 else 0
                }
                val code = native.LIBMTP_Send_File_From_File(open, file.toAbsolutePath().toString(), metadata, progress, null)
                if (code != 0) native.LIBMTP_Clear_Errorstack(open)
                lastHeartbeat = System.currentTimeMillis()
                code
            }
            if (result != 0) throw KindleCopyException("Could not copy $name to the Kindle. Keep it unlocked and connected, then retry.")
            onProgress(KindleCopyProgress(index + 1, files.size, name, 1.0))
        }
    }

    private suspend fun <T> onSessionThread(cancelled: AtomicBoolean, block: () -> T): T =
        suspendCancellableCoroutine { continuation ->
            val future = thread.submit {
                try { continuation.resume(block()) } catch (error: Throwable) { continuation.resumeWithException(error) }
            }
            continuation.invokeOnCancellation { cancelled.set(true); if (!future.isDone) future.cancel(false) }
        }

    /** Releases the session (the Kindle returns to normal) and stops watching. */
    fun close() {
        if (!closed.compareAndSet(false, true)) return
        watcher?.cancel(false)
        thread.execute { release() }
        thread.shutdown()
        thread.awaitTermination(3, TimeUnit.SECONDS)
    }

    companion object {
        const val EJECTED_MESSAGE = "Kindle ejected. Unplug it and plug it back in to use it again."
        const val SESSION_LOST_MESSAGE = "The Kindle stopped responding. Unplug it, plug it back in and unlock it."
        const val OPEN_FAILED_MESSAGE = "Could not open the Kindle over USB. Unplug it, plug it back in and unlock it, or press Check again."
        const val NOT_CONNECTED_MESSAGE = "The Kindle is no longer connected. Plug it in, unlock it and retry."
        const val NO_DOCUMENTS_MESSAGE = "Could not find the documents folder on the Kindle. Keep it unlocked and retry."

        /** Whether an Amazon USB device is on the bus, read without opening or probing it. */
        fun amazonDeviceOnUsb(platform: HostPlatform = HostPlatform.current()): Boolean = when (platform) {
            HostPlatform.MACOS -> runCatching {
                val process = ProcessBuilder("/usr/sbin/ioreg", "-p", "IOUSB", "-w0", "-l").redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().use { it.readText() }
                process.waitFor(2, TimeUnit.SECONDS)
                output.contains("\"idVendor\" = $AMAZON_USB_VENDOR_ID")
            }.getOrDefault(false)
            HostPlatform.LINUX -> runCatching {
                Files.list(Path.of("/sys/bus/usb/devices")).use { devices ->
                    devices.anyMatch { dir ->
                        val vendor = dir.resolve("idVendor")
                        Files.isRegularFile(vendor) && Files.readString(vendor).trim().equals("1949", ignoreCase = true)
                    }
                }
            }.getOrDefault(false)
            HostPlatform.OTHER -> false
        }
    }
}

internal data class LibMtpFolderRef(val folderId: Int, val storageId: Int)
