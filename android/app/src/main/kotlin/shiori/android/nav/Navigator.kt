package shiori.android.nav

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

/** Where the app is. Each section keeps its own stack, so leaving one and coming back loses nothing. */
class Navigator internal constructor(
    sectionIndex: MutableState<Int>,
    internal val stacks: List<NavBackStack<NavKey>>,
) {
    private var index by sectionIndex

    val section: Route.Section get() = sections[index]
    val current: Route get() = stacks[index].last() as Route
    internal val visibleStacks: List<NavBackStack<NavKey>>
        get() = if (index == 0) listOf(stacks[0]) else listOf(stacks[0], stacks[index])

    /** Opens a screen on top of this section. Opening what is already showing does nothing. */
    fun open(route: Route) {
        if (route is Route.Section) return select(route)
        if (current != route) stacks[index].add(route)
    }

    fun select(section: Route.Section) {
        index = sections.indexOf(section)
    }

    /** One screen back; from another section's root, to the shelf. The system handles the last one. */
    fun back() {
        val stack = stacks[index]
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else if (index != 0) index = 0
    }

    companion object {
        val sections: List<Route.Section> = listOf(Route.Shelf, Route.Browse, Route.Activity)
    }
}

@Composable
fun rememberNavigator(): Navigator {
    val index = rememberSaveable { mutableIntStateOf(0) }
    val stacks = Navigator.sections.map { rememberNavBackStack(it) }
    return remember(index, *stacks.toTypedArray()) { Navigator(index, stacks) }
}
