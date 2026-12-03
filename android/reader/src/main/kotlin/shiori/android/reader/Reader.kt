package shiori.android.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori

/**
 * The reader. [initialChapterId] null means the first chapter. The open chapter and page belong
 * to the reader and are saved across folding and process death with `rememberSaveable`.
 *
 * Placeholder: the reader crewmate replaces the body, not the signature.
 */
@Composable
fun Reader(
    content: ReaderContent,
    initialChapterId: String?,
    settings: ReaderSettings,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chapters by content.chapters.collectAsState()
    val chapterId by rememberSaveable { mutableStateOf(initialChapterId) }
    val chapter = chapters?.let { list -> list.firstOrNull { it.id == chapterId } ?: list.firstOrNull() }
    Box(modifier.fillMaxSize().background(Shiori.colors.readerBg)) {
        Column {
            ScreenHeader(content.mangaTitle, onBack = onBack, actions = {
                ShioriIconButton(ShioriIcons.Sliders, "Reading settings", onOpenSettings)
            })
            EmptyState(
                ShioriIcons.Book,
                title = chapter?.let { "${it.number} ${it.title}" } ?: "Reader",
                message = if (settings.rightToLeft) "Right to left" else "Left to right",
            )
        }
    }
}
