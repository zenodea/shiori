package shiori.android.reader

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import androidx.lifecycle.ViewModel

/** Keeps the reader while other screens lie over it, and gives back memory when the system asks. */
internal class HeldReader(private val appContext: Context) : ViewModel(), ComponentCallbacks2 {
    private var held: ReaderState? = null
    private var heldFor: Pair<ReaderContent, String?>? = null

    init {
        appContext.registerComponentCallbacks(this)
    }

    /** The reader for this [content] and [initialChapter]; a new one starts at [chapter] and [page]. */
    fun reader(content: ReaderContent, initialChapter: String?, chapter: String?, page: Int): ReaderState {
        val key = content to initialChapter
        held?.let { if (heldFor == key) return it else it.close() }
        heldFor = key
        return ReaderState(content, chapter, page).also { held = it }
    }

    override fun onCleared() {
        appContext.unregisterComponentCallbacks(this)
        held?.close()
    }

    override fun onTrimMemory(level: Int) {
        held?.trimMemory()
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        held?.trimMemory()
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit
}
