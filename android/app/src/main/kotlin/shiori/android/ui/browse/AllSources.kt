package shiori.android.ui.browse

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyListState
import shiori.android.nav.WhenSectionLeft
import shiori.android.design.motion.pressScale
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import shiori.android.catalog.browserCheck
import shiori.android.catalog.coverSource
import shiori.android.catalog.forUser
import shiori.android.catalog.toRef
import shiori.android.design.parts.Cover
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.Skeleton
import shiori.android.design.parts.TextAction
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.nav.sharedCover
import shiori.core.Manga
import shiori.core.Source
import shiori.engine.SourcesFacade

/** What one source answered. */
internal sealed interface Found {
    data object Searching : Found
    data class Results(val manga: List<Manga>) : Found
    data class Failed(val error: Throwable) : Found
}

/** One title, looked up in every source at once. */
internal class AllSourcesModel(private val sources: SourcesFacade) : ViewModel() {
    val found = mutableStateMapOf<String, Found>()
    private var asked: Pair<String, List<String>>? = null
    private var job: Job? = null

    fun search(query: String, wanted: List<Pair<String, Source>>) {
        val request = query to wanted.map { it.second.id }
        if (request == asked) return
        asked = request
        job?.cancel()
        found.clear()
        if (query.isEmpty()) return
        val permits = Semaphore(5)
        job = viewModelScope.launch {
            wanted.forEach { (key, source) ->
                found[key] = Found.Searching
                launch { permits.withPermit { ask(query, key, source) } }
            }
        }
    }

    fun retry(key: String, source: Source) {
        val query = asked?.first ?: return
        found[key] = Found.Searching
        viewModelScope.launch { if (asked?.first == query) ask(query, key, source) }
    }

    private suspend fun ask(query: String, key: String, source: Source) {
        val answer = try {
            Found.Results(sources.searchPage(source.id, query, 1).results.distinctBy { it.id })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Found.Failed(failure)
        }
        if (asked?.first == query) found[key] = answer
    }
}

/** Results of every source below each other, the ones with something first as they come in. */
@Composable
internal fun AllSources(
    query: String,
    groups: List<SourceGroup>,
    language: String?,
    model: AllSourcesModel,
    header: (@Composable () -> Unit)?,
    edge: PaddingValues,
    onOpen: (Manga) -> Unit,
    onPick: (SourceGroup) -> Unit,
) {
    LaunchedEffect(query, groups, language) { model.search(query, groups.map { it.key to it.source(language) }) }
    // Other results start at their top.
    val list = rememberSaveable(query, saver = LazyListState.Saver) { LazyListState() }
    WhenSectionLeft { list.scrollToItem(0) }
    val shown = groups.filter { group -> (model.found[group.key] as? Found.Results)?.manga?.isEmpty() != true }
    LazyColumn(
        Modifier.fillMaxSize(),
        list,
        contentPadding = PaddingValues(bottom = 20.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (header != null) item("header") { header() }
        when {
            query.isEmpty() -> item("hint") {
                Box(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 420.dp)) {
                    EmptyState(ShioriIcons.Search, "Search all sources", "Type a title and Shiori looks for it in your ${groups.size} sources at once.")
                }
            }
            shown.isEmpty() -> item("none") {
                Box(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 420.dp)) {
                    EmptyState(ShioriIcons.Search, "Nothing found", "None of your ${groups.size} sources has “$query”. Check the spelling.")
                }
            }
            else -> items(shown, key = { it.key }) { group ->
                Column(Modifier.animateItem(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val found = model.found[group.key] ?: Found.Searching
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClickLabel = "search only here") { onPick(group) }
                            .padding(edge)
                            .heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        shiori.android.ui.repositories.SourceIcon(group.name, group.iconUrl)
                        Text(group.name, Modifier.weight(1f), color = Shiori.colors.text, style = ShioriType.paneTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (found is Found.Results) Text("${found.manga.size}", color = Shiori.colors.textMuted, style = ShioriType.meta)
                        Icon(ShioriIcons.Forward, null, Modifier.size(18.dp), tint = Shiori.colors.textMuted)
                    }
                    when (found) {
                        Found.Searching -> Row(
                            Modifier.padding(edge).semantics { contentDescription = "Searching ${group.name}" },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) { repeat(3) { Skeleton(Modifier.width(104.dp).aspectRatio(5f / 7f)) } }
                        is Found.Failed -> Row(Modifier.padding(edge), verticalAlignment = Alignment.CenterVertically) {
                            Text(found.error.forUser(), Modifier.weight(1f), color = Shiori.colors.textMuted, style = ShioriType.meta)
                            val source = group.source(language)
                            val openCheck = rememberBrowserCheck { passed -> if (passed) model.retry(group.key, source) }
                            val check = found.error.browserCheck()
                            if (check == null) TextAction("Try again", { model.retry(group.key, source) }) else TextAction(OPEN_BROWSER_CHECK, { openCheck(check) })
                        }
                        is Found.Results -> LazyRow(contentPadding = edge, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(found.manga, key = { it.id }) { manga ->
                                Column(
                                    Modifier.pressScale().width(104.dp).clickable(role = Role.Button, onClickLabel = "open") { onOpen(manga) },
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Cover(manga.coverSource(null), Modifier.sharedCover(manga.toRef()).width(104.dp), Radius.row)
                                    Text(manga.title, color = Shiori.colors.text, style = ShioriType.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
