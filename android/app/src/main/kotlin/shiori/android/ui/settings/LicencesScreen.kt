package shiori.android.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.TwoPane
import shiori.android.design.parts.ListRow
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.fadingEdges
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator

/** The list, and the full text: next to it when there is room, instead of it otherwise. */
@Composable
fun LicencesScreen(container: AppContainer, navigator: Navigator) {
    var openTitle by rememberSaveable { mutableStateOf<String?>(null) }
    val open = licences.firstOrNull { it.title == openTitle }
    val twoPane = LocalWindowLayout.current.twoPane
    val list = rememberLazyListState()
    val text = rememberSaveable(openTitle, saver = LazyListState.Saver) { LazyListState() }
    BackHandler(enabled = open != null && !twoPane) { openTitle = null }
    Column(Modifier.fillMaxSize()) {
        if (twoPane || open == null) {
            ScreenHeader("Open source licences", onBack = navigator::back)
        } else {
            ScreenHeader(open.title, onBack = { navigator.backButton { openTitle = null } })
        }
        when {
            twoPane -> TwoPane(
                first = { LicenceList(list, open ?: licences.first(), Modifier.padding(start = 20.dp, end = 16.dp)) { openTitle = it.title } },
                second = { LicenceText(open ?: licences.first(), text, Modifier.padding(start = 16.dp, end = 32.dp)) },
                modifier = Modifier.weight(1f),
            )
            open == null -> LicenceList(list, null, Modifier.weight(1f).padding(horizontal = 16.dp)) { openTitle = it.title }
            else -> LicenceText(open, text, Modifier.weight(1f).padding(horizontal = 20.dp))
        }
    }
}

@Composable
private fun bottom() = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())

@Composable
private fun LicenceList(state: LazyListState, selected: Licence?, modifier: Modifier, onOpen: (Licence) -> Unit) {
    LazyColumn(modifier.fillMaxSize().fadingEdges(state), state, contentPadding = bottom()) {
        items(licences, key = { it.title }) { licence ->
            ListRow(
                licence.title,
                detail = licence.licence,
                selected = licence == selected,
                onClick = { onOpen(licence) },
                titleLines = 2,
                trailing = { Icon(ShioriIcons.Forward, null, Modifier.padding(16.dp).widthIn(max = 18.dp), tint = Shiori.colors.textMuted) },
            )
        }
    }
}

@Composable
private fun LicenceText(licence: Licence, state: LazyListState, modifier: Modifier) {
    val assets = LocalContext.current.assets
    val text by produceState(emptyList<Paragraph>(), licence) {
        value = withContext(Dispatchers.IO) {
            paragraphs(assets.open("licenses/${licence.asset}").bufferedReader().use { it.readText() })
        }
    }
    Box(modifier.fillMaxSize()) {
        SelectionContainer {
            LazyColumn(
                Modifier.widthIn(max = 640.dp).fadingEdges(state), state,
                contentPadding = bottom(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(text) { _, paragraph ->
                    Text(
                        paragraph.text,
                        if (paragraph.heading) Modifier.semantics { heading() } else Modifier,
                        color = if (paragraph.heading) Shiori.colors.text else Shiori.colors.text2,
                        style = if (paragraph.heading) ShioriType.paneTitle else ShioriType.body,
                    )
                }
            }
        }
    }
}
