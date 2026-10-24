package shiori.app

import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

/** Keep the native title bar usable until full-content drag/zoom is verified on a desktop.
 * NSApplication appearance applies only to this process, including its native dialogs.
 */
internal object MacWindowAppearance {
    val supported = System.getProperty("os.name").contains("Mac", ignoreCase = true)
    private val runtime by lazy { NativeLibrary.getInstance("objc") }
    // Retain AppKit while selectors/classes are in use.
    private val appKit by lazy { NativeLibrary.getInstance("/System/Library/Frameworks/AppKit.framework/AppKit") }
    private fun selector(name: String): Pointer = runtime.getFunction("sel_registerName").invokePointer(arrayOf(name))
    private fun objcClass(name: String): Pointer = runtime.getFunction("objc_getClass").invokePointer(arrayOf(name))
    private fun message(receiver: Pointer, name: String, vararg args: Any): Pointer? =
        runtime.getFunction("objc_msgSend").invokePointer(arrayOf(receiver, selector(name), *args))

    fun apply(dark: Boolean): Result<Unit> = runCatching {
        if (!supported) return@runCatching
        appKit
        val application = requireNotNull(message(objcClass("NSApplication"), "sharedApplication"))
        val name = requireNotNull(message(objcClass("NSString"), "stringWithUTF8String:", if (dark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua"))
        val appearance = requireNotNull(message(objcClass("NSAppearance"), "appearanceNamed:", name))
        // AppKit mutations must run on Cocoa's main thread, not the Java EDT.
        runtime.getFunction("objc_msgSend").invokeVoid(arrayOf(
            application, selector("performSelectorOnMainThread:withObject:waitUntilDone:"),
            selector("setAppearance:"), appearance, 1,
        ))
    }

    /** Read-only accessibility preference; does not alter system or application appearance. */
    internal fun reduceMotion(): Boolean {
        if (!supported) return false
        appKit
        val workspace = message(objcClass("NSWorkspace"), "sharedWorkspace") ?: return false
        return (runtime.getFunction("objc_msgSend").invokeInt(arrayOf(workspace, selector("accessibilityDisplayShouldReduceMotion"))) and 0xff) != 0
    }

    internal fun currentName(): String? {
        if (!supported) return null
        val application = message(objcClass("NSApplication"), "sharedApplication") ?: return null
        val appearance = message(application, "appearance") ?: return null
        val name = message(appearance, "name") ?: return null
        return message(name, "UTF8String")?.getString(0)
    }
}
