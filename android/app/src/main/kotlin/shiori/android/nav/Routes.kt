package shiori.android.nav

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import shiori.android.catalog.MangaRef

/** Every screen. Routes are saved across folding and process death, so keep them small. */
@Serializable
sealed interface Route : NavKey {
    /** The three sections of the bar or rail. */
    @Serializable
    sealed interface Section : Route

    @Serializable data object Shelf : Section
    @Serializable data object Home : Section
    @Serializable data object Browse : Section
    @Serializable data object Updates : Section
    @Serializable data object Activity : Section

    @Serializable data class Manga(val manga: MangaRef) : Route

    /** [chapterId] null opens the first chapter. */
    @Serializable data class Reader(val manga: MangaRef, val chapterId: String? = null, val page: Int = 0) : Route

    @Serializable data object Settings : Route
    @Serializable data object Repositories : Route
    @Serializable data object Licences : Route
}
