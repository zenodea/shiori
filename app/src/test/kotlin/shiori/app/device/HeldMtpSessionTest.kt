package shiori.app.device

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeldMtpSessionTest {
    private class FakeLibMtp : LibMtp {
        val opens = AtomicInteger()
        val releases = AtomicInteger()
        val heartbeats = AtomicInteger()
        val failOpen = AtomicBoolean(false)
        val heartbeatFails = AtomicBoolean(false)
        val noDocuments = AtomicBoolean(false)

        override fun LIBMTP_Init() = Unit
        override fun LIBMTP_Detect_Raw_Devices(devices: PointerByReference, count: IntByReference): Int {
            val raw = Pointer(Native.malloc(40))
            raw.clear(40)
            raw.setShort(8, AMAZON_USB_VENDOR_ID.toShort())
            devices.value = raw
            count.value = 1
            return 0
        }
        override fun LIBMTP_Open_Raw_Device_Uncached(rawDevice: Pointer): Pointer? {
            if (failOpen.get()) return null
            opens.incrementAndGet()
            return Pointer(Native.malloc(8))
        }
        override fun LIBMTP_Release_Device(device: Pointer) {
            releases.incrementAndGet()
            Native.free(Pointer.nativeValue(device))
        }
        override fun LIBMTP_Get_Modelname(device: Pointer): Pointer? {
            val name = Pointer(Native.malloc(16))
            name.setString(0, "Kindle")
            return name
        }
        override fun LIBMTP_Get_Storage(device: Pointer, sortBy: Int): Int {
            heartbeats.incrementAndGet()
            return if (heartbeatFails.get()) -1 else 0
        }
        override fun LIBMTP_Get_Files_And_Folders(device: Pointer, storage: Int, parent: Int): Pointer? = null
        override fun LIBMTP_destroy_file_t(file: Pointer) = Unit
        override fun LIBMTP_Get_Folder_List(device: Pointer): Pointer? {
            if (noDocuments.get()) return null
            val folder = Pointer(Native.malloc(40))
            folder.clear(40)
            folder.setInt(0, 7)
            folder.setInt(8, 0x10001)
            val name = Pointer(Native.malloc(16))
            name.setString(0, "documents")
            folder.setPointer(16, name)
            return folder
        }
        override fun LIBMTP_destroy_folder_t(folder: Pointer) {
            Native.free(Pointer.nativeValue(folder.getPointer(16)))
            Native.free(Pointer.nativeValue(folder))
        }
        override fun LIBMTP_Send_File_From_File(device: Pointer, path: String, file: LibMtpFile, callback: LibMtpProgress?, data: Pointer?): Int = 0
        override fun LIBMTP_Clear_Errorstack(device: Pointer) = Unit
    }

    private fun waitUntil(timeoutMillis: Long = 3_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "condition not met in time" }
            Thread.sleep(10)
        }
    }

    private fun session(native: FakeLibMtp, present: AtomicBoolean, statuses: MutableList<KindleDeviceStatus>) = HeldMtpSession(
        native = native,
        presence = { present.get() },
        onStatus = { statuses += it },
        holderDetector = MtpDeviceHolderDetector(HostPlatform.OTHER),
        settleMillis = 200,
        pollMillis = 10,
        heartbeatMillis = 30,
    )

    @Test
    fun `waits for the Kindle to settle, opens once and keeps the session alive`() {
        val native = FakeLibMtp()
        val present = AtomicBoolean(true)
        val statuses = CopyOnWriteArrayList<KindleDeviceStatus>()
        val held = session(native, present, statuses)
        val started = System.currentTimeMillis()
        held.start()
        try {
            waitUntil { native.opens.get() == 1 }
            assertTrue(System.currentTimeMillis() - started >= 200, "must not open before the settle delay")
            waitUntil { native.heartbeats.get() >= 3 }
            assertEquals(1, native.opens.get(), "the session is held, never reopened")
            assertEquals(0, native.releases.get(), "the session is never closed while the Kindle is plugged in")
            assertTrue(statuses.last() is KindleDeviceStatus.Connected)
        } finally {
            held.close()
        }
        assertEquals(1, native.releases.get(), "closing Shiori releases the session")
    }

    @Test
    fun `eject releases the session and it is not reopened until the Kindle is replugged`() {
        val native = FakeLibMtp()
        val present = AtomicBoolean(true)
        val statuses = CopyOnWriteArrayList<KindleDeviceStatus>()
        val held = session(native, present, statuses)
        held.start()
        try {
            waitUntil { native.opens.get() == 1 }
            held.eject()
            waitUntil { native.releases.get() == 1 }
            Thread.sleep(400)
            assertEquals(1, native.opens.get(), "an ejected Kindle stays released while still plugged in")
            assertEquals(HeldMtpSession.EJECTED_MESSAGE, (statuses.last() as KindleDeviceStatus.Unavailable).helpText)
            present.set(false)
            waitUntil { statuses.last() == KindleDeviceStatus.Disconnected }
            present.set(true)
            waitUntil { native.opens.get() == 2 }
        } finally {
            held.close()
        }
    }

    @Test
    fun `a failed open is not retried automatically, only on Check again`() {
        val native = FakeLibMtp().apply { failOpen.set(true) }
        val present = AtomicBoolean(true)
        val statuses = CopyOnWriteArrayList<KindleDeviceStatus>()
        val held = session(native, present, statuses)
        held.start()
        try {
            waitUntil { statuses.lastOrNull() is KindleDeviceStatus.Unavailable }
            native.failOpen.set(false)
            Thread.sleep(400)
            assertEquals(0, native.opens.get(), "a failed open resets the Kindle, so it must not be retried on a timer")
            held.retry()
            waitUntil { native.opens.get() == 1 }
            waitUntil { statuses.last() is KindleDeviceStatus.Connected }
        } finally {
            held.close()
        }
    }

    @Test
    fun `a missing documents folder never releases the session`() {
        val native = FakeLibMtp().apply { noDocuments.set(true) }
        val present = AtomicBoolean(true)
        val statuses = CopyOnWriteArrayList<KindleDeviceStatus>()
        val held = session(native, present, statuses)
        held.start()
        try {
            waitUntil { native.opens.get() == 1 }
            waitUntil { native.heartbeats.get() >= 3 }
            assertEquals(0, native.releases.get(), "releasing would drop the Kindle out of USB mode")
            assertTrue(statuses.last() is KindleDeviceStatus.Connected)
        } finally {
            held.close()
        }
    }

    @Test
    fun `a lost session is reported and released`() {
        val native = FakeLibMtp()
        val present = AtomicBoolean(true)
        val statuses = CopyOnWriteArrayList<KindleDeviceStatus>()
        val held = session(native, present, statuses)
        held.start()
        try {
            waitUntil { native.opens.get() == 1 }
            native.heartbeatFails.set(true)
            // The session releases the device first and reports it after.
            waitUntil { statuses.lastOrNull() is KindleDeviceStatus.Unavailable }
            assertEquals(1, native.releases.get())
            assertEquals(HeldMtpSession.SESSION_LOST_MESSAGE, (statuses.last() as KindleDeviceStatus.Unavailable).helpText)
        } finally {
            held.close()
        }
    }
}
