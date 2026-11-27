package shiori.app

import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

/** macOS window chrome: the app's top bar shares one row with the native window buttons.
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

    /** Width the top bar keeps free at its left for the native window buttons; 0 off macOS. */
    val windowButtonsInsetDp: Int get() = if (supported && MERGED_TITLE_BAR) 78 else 0

    /** Set to false to go back to the separate native title bar: no merge, no inset, no top-bar dragging. */
    const val MERGED_TITLE_BAR = true

    /**
     * Lets the content fill the whole window and hides the title bar's background and text, so
     * the window buttons sit over the app's top bar. The frame keeps its title for Mission Control.
     * Does nothing off macOS.
     */
    fun mergeTitleBar(window: javax.swing.JFrame) {
        if (!supported || !MERGED_TITLE_BAR) return
        window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
        window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
        window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
    }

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
