package shiori.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import shiori.core.Chapter
import shiori.core.CoverLabelPosition
import shiori.core.ExportAppearance
import shiori.core.ExportPlan
import shiori.core.ExportRoute
import shiori.core.sanitizeExportText
import shiori.export.CoverRenderer
import shiori.export.FileNameFormatter
import org.jetbrains.skia.Image as SkiaImage

@Composable
internal fun ExportAppearanceDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val manga = state.selectedManga ?: return
    val selected = remember(state.chapters, state.selectedChapterIds) {
        state.chapters.filter { it.id in state.selectedChapterIds }
            .sortedWith(compareBy<Chapter> { it.number }.thenBy { it.uploadDate })
    }
    val parts = remember(selected, state.chaptersPerFile) { ExportPlan.planParts(selected, state.chaptersPerFile) }
    // The preview always shows the first file of this export.
    val part = parts.firstOrNull()
    val chapterId = part?.chapters?.firstOrNull()?.id.orEmpty()
    LaunchedEffect(manga.id, chapterId) { onEvent(WorkbenchEvent.LoadExportCover(chapterId)) }
    val editorScroll = rememberScrollState()
    val appearance = state.appearance
    val label = appearance.labelFor(1, part?.chapters.orEmpty())
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var renderError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.coverPreviewSource, state.kindleModel, state.cropPageMargins, label, appearance.coverLabelPosition) {
        // Keep the previous render visible during typing rather than flashing a spinner.
        renderError = null
        val source = state.coverPreviewSource ?: return@LaunchedEffect
        delay(120) // Coalesce typing; do not perform full-size image work on the UI thread.
        try {
            image = withContext(Dispatchers.Default) {
                val renderer = CoverRenderer()
                val base = renderer.prepare(source.bytes, state.kindleModel, state.cropPageMargins, source.mangaCover)
                SkiaImage.makeFromEncoded(renderer.label(base, label, position = appearance.coverLabelPosition).bytes).toComposeImageBitmap()
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { renderError = error.message ?: "Could not render cover." }
    }
    WorkbenchDialog({ onEvent(WorkbenchEvent.CloseExportAppearance) }, maxWidth = 840.dp) {
        Surface(shape = RoundedCornerShape(20.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.fillMaxWidth().height(600.dp).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Fixed row heights keep the layout identical across platform fonts.
                Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    WText("Export title & cover", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    SmallAction("Done", { onEvent(WorkbenchEvent.CloseExportAppearance) })
                }
                TextDivider()
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize().verticalScroll(editorScroll), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                        AppearanceSection("Title") {
                            AppearanceTextField(appearance.title, "Export title", manga.title) {
                                onEvent(WorkbenchEvent.SetExportAppearance(appearance.copy(title = sanitizeExportText(it, ExportAppearance.MAX_TITLE_LENGTH))))
                            }
                        }
                        AppearanceSection("Numbering") {
                            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                                WText("Start at", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                val first = appearance.firstPartNumber
                                StepperButton("−", "Start numbering one lower", first > 1) {
                                    onEvent(WorkbenchEvent.SetExportAppearance(appearance.copy(firstPartNumber = first - 1)))
                                }
                                Box(Modifier.widthIn(min = 72.dp), contentAlignment = Alignment.Center) {
                                    WText("Part ${first.toString().padStart(2, '0')}", style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
                                }
                                StepperButton("+", "Start numbering one higher", first < ExportAppearance.MAX_FIRST_PART_NUMBER) {
                                    onEvent(WorkbenchEvent.SetExportAppearance(appearance.copy(firstPartNumber = first + 1)))
                                }
                            }
                        }
                        AppearanceSection("Cover label") {
                            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                                WText("Show on cover", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                ToggleSwitch(appearance.coverLabelEnabled, "Show label on cover") {
                                    onEvent(WorkbenchEvent.SetExportAppearance(appearance.copy(coverLabelEnabled = it)))
                                }
                            }
                            if (appearance.coverLabelEnabled) {
                                AppearanceTextField(appearance.coverLabelTemplate, "Cover label text", ExportAppearance.DEFAULT_COVER_LABEL) {
                                    onEvent(WorkbenchEvent.SetExportAppearance(appearance.copy(coverLabelTemplate = sanitizeExportText(it, ExportAppearance.MAX_LABEL_LENGTH))))
                                }
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    WText("Use {part} and {chapters}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                                    SmallAction("Reset", {
                                        onEvent(WorkbenchEvent.SetExportAppearance(appearance.copy(coverLabelTemplate = ExportAppearance.DEFAULT_COVER_LABEL)))
                                    })
                                }
                                val positions = CoverLabelPosition.entries
                                SegmentedTrack(
                                    selectedIndex = positions.indexOf(appearance.coverLabelPosition),
                                    optionCount = positions.size,
                                    modifier = Modifier.fillMaxWidth(),
                                    height = 44.dp,
                                ) {
                                    positions.forEach { position ->
                                        SegmentedOption(
                                            position.name.lowercase().replaceFirstChar(Char::uppercase),
                                            appearance.coverLabelPosition == position,
                                            { onEvent(WorkbenchEvent.SetExportAppearance(appearance.copy(coverLabelPosition = position))) },
                                            Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    VerticalOverflowFades(editorScroll.canScrollBackward, editorScroll.canScrollForward, palette.surface, Modifier.matchParentSize())
                    }
                    Column(Modifier.weight(0.75f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        WText("Cover preview", style = MaterialTheme.typography.labelLarge)
                        Box(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 350.dp)
                            .clip(RoundedCornerShape(12.dp)).background(palette.sunken)
                            .semantics { contentDescription = "Export cover preview" }, contentAlignment = Alignment.Center) {
                            val error = state.coverPreviewError ?: renderError
                            val bitmap = image
                            when {
                                error != null -> WText(error, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                                state.coverPreviewLoading || state.coverPreviewSource == null -> CircularProgressIndicator(Modifier.size(28.dp), color = palette.accent)
                                bitmap != null -> Image(bitmap, "Processed cover with ${label ?: "no label"}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                else -> CircularProgressIndicator(Modifier.size(28.dp), color = palette.accent)
                            }
                        }
                        state.coverPreviewSource?.notice?.let { WText(it, style = MaterialTheme.typography.bodySmall, color = palette.textMuted) }
                        if (state.coverPreviewError != null || renderError != null) SmallAction("Retry cover", { onEvent(WorkbenchEvent.LoadExportCover(chapterId, force = true)) })
                        if (parts.isEmpty()) WText("Select chapters to preview part numbering.", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSection(label: String, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalShioriPalette.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        WText(label, Modifier.height(20.dp), style = MaterialTheme.typography.labelLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = palette.textMuted)
        content()
    }
}

@Composable
private fun AppearanceTextField(value: String, description: String, placeholder: String, onChange: (String) -> Unit) {
    val palette = LocalShioriPalette.current
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.text),
        cursorBrush = SolidColor(palette.accent),
        modifier = Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp))
            .background(palette.sunken).border(1.dp, palette.controlBorder, RoundedCornerShape(12.dp))
            .padding(12.dp).semantics { contentDescription = description },
        decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) WText(placeholder, style = MaterialTheme.typography.bodyMedium, color = palette.textFaint, maxLines = 1)
            field()
        } },
    )
}
