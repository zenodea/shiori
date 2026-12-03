package shiori.android.sources

import android.content.Context
import android.view.ContextThemeWrapper
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceScreen
import androidx.preference.TwoStatePreference
import androidx.preference.forEach
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.preferenceKey
import shiori.engine.EngineError
import shiori.engine.SourcePreference
import shiori.engine.SourcePreferenceValue

/** Reads and changes a source's own settings without showing Android's settings screen. Main thread only. */
internal object SourcePreferences {

    fun read(context: Context, source: Source): List<SourcePreference> =
        if (source is ConfigurableSource) screen(context, source).flatten().mapNotNull(::toModel) else emptyList()

    fun write(context: Context, source: Source, key: String, value: SourcePreferenceValue) {
        val preference = (source as? ConfigurableSource)?.let { screen(context, it).flatten() }
            ?.firstOrNull { it.key == key }
            ?: fail(EngineError.Other("The source has no such setting."))
        when {
            preference is TwoStatePreference && value is SourcePreferenceValue.Bool ->
                preference.change(value.value) { preference.isChecked = value.value }
            preference is ListPreference && value is SourcePreferenceValue.Text -> {
                if (preference.entryValues.orEmpty().none { it.toString() == value.value }) invalid()
                preference.change(value.value) { preference.value = value.value }
            }
            preference is EditTextPreference && value is SourcePreferenceValue.Text ->
                preference.change(value.value) { preference.text = value.value }
            preference is MultiSelectListPreference && value is SourcePreferenceValue.Choices -> {
                if (!preference.entryValues.orEmpty().map { it.toString() }.containsAll(value.values)) invalid()
                preference.change(value.values) { preference.values = value.values }
            }
            else -> invalid()
        }
    }

    /** Sets a cover-quality choice nobody has touched yet to its lowest value, as the desktop app does. */
    fun lowerCoverQuality(context: Context, source: Source) {
        if (source !is ConfigurableSource) return
        // Building the screen stores the defaults, so look at what was stored before that.
        val stored = context.getSharedPreferences(source.preferenceKey(), Context.MODE_PRIVATE).all.keys.toSet()
        val choice = screen(context, source).flatten().filterIsInstance<ListPreference>().firstOrNull {
            val words = "${it.key} ${it.title}"
            it.key !in stored && words.contains("cover", ignoreCase = true) && words.contains("quality", ignoreCase = true)
        } ?: return
        val labels = choice.entries.orEmpty().map { it.toString() }
        val low = labels.indexOfFirst { label ->
            listOf("low", "small", "minimum", "data saver").any { label.contains(it, ignoreCase = true) }
        }
        val value = choice.entryValues.orEmpty().let { it.getOrNull(low) ?: it.lastOrNull() }?.toString() ?: return
        choice.change(value) { choice.value = value }
    }

    /** The source may refuse a value, or store it itself, in its change listener. */
    private fun Preference.change(value: Any, store: () -> Unit) {
        if (!callChangeListener(value)) fail(EngineError.Other("The source did not accept this setting."))
        store()
    }

    private fun invalid(): Nothing = fail(EngineError.Other("This value does not fit the setting."))

    private fun screen(context: Context, source: ConfigurableSource): PreferenceScreen {
        val themed = ContextThemeWrapper(context, androidx.preference.R.style.PreferenceThemeOverlay)
        @Suppress("RestrictedApi")
        val manager = PreferenceManager(themed)
        manager.sharedPreferencesName = source.preferenceKey()
        manager.sharedPreferencesMode = Context.MODE_PRIVATE
        return manager.createPreferenceScreen(themed).also(source::setupPreferenceScreen)
    }

    private fun PreferenceGroup.flatten(): List<Preference> = buildList {
        this@flatten.forEach { if (it is PreferenceGroup) addAll(it.flatten()) else add(it) }
    }

    private fun toModel(preference: Preference): SourcePreference? {
        val key = preference.key ?: return null
        if (!preference.isVisible) return null
        val title = preference.title?.toString().orEmpty()
        val summary = preference.summary?.toString()
        val enabled = preference.isEnabled
        return when (preference) {
            is TwoStatePreference -> SourcePreference.Toggle(key, title, summary, enabled, preference.isChecked)
            is ListPreference -> SourcePreference.Choice(
                key, title, summary, enabled, entries(preference.entries, preference.entryValues), preference.value,
            )
            is MultiSelectListPreference -> SourcePreference.MultiChoice(
                key, title, summary, enabled, entries(preference.entries, preference.entryValues),
                preference.values.orEmpty().toSet(),
            )
            is EditTextPreference -> SourcePreference.Text(key, title, summary, enabled, preference.text.orEmpty())
            else -> null // Buttons and headings have nothing to store.
        }
    }

    private fun entries(labels: Array<out CharSequence>?, values: Array<out CharSequence>?) =
        labels.orEmpty().zip(values.orEmpty()) { label, value -> label.toString() to value.toString() }
}
