package fr.opuscule.android.ui

import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.method.LinkMovementMethod
import android.text.Spannable
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.URLSpan
import android.net.Uri
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.widget.TextView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.opuscule.android.AppState
import fr.opuscule.android.data.DictionaryEntry
import fr.opuscule.android.data.ReviewQuestion
import io.noties.markwon.Markwon
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.core.spans.HeadingSpan
import io.noties.markwon.ext.tables.TablePlugin
import kotlinx.coroutines.launch

@Composable
fun OpusculeLogo(modifier: Modifier = Modifier, compact: Boolean = false) {
    val logoSize = if (compact) 36.dp else 76.dp
    val foreground = MaterialTheme.colorScheme.onPrimary
    Box(
        modifier.size(logoSize).clip(RoundedCornerShape(if (compact) 11.dp else 23.dp)).background(Opuscule),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(if (compact) 21.dp else 43.dp)) {
            val stroke = Stroke(width = if (compact) 2.4.dp.toPx() else 4.dp.toPx())
            val path = Path().apply {
                moveTo(center.x, size.height * .08f)
                cubicTo(size.width * .82f, size.height * .18f, size.width * .9f, size.height * .52f, center.x, size.height * .92f)
                cubicTo(size.width * .1f, size.height * .52f, size.width * .18f, size.height * .18f, center.x, size.height * .08f)
            }
            drawPath(path, foreground, style = stroke)
            drawCircle(foreground, radius = size.minDimension * .12f, center = center)
        }
    }
}

@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val compact = LocalCompactInterface.current
    Column(modifier.fillMaxWidth().background(Surface)) {
        Row(
            Modifier.fillMaxWidth().height(if (compact) 44.dp else 50.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                subtitle?.takeUnless { compact }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(Modifier.height(40.dp), contentAlignment = Alignment.Center) { action?.invoke() }
        }
        HorizontalDivider(color = Divider.copy(alpha = .65f))
    }
}

@Composable
fun DetailScaffold(
    title: String,
    onBack: () -> Unit,
    action: (@Composable () -> Unit)? = null,
    applyStatusInset: Boolean = false,
    floatingAction: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val compact = LocalCompactInterface.current
    Scaffold(
        containerColor = Canvas,
        floatingActionButton = { floatingAction?.invoke() },
        topBar = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Surface)
                    .then(if (applyStatusInset) Modifier.statusBarsPadding() else Modifier),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(if (compact) 44.dp else 50.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Ink)
                    }
                    Text(
                        title,
                        Modifier.weight(1f).padding(horizontal = 6.dp),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(Modifier.height(38.dp), contentAlignment = Alignment.Center) { action?.invoke() }
                }
                HorizontalDivider(color = Divider.copy(alpha = .65f))
            }
        },
        content = content,
    )
}

@Composable
fun ActionRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    onClick: () -> Unit,
    destructive: Boolean = false,
    accent: Color = Opuscule,
    accentSoft: Color = OpusculeSoft,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
                .background(if (destructive) DangerSoft else accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (destructive) Danger else accent, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (destructive) Danger else Ink)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (trailing != null) trailing() else Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Muted)
    }
}

@Composable
fun SectionLabel(value: String) {
    Text(
        value.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = Muted,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(top = 8.dp, bottom = 5.dp),
    )
}

@Composable
fun LibraryModeSwitch(selectedArticles: Boolean, selectFiles: () -> Unit, selectArticles: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(15.dp)).background(Surface).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf(false to "Mes notes", true to "Articles").forEach { (articles, label) ->
            val selected = selectedArticles == articles
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (selected) ReadingPaper else Color.Transparent)
                    .clickable { if (articles) selectArticles() else selectFiles() }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (selected) Ink else Muted,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick,
        modifier.height(54.dp),
        enabled = enabled,
        shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Opuscule,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = Divider,
            disabledContentColor = Muted,
        ),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick,
        modifier.height(52.dp),
        enabled = enabled,
        shape = RoundedCornerShape(15.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Divider),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun ReviewChoiceList(
    question: ReviewQuestion,
    selectedIndex: Int?,
    revealed: Boolean,
    onSelect: (Int) -> Unit,
) {
    val choices = reviewChoices(question)
    if (choices.isEmpty()) return
    val correctIndex = reviewCorrectIndex(question)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        choices.forEachIndexed { index, choice ->
            val selected = selectedIndex == index
            val correct = revealed && correctIndex == index
            val wrongSelection = revealed && correctIndex != null && selected && correctIndex != index
            val accent = when {
                correct -> Success
                wrongSelection -> Danger
                selected -> Opuscule
                else -> Divider
            }
            val background = when {
                correct -> SuccessSoft
                wrongSelection -> DangerSoft
                selected -> OpusculeSoft
                else -> ReadingPaper
            }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                    .background(background).border(1.dp, accent, RoundedCornerShape(15.dp))
                    .clickable(enabled = !revealed) { onSelect(index) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape)
                        .background(if (selected || correct) accent else Surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        ('A'.code + index).toChar().toString(),
                        color = if (selected || correct) Color.White else Muted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Text(choice, Modifier.padding(start = 11.dp).weight(1f), color = Ink)
            }
        }
    }
}

fun reviewChoices(question: ReviewQuestion): List<String> = when {
    question.choices.isNotEmpty() -> question.choices
    question.type == "true_false" -> listOf("Vrai", "Faux")
    else -> emptyList()
}

fun reviewCorrectIndex(question: ReviewQuestion): Int? {
    val choices = reviewChoices(question)
    return question.correctIndex?.takeIf { it in choices.indices }
        ?: choices.indexOfFirst { it.trim().equals(question.answer.trim(), ignoreCase = true) }
            .takeIf { it >= 0 }
}

@Composable
fun ReviewChoiceResult(question: ReviewQuestion, selectedIndex: Int?) {
    val correctIndex = reviewCorrectIndex(question)
    val isCorrect = correctIndex != null && selectedIndex == correctIndex
    val statusColor = when {
        correctIndex == null -> Warning
        isCorrect -> Success
        else -> Danger
    }
    val statusBackground = when {
        correctIndex == null -> OpusculeSoft
        isCorrect -> SuccessSoft
        else -> DangerSoft
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp))
                .background(statusBackground).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                when {
                    correctIndex == null -> "CORRECTION INDISPONIBLE"
                    isCorrect -> "BONNE RÉPONSE"
                    else -> "À REVOIR"
                },
                color = statusColor,
                style = MaterialTheme.typography.labelMedium,
            )
            Text(
                when {
                    correctIndex == null -> "Ce QCM ne fournit pas de réponse correcte exploitable. Votre choix ne sera pas compté automatiquement comme faux."
                    isCorrect -> "Votre choix correspond à la réponse attendue."
                    else -> "La bonne réponse est indiquée en vert et votre choix en rouge."
                },
                color = Ink,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        ReviewChoiceList(question, selectedIndex, true) {}
        question.explanation.takeIf(String::isNotBlank)?.let {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Surface).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text("EXPLICATION", color = Muted, style = MaterialTheme.typography.labelMedium)
                Text(it, color = Ink, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
fun LoadingPane(label: String = "Chargement…") {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
            CircularProgressIndicator(Modifier.size(26.dp), color = Opuscule, strokeWidth = 2.5.dp)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = Muted)
        }
    }
}

@Composable
fun EmptyPane(title: String, message: String, icon: ImageVector, action: String? = null, onAction: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().padding(34.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(58.dp).clip(CircleShape).background(Surface), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Ink)
            }
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = Muted)
            if (action != null && onAction != null) SecondaryButton(action, onAction)
        }
    }
}

@Composable
fun ErrorPane(message: String, retry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(30.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Impossible de charger", style = MaterialTheme.typography.titleLarge)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = Muted)
            SecondaryButton("Réessayer", retry)
        }
    }
}

@Composable
fun InlineNotice(message: String, visible: Boolean) {
    AnimatedVisibility(
        visible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
    ) {
        Text(
            message,
            color = Success,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(SuccessSoft).padding(12.dp),
        )
    }
}

@Composable
fun ReadingFontSizeControl(state: AppState, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        AnimatedVisibility(expanded, enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Surface)
                    .border(1.dp, Divider, RoundedCornerShape(50)).padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { state.updateReadingFontSize(state.readingFontSize - 1f) },
                    modifier = Modifier.size(38.dp),
                    enabled = state.readingFontSize > 14f,
                ) { Text("A", color = Ink, style = MaterialTheme.typography.bodyMedium) }
                Text(
                    "${state.readingFontSize.toInt()}",
                    Modifier.padding(horizontal = 3.dp),
                    color = Muted,
                    style = MaterialTheme.typography.labelMedium,
                )
                IconButton(
                    onClick = { state.updateReadingFontSize(state.readingFontSize + 1f) },
                    modifier = Modifier.size(38.dp),
                    enabled = state.readingFontSize < 25f,
                ) { Text("A", color = Ink, style = MaterialTheme.typography.titleLarge) }
                Box(Modifier.width(1.dp).height(20.dp).background(Divider))
                IconButton(onClick = { expanded = false }, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.Close, "Fermer", tint = Muted, modifier = Modifier.size(15.dp))
                }
            }
        }
        AnimatedVisibility(!expanded, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(Opuscule)
                    .clickable { expanded = true },
                contentAlignment = Alignment.Center,
            ) {
                Text("Aa", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun MarkdownView(markdown: String, modifier: Modifier = Modifier, onWikiLink: ((String) -> Unit)? = null) {
    val parts = remember(markdown) { splitMarkdown(markdown) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        parts.forEachIndexed { index, part ->
            when (part) {
                is MarkdownPart.Text -> if (part.value.isNotBlank()) {
                    NativeMarkdownText(part.value, Modifier.fillMaxWidth(), onWikiLink)
                }
                is MarkdownPart.Mermaid -> MermaidDiagram(part.value, index)
                is MarkdownPart.Image -> MarkdownImage(part)
            }
        }
    }
}

@Composable
private fun MarkdownImage(part: MarkdownPart.Image) {
    val remote = part.source.startsWith("https://", true) ||
        part.source.startsWith("http://", true) ||
        part.source.startsWith("data:image/", true)
    if (remote) {
        coil.compose.AsyncImage(
            model = part.source,
            contentDescription = part.alt.ifBlank { "Image de la note" },
            modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 420.dp)
                .clip(RoundedCornerShape(18.dp)).background(Surface),
        )
    } else {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Image locale indisponible", color = Ink, style = MaterialTheme.typography.titleMedium)
            Text(
                part.alt.ifBlank { part.source.substringAfterLast('/').substringAfterLast('\\') },
                color = Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun NativeMarkdownText(markdown: String, modifier: Modifier, onWikiLink: ((String) -> Unit)?) {
    val context = LocalContext.current
    val state: AppState = viewModel()
    val readingFontSize = LocalReadingFontSize.current
    val readingPixels = with(LocalDensity.current) { readingFontSize.sp.toPx() }
    val font = when (LocalAppFont.current) {
        "serif" -> "serif"
        "mono" -> "monospace"
        else -> "sans-serif"
    }
    val ink = Ink
    val dark = LocalIsDarkTheme.current
    val accent = if (dark) Color(0xFFC4B1FC) else Color(0xFF6041AC)
    val link = if (dark) Color(0xFF9BC7FF) else Color(0xFF255AA8)
    val quote = if (dark) Color(0xFFF0C385) else Color(0xFF8C500B)
    val accentSoft = accent.copy(alpha = .24f)
    val surface = Surface
    val divider = Divider
    var selectedWord by remember { mutableStateOf<String?>(null) }
    val markwon = remember(context, ink, accent, link, quote, surface, divider, font) {
        Markwon.builder(context)
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureTheme(builder: MarkwonTheme.Builder) {
                    builder
                        .linkColor(link.toArgbCompat())
                        .isLinkUnderlined(false)
                        .blockQuoteColor(quote.toArgbCompat())
                        .listItemColor(accent.toArgbCompat())
                        .codeTextColor(accent.toArgbCompat())
                        .codeBlockTextColor(ink.toArgbCompat())
                        .codeBackgroundColor(surface.toArgbCompat())
                        .codeBlockBackgroundColor(surface.toArgbCompat())
                        .headingBreakColor(divider.toArgbCompat())
                        .thematicBreakColor(divider.toArgbCompat())
                        .headingTypeface(Typeface.create(font, Typeface.BOLD))
                        .headingTextSizeMultipliers(floatArrayOf(1.75f, 1.42f, 1.22f, 1.08f, 1f, .96f))
                }
            })
            .usePlugin(TablePlugin.create(context))
            .build()
    }
    AndroidView(
        modifier = modifier,
        factory = {
            TextView(it).apply {
                setTextColor(ink.toArgbCompat())
                setLinkTextColor(link.toArgbCompat())
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, readingPixels)
                setLineSpacing(2f, 1.5f)
                justificationMode = android.text.Layout.JUSTIFICATION_MODE_INTER_WORD
                hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NORMAL
                highlightColor = accentSoft.toArgbCompat()
                movementMethod = if (onWikiLink == null) LinkMovementMethod.getInstance() else WikiLinkMovementMethod(onWikiLink)
                setTextIsSelectable(true)
                fun selectedDictionaryWord(): String? {
                    val start = selectionStart.coerceAtLeast(0)
                    val end = selectionEnd.coerceAtLeast(start)
                    val selected = text.substring(start, end).trim()
                    return Regex("[\\p{L}]+(?:[-’'][\\p{L}]+)*").find(selected)?.value
                        ?.takeIf { selected.matches(Regex("\\s*[^\\s]+\\s*")) && it.length <= 80 }
                }
                customSelectionActionModeCallback = object : ActionMode.Callback {
                    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                        menu.add(0, 9137, 10, "Dictionnaire")
                            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                        post {
                            selectedDictionaryWord()?.let { word ->
                                selectedWord = word
                                mode.finish()
                            }
                        }
                        return true
                    }
                    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
                    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                        if (item.itemId != 9137) return false
                        selectedDictionaryWord()?.let { selectedWord = it }
                        mode.finish()
                        return true
                    }
                    override fun onDestroyActionMode(mode: ActionMode) = Unit
                }
            }
        },
        update = {
            it.setTextColor(ink.toArgbCompat())
            it.setLinkTextColor(link.toArgbCompat())
            it.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, readingPixels)
            it.typeface = Typeface.create(font, Typeface.NORMAL)
            it.highlightColor = accentSoft.toArgbCompat()
            it.movementMethod = if (onWikiLink == null) LinkMovementMethod.getInstance() else WikiLinkMovementMethod(onWikiLink)
            val rendered = SpannableStringBuilder(markwon.toMarkdown(expandWikiLinks(markdown)))
            rendered.getSpans(0, rendered.length, HeadingSpan::class.java).forEach { heading ->
                val color = when (heading.level) {
                    1 -> accent
                    2 -> link
                    3 -> quote
                    else -> ink
                }
                rendered.setSpan(
                    ForegroundColorSpan(color.toArgbCompat()),
                    rendered.getSpanStart(heading),
                    rendered.getSpanEnd(heading),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            markwon.setParsedMarkdown(it, rendered)
        },
    )
    selectedWord?.let { DictionarySheet(state, it) { selectedWord = null } }
}

private sealed interface MarkdownPart {
    data class Text(val value: String) : MarkdownPart
    data class Mermaid(val value: String) : MarkdownPart
    data class Image(val alt: String, val source: String) : MarkdownPart
}

private fun splitMarkdown(markdown: String): List<MarkdownPart> {
    val pattern = Regex("```mermaid\\s*\\n?([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
    val result = mutableListOf<MarkdownPart>()
    var cursor = 0
    pattern.findAll(markdown).take(20).forEach { match ->
        if (match.range.first > cursor) appendMarkdownText(result, markdown.substring(cursor, match.range.first))
        result += MarkdownPart.Mermaid(match.groupValues[1].trim())
        cursor = match.range.last + 1
    }
    if (cursor < markdown.length) appendMarkdownText(result, markdown.substring(cursor))
    return result.ifEmpty { listOf(MarkdownPart.Text(markdown)) }
}

private fun appendMarkdownText(result: MutableList<MarkdownPart>, value: String) {
    val images = Regex("""!\[([^\]]*)]\(([^)]+)\)|!\[\[([^\]]+)]]""")
    var cursor = 0
    images.findAll(value).take(40).forEach { match ->
        if (match.range.first > cursor) result += MarkdownPart.Text(value.substring(cursor, match.range.first))
        val wikiImage = match.groupValues[3].trim()
        if (wikiImage.isNotBlank()) {
            result += MarkdownPart.Image(wikiImage.substringAfterLast('/'), wikiImage)
        } else {
            val rawSource = match.groupValues[2].trim()
            val source = rawSource.substringBefore(" \"").substringBefore(" '").trim('<', '>')
            result += MarkdownPart.Image(match.groupValues[1].trim(), source)
        }
        cursor = match.range.last + 1
    }
    if (cursor < value.length) result += MarkdownPart.Text(value.substring(cursor))
}

@Composable
private fun MermaidDiagram(source: String, key: Int) {
    val state: AppState = viewModel()
    val token = state.token
    val dark = LocalIsDarkTheme.current
    var image by remember(source) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var error by remember(source) { mutableStateOf<String?>(null) }
    var retry by remember(source) { mutableStateOf(0) }
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(source, retry, token, dark) {
        if (token == null || source.isBlank()) {
            error = "Diagramme Mermaid vide."
            return@LaunchedEffect
        }
        image = null
        error = null
        runCatching { state.api.renderMermaid(token, source, dark) }
            .onSuccess { bytes ->
                image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                if (image == null) error = "Image Mermaid illisible."
            }
            .onFailure { error = it.message ?: "Rendu Mermaid indisponible." }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Surface).border(1.dp, Divider, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("DIAGRAMME", style = MaterialTheme.typography.labelMedium, color = Opuscule)
            Text("  Mermaid", style = MaterialTheme.typography.labelMedium, color = Ink, modifier = Modifier.weight(1f))
            if (image != null) {
                IconButton(onClick = { zoomed = true }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.OpenInFull, "Agrandir le diagramme", tint = Opuscule, modifier = Modifier.size(17.dp))
                }
            }
        }
        when {
            image != null -> androidx.compose.foundation.Image(
                image!!,
                contentDescription = "Diagramme Mermaid ${key + 1}",
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 520.dp).clickable { zoomed = true },
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            )
            error != null -> {
                Text(error.orEmpty(), color = Danger, style = MaterialTheme.typography.bodyMedium)
                Text(source, color = Ink, style = MaterialTheme.typography.bodySmall, maxLines = 10, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { retry++ }) { Text("Réessayer", color = Opuscule) }
            }
            else -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(26.dp), color = Opuscule, strokeWidth = 2.5.dp)
            }
        }
    }
    if (zoomed) {
        image?.let { bitmap ->
            ZoomableImageDialog(bitmap, "Diagramme Mermaid ${key + 1}") { zoomed = false }
        }
    }
}

@Composable
private fun ZoomableImageDialog(image: androidx.compose.ui.graphics.ImageBitmap, description: String, dismiss: () -> Unit) {
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = .96f))
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 6f)
                        scale = nextScale
                        offset = if (nextScale <= 1f) Offset.Zero else offset + pan
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = {
                        scale = if (scale > 1.01f) 1f else 2.5f
                        offset = Offset.Zero
                    })
                },
        ) {
            androidx.compose.foundation.Image(
                image,
                contentDescription = description,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            )
            IconButton(
                onClick = dismiss,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(14.dp)
                    .size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = .16f)),
            ) {
                Icon(Icons.Rounded.Close, "Fermer", tint = Color.White)
            }
            Text(
                "Pincez pour zoomer · double-tap pour réinitialiser",
                color = Color.White.copy(alpha = .75f),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp)
                    .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .14f))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

private fun expandWikiLinks(markdown: String): String =
    Regex("\\[\\[([^\\]]+)]]").replace(markdown) { match ->
        val raw = match.groupValues[1]
        val target = raw.substringBefore('|').trim()
        val label = raw.substringAfter('|', target).trim().replace("[", "\\[").replace("]", "\\]")
        if (target.isBlank()) match.value else "[$label](https://opuscule.local/wiki/${Uri.encode(target)})"
    }

private class WikiLinkMovementMethod(private val openWikiLink: (String) -> Unit) : LinkMovementMethod() {
    override fun onTouchEvent(widget: TextView, buffer: Spannable, event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val x = (event.x - widget.totalPaddingLeft + widget.scrollX).toInt()
            val y = (event.y - widget.totalPaddingTop + widget.scrollY).toInt()
            val layout = widget.layout
            if (y in 0..layout.height) {
                val line = layout.getLineForVertical(y)
                val offset = layout.getOffsetForHorizontal(line, x.toFloat())
                val span = buffer.getSpans(offset, offset, URLSpan::class.java).firstOrNull()
                val prefix = "https://opuscule.local/wiki/"
                if (span?.url?.startsWith(prefix) == true) {
                    openWikiLink(Uri.decode(span.url.removePrefix(prefix)))
                    return true
                }
            }
        }
        return super.onTouchEvent(widget, buffer, event)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DictionarySheet(state: AppState, word: String, dismiss: () -> Unit) {
    val token = state.token ?: return
    var language by remember(word) { mutableStateOf("fr") }
    var entry by remember(word) { mutableStateOf<DictionaryEntry?>(null) }
    var loading by remember(word) { mutableStateOf(false) }
    var error by remember(word) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun lookup(nextLanguage: String) {
        language = nextLanguage
        loading = true
        error = null
        entry = null
        scope.launch {
            runCatching { state.api.dictionary(token, word, nextLanguage) }
                .onSuccess { entry = it }
                .onFailure { error = it.message }
            loading = false
        }
    }
    androidx.compose.runtime.LaunchedEffect(word) { lookup("fr") }
    ModalBottomSheet(
        onDismissRequest = dismiss,
        containerColor = ReadingPaper,
        contentColor = Ink,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 22.dp).padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(word, style = MaterialTheme.typography.headlineMedium, color = Ink)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("fr" to "Français", "en" to "English").forEach { (code, label) ->
                    Text(
                        label,
                        color = if (language == code) Opuscule else Ink,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(20.dp))
                            .background(if (language == code) OpusculeSoft else Surface)
                            .clickable { lookup(code) }.padding(horizontal = 15.dp, vertical = 9.dp),
                    )
                }
            }
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when {
                    loading -> CircularProgressIndicator(Modifier.size(28.dp), color = Opuscule)
                    error != null -> Text(error.orEmpty(), color = Danger, style = MaterialTheme.typography.bodyLarge)
                    entry != null -> Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
                        entry!!.phonetic.takeIf(String::isNotBlank)?.let {
                            Text(it, color = Ink, style = MaterialTheme.typography.bodyLarge)
                        }
                        entry!!.definitions.take(6).forEachIndexed { index, definition ->
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                definition.partOfSpeech.takeIf(String::isNotBlank)?.let {
                                    Text(it.uppercase(), color = Opuscule, style = MaterialTheme.typography.labelMedium)
                                }
                                Text("${index + 1}. ${definition.definition}", color = Ink, style = MaterialTheme.typography.bodyLarge)
                                definition.example.takeIf(String::isNotBlank)?.let {
                                    Text("« $it »", color = Ink.copy(alpha = .78f), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        HorizontalDivider(color = Divider)
                        Text("Source : ${entry!!.source}", color = Ink.copy(alpha = .65f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

private fun Color.toArgbCompat(): Int =
    android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

@Composable
fun SurfaceGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface).padding(horizontal = 16.dp, vertical = 7.dp),
        content = content,
    )
}
