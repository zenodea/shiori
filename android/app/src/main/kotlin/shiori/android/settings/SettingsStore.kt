package shiori.android.settings

import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class PageOrder { RIGHT_TO_LEFT, LEFT_TO_RIGHT }

/** Everything the user can set. There is nothing else: no reading progress, no history. */
data class ShioriSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val pageOrder: PageOrder = PageOrder.RIGHT_TO_LEFT,
    val twoPagesWhenWide: Boolean = true,
    val volumeKeysTurnPages: Boolean = true,
    val keepScreenOn: Boolean = true,
    val trimMargins: Boolean = false,
    /** Manga read as a long strip that scrolls down, unless one is set otherwise. */
    val longStrip: Boolean = false,
    val stripGaps: Boolean = false,
    val stripFullWidth: Boolean = false,
    val coverOnBack: Boolean = false,
    /** Manga whose cover is never shown on the back, as `privateKey`. */
    val privateCovers: Set<String> = emptySet(),
    val downloadOnWifiOnly: Boolean = true,
)

interface SettingsStore {
    /** Null until read from disk, for a moment at startup. */
    val settings: StateFlow<ShioriSettings?>

    suspend fun update(change: (ShioriSettings) -> ShioriSettings)
}

class DataStoreSettings(private val store: DataStore<Preferences>, scope: CoroutineScope) : SettingsStore {
    override val settings: StateFlow<ShioriSettings?> = store.data
        // An unreadable file means defaults; the next change replaces it.
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSettings() }
        .stateIn(scope, SharingStarted.Eagerly, null)

    override suspend fun update(change: (ShioriSettings) -> ShioriSettings) {
        store.edit { preferences ->
            val next = change(preferences.toSettings())
            preferences[theme] = next.theme.name
            preferences[pageOrder] = next.pageOrder.name
            preferences[twoPages] = next.twoPagesWhenWide
            preferences[volumeKeys] = next.volumeKeysTurnPages
            preferences[keepScreenOn] = next.keepScreenOn
            preferences[trimMargins] = next.trimMargins
            preferences[longStrip] = next.longStrip
            preferences[stripGaps] = next.stripGaps
            preferences[stripFullWidth] = next.stripFullWidth
            preferences[coverOnBack] = next.coverOnBack
            preferences[privateCovers] = next.privateCovers
            preferences[wifiOnly] = next.downloadOnWifiOnly
        }
    }

    private fun Preferences.toSettings(): ShioriSettings {
        val defaults = ShioriSettings()
        return ShioriSettings(
            theme = ThemeMode.entries.firstOrNull { it.name == this[theme] } ?: defaults.theme,
            pageOrder = PageOrder.entries.firstOrNull { it.name == this[pageOrder] } ?: defaults.pageOrder,
            twoPagesWhenWide = this[twoPages] ?: defaults.twoPagesWhenWide,
            volumeKeysTurnPages = this[volumeKeys] ?: defaults.volumeKeysTurnPages,
            keepScreenOn = this[keepScreenOn] ?: defaults.keepScreenOn,
            trimMargins = this[trimMargins] ?: defaults.trimMargins,
            longStrip = this[longStrip] ?: defaults.longStrip,
            stripGaps = this[stripGaps] ?: defaults.stripGaps,
            stripFullWidth = this[stripFullWidth] ?: defaults.stripFullWidth,
            coverOnBack = this[coverOnBack] ?: defaults.coverOnBack,
            privateCovers = this[privateCovers] ?: defaults.privateCovers,
            downloadOnWifiOnly = this[wifiOnly] ?: defaults.downloadOnWifiOnly,
        )
    }

    private companion object {
        val theme = stringPreferencesKey("theme")
        val pageOrder = stringPreferencesKey("page_order")
        val twoPages = booleanPreferencesKey("two_pages_when_wide")
        val volumeKeys = booleanPreferencesKey("volume_keys_turn_pages")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val trimMargins = booleanPreferencesKey("trim_margins")
        val longStrip = booleanPreferencesKey("long_strip")
        val stripGaps = booleanPreferencesKey("strip_gaps")
        val stripFullWidth = booleanPreferencesKey("strip_full_width")
        val coverOnBack = booleanPreferencesKey("cover_on_back")
        val privateCovers = stringSetPreferencesKey("private_covers")
        val wifiOnly = booleanPreferencesKey("download_on_wifi_only")
    }
}
