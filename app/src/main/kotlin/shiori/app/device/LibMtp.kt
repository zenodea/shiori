package shiori.app.device

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.nio.file.Files
import java.nio.file.Path

/** The subset of libmtp used to hold one session open; every call must run on the session thread. */
@Suppress("FunctionName")
internal interface LibMtp : Library {
    fun LIBMTP_Init()
    fun LIBMTP_Detect_Raw_Devices(devices: PointerByReference, count: IntByReference): Int
    fun LIBMTP_Open_Raw_Device_Uncached(rawDevice: Pointer): Pointer?
    fun LIBMTP_Release_Device(device: Pointer)
    fun LIBMTP_Get_Modelname(device: Pointer): Pointer?
    fun LIBMTP_Get_Storage(device: Pointer, sortBy: Int): Int
    fun LIBMTP_Get_Folder_List(device: Pointer): Pointer?
    fun LIBMTP_destroy_folder_t(folder: Pointer)
    fun LIBMTP_Get_Files_And_Folders(device: Pointer, storage: Int, parent: Int): Pointer?
    fun LIBMTP_destroy_file_t(file: Pointer)
    fun LIBMTP_Send_File_From_File(device: Pointer, path: String, file: LibMtpFile, callback: LibMtpProgress?, data: Pointer?): Int
    fun LIBMTP_Clear_Errorstack(device: Pointer)

    companion object {
        /** Loads libmtp from the usual Homebrew, MacPorts and Linux locations; null when it is not installed. */
        fun load(): LibMtp? {
            val candidates = listOf(
                "/opt/homebrew/lib/libmtp.dylib",
                "/usr/local/lib/libmtp.dylib",
                "/opt/local/lib/libmtp.dylib",
                "/usr/lib/x86_64-linux-gnu/libmtp.so.9",
                "/usr/lib/aarch64-linux-gnu/libmtp.so.9",
                "/usr/lib64/libmtp.so.9",
                "/usr/lib/libmtp.so.9",
            )
            val path = candidates.firstOrNull { Files.isRegularFile(Path.of(it)) }
            return runCatching { Native.load(path ?: "mtp", LibMtp::class.java) }.getOrNull()
        }
    }
}

/** LIBMTP_raw_device_t: the device entry is inlined, followed by the bus location and device number. */
@Structure.FieldOrder("vendor", "vendorId", "product", "productId", "deviceFlags", "busLocation", "devnum")
internal class LibMtpRawDevice(pointer: Pointer) : Structure(pointer) {
    @JvmField var vendor: String? = null
    @JvmField var vendorId: Short = 0
    @JvmField var product: String? = null
    @JvmField var productId: Short = 0
    @JvmField var deviceFlags: Int = 0
    @JvmField var busLocation: Int = 0
    @JvmField var devnum: Byte = 0

    init { read() }
}

/** LIBMTP_folder_t, read in place from the folder tree libmtp returns. */
@Structure.FieldOrder("folderId", "parentId", "storageId", "name", "sibling", "child")
internal class LibMtpFolder(pointer: Pointer) : Structure(pointer) {
    @JvmField var folderId: Int = 0
    @JvmField var parentId: Int = 0
    @JvmField var storageId: Int = 0
    @JvmField var name: String? = null
    @JvmField var sibling: Pointer? = null
    @JvmField var child: Pointer? = null

    init { read() }
}

/** LIBMTP_file_t, filled in by us before a send. */
@Structure.FieldOrder("itemId", "parentId", "storageId", "filename", "filesize", "modificationDate", "filetype", "next")
internal class LibMtpFile : Structure() {
    @JvmField var itemId: Int = 0
    @JvmField var parentId: Int = 0
    @JvmField var storageId: Int = 0
    @JvmField var filename: String? = null
    @JvmField var filesize: Long = 0
    @JvmField var modificationDate: NativeLong = NativeLong(0)
    @JvmField var filetype: Int = LIBMTP_FILETYPE_UNKNOWN
    @JvmField var next: Pointer? = null
}

/** A LIBMTP_file_t node read in place from a listing libmtp returns. */
@Structure.FieldOrder("itemId", "parentId", "storageId", "filename", "filesize", "modificationDate", "filetype", "next")
internal class LibMtpFileView(pointer: Pointer) : Structure(pointer) {
    @JvmField var itemId: Int = 0
    @JvmField var parentId: Int = 0
    @JvmField var storageId: Int = 0
    @JvmField var filename: String? = null
    @JvmField var filesize: Long = 0
    @JvmField var modificationDate: NativeLong = NativeLong(0)
    @JvmField var filetype: Int = 0
    @JvmField var next: Pointer? = null

    init { read() }
}

/** int (*LIBMTP_progressfunc_t)(uint64_t sent, uint64_t total, void const * const data); non-zero cancels. */
internal fun interface LibMtpProgress : Callback {
    fun invoke(sent: Long, total: Long, data: Pointer?): Int
}

internal const val LIBMTP_FILETYPE_FOLDER = 0
internal const val LIBMTP_FILETYPE_UNKNOWN = 44
/** PTP "all storages" and "root" object ids. */
internal const val LIBMTP_ALL_STORAGE = -1
internal const val LIBMTP_FILES_AND_FOLDERS_ROOT = -1
internal const val LIBMTP_STORAGE_SORTBY_NOTSORTED = 0
internal const val AMAZON_USB_VENDOR_ID = 0x1949
