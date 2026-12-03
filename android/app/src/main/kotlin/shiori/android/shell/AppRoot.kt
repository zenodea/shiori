package shiori.android.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion
import shiori.android.design.parts.LocalCoverLoader
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.theme.ShioriWindow
import shiori.android.di.AppContainer
import shiori.android.nav.LocalSharedTransitionScope
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.rememberNavigator
import shiori.android.readerhost.ReaderRoute
import shiori.android.ui.activity.ActivityScreen
import shiori.android.ui.browse.BrowseScreen
import shiori.android.ui.manga.MangaScreen
import shiori.android.ui.repositories.Body
import shiori.android.ui.repositories.PaneDialog
import shiori.android.ui.repositories.RepositoriesScreen
import shiori.android.ui.settings.LicencesScreen
import shiori.android.ui.settings.SettingsScreen
import shiori.android.ui.shelf.ShelfScreen
import shiori.app.library.DownloadStatus

/** Every screen of the app and how they follow each other. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AppRoot(container: AppContainer, navigator: Navigator = rememberNavigator(), onRestart: () -> Unit = {}) {
    val reduced = LocalReducedMotion.current
    val items by container.downloads.items.collectAsStateWithLifecycle()
    val restartNeeded by container.sources.restartNeeded.collectAsStateWithLifecycle()
    val running = items.count { it.status == DownloadStatus.RUNNING }

    val entries = entryProvider<NavKey> {
        // The sections are one screen, so the bar stays where it is and no section is built again.
        entry<Route.Shelf> {
            BackHandler(navigator.backToShelf, navigator::back)
            SectionScaffold(navigator.from(navigator.section), navigator.section, running) { section ->
                val own = navigator.from(section)
                when (section) {
                    Route.Shelf -> ShelfScreen(container, own)
                    Route.Browse -> BrowseScreen(container, own)
                    Route.Activity -> ActivityScreen(container, own)
                }
            }
        }
        entry<Route.Browse> {}
        entry<Route.Activity> {}
        entry<Route.Manga> { MangaScreen(container, navigator.from(it), it.manga) }
        entry<Route.Reader> { ReaderRoute(container, navigator.from(it), it.manga, it.chapterId) }
        entry<Route.Settings> { SettingsScreen(container, navigator.from(it)) }
        entry<Route.Repositories> { RepositoriesScreen(container, navigator.from(it)) }
        entry<Route.Licences> { LicencesScreen(container, navigator.from(it)) }
    }
    // Every stack stays decorated, so a section that is not showing keeps its state.
    val decorated: List<List<NavEntry<NavKey>>> = navigator.stacks.map { stack ->
        rememberDecoratedNavEntries(
            backStack = stack,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                rememberViewModelStoreNavEntryDecorator<NavKey>(),
            ),
            entryProvider = entries,
        )
    }
    val visible = decorated[0].take(1) + decorated[navigator.stacks.indexOf(navigator.stack)].drop(1)

    ShioriWindow {
        SharedTransitionLayout {
            CompositionLocalProvider(
                LocalSharedTransitionScope provides this,
                LocalCoverLoader provides container.covers,
            ) {
                NavDisplay(
                    entries = visible,
                    onBack = navigator::back,
                    sharedTransitionScope = this,
                    transitionSpec = { transition(reduced, forward = true) },
                    popTransitionSpec = { transition(reduced, forward = false) },
                    predictivePopTransitionSpec = { transition(reduced, forward = false) },
                )
                if (restartNeeded) RestartDialog(onRestart)
            }
        }
    }
}

/** The only way on: until then the extension's code goes on running. */
@Composable
private fun RestartDialog(onRestart: () -> Unit) {
    var restarting by remember { mutableStateOf(false) }
    PaneDialog(
        "Shiori restarts", onDismiss = {}, dismissOutside = false,
        actions = {
            PrimaryButton(if (restarting) "Restarting…" else "Restart", {
                restarting = true
                onRestart()
            }, enabled = !restarting)
        },
    ) {
        Body("The extension was running, and only a restart of Shiori stops all of it. You come back to this screen.")
    }
}

private fun transition(reduced: Boolean, forward: Boolean): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val fade = Motion.spec<Float>(Motion.FADE_MS, false)
    val slide = Motion.spec<androidx.compose.ui.unit.IntOffset>(Motion.PANEL_MS, false)
    val sign = if (forward) 1 else -1
    return (fadeIn(fade) + slideInHorizontally(slide) { sign * it / 12 }) togetherWith
        (fadeOut(fade) + slideOutHorizontally(slide) { -sign * it / 12 })
}
