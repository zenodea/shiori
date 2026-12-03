package shiori.android.nav

import androidx.compose.runtime.key
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import shiori.android.design.motion.Motion

/** Where the app is. Each section keeps its own stack, so leaving one and coming back loses nothing. */
class Navigator internal constructor(
    private val sectionIndex: MutableState<Int>,
    internal val stacks: List<NavBackStack<NavKey>>,
    /** The screen that uses it; null for the app itself. */
    private val owner: Route? = null,
    private val moved: Moved = Moved(),
) {
    internal class Moved {
        private var at: Long? = null
        fun now() {
            at = SystemClock.uptimeMillis()
        }

        /** So recently that a tap can still mean the screen before. */
        val justNow: Boolean get() = at?.let { SystemClock.uptimeMillis() - it < Motion.PANEL_MS + PAUSE_MS } == true
    }

    private var index by sectionIndex

    val section: Route.Section get() = sections[index]
    val current: Route get() = stacks[index].last() as Route
    internal val stack: NavBackStack<NavKey> get() = stacks[index]

    /** At the root of another section: back leads Home, not out of the app. */
    internal val backToHome: Boolean get() = index != HOME && stack.size == 1

    /**
     * For one screen: it does nothing once another screen is the current one. A screen stays there,
     * and takes taps, while it moves away.
     */
    @Composable
    fun from(screen: Route): Navigator = remember(this, screen) { Navigator(sectionIndex, stacks, screen, moved) }

    private val isCurrent: Boolean get() = owner == null || current == owner

    /** Opens a screen on top of this section. Opening what is already showing does nothing. */
    fun open(route: Route) {
        if (route is Route.Section) return select(route)
        if (!isCurrent || current == route) return
        stacks[index].add(route)
        moved.now()
    }

    /** From one section to another also while they change, because that opens nothing on top. */
    fun select(section: Route.Section) {
        if (isCurrent || current is Route.Section) index = sections.indexOf(section)
    }

    /**
     * One screen back; from another section's root, Home. The system handles the last one.
     * All back buttons are in one place, so a screen's own does nothing just after the screen came.
     */
    fun back() = backButton(::leave)

    /** For a back button that closes something inside its screen. */
    fun backButton(close: () -> Unit) {
        if (!isCurrent || owner != null && moved.justNow) return
        moved.now()
        close()
    }

    private fun leave() {
        val stack = stacks[index]
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else if (index != HOME) index = HOME
    }

    companion object {
        private const val PAUSE_MS = 400
        val sections: List<Route.Section> = listOf(Route.Shelf, Route.Browse, Route.Home, Route.Updates, Route.Activity)
        private val HOME = sections.indexOf(Route.Home)
    }
}

@Composable
fun rememberNavigator(start: Route.Section = Route.Home): Navigator =
    // Not what a version with other sections saved.
    key("library, browse, home, updates, downloads") {
        val index = rememberSaveable { mutableIntStateOf(Navigator.sections.indexOf(start)) }
        val stacks = Navigator.sections.map { rememberNavBackStack(it) }
        remember(index, *stacks.toTypedArray()) { Navigator(index, stacks) }
    }
