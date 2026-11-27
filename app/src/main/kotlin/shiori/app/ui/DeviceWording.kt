package shiori.app.ui

/** How the UI names the machine Shiori runs on: "Save to this Mac", "3 on this computer". */
internal val thisDeviceName: String =
    if (System.getProperty("os.name", "").lowercase().let { it.contains("mac") || it.contains("darwin") }) "this Mac" else "this computer"
