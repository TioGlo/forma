@file:OptIn(ExperimentalMaterial3Api::class)

package app.forma.coach.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.forma.coach.data.Meal
import app.forma.coach.data.Nutrient
import app.forma.coach.data.formatAmount
import app.forma.coach.ui.theme.LocalFormaColors
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Keeps content clear of a cutout or bar at the sides, on screens whose colour runs to the edge. */
@Composable
fun Modifier.sideInsets(): Modifier =
    windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))

@Composable
fun FormaTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.background,
    actions: @Composable () -> Unit = {},
) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = containerColor,
            scrolledContainerColor = containerColor,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

/** A titled part of a page. Its content sits straight on the page; space separates it from the next. */
@Composable
fun Section(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier
                    .weight(1f)
                    .semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            action?.invoke()
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

/** A tinted block, for the few things that have to stand apart from the page around them. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = color,
        contentColor = contentColor,
        shape = shape,
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/** The main thing to do on a screen. */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled && !busy,
        shape = MaterialTheme.shapes.large,
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
            Spacer(Modifier.width(10.dp))
        }
        content()
    }
}

/** Anything else that can be done there. */
@Composable
fun SecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp),
        enabled = enabled && !busy,
        shape = MaterialTheme.shapes.large,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
            Spacer(Modifier.width(8.dp))
        }
        content()
    }
}

/** One option of several. The chosen one is filled in. */
@Composable
fun Choice(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, Modifier.widthIn(min = 16.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) },
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        colors = FilterChipDefaults.filterChipColors(
            labelColor = scheme.onSurface,
            selectedContainerColor = scheme.primary,
            selectedLabelColor = scheme.onPrimary,
        ),
        border = if (selected) null else BorderStroke(1.dp, scheme.outline),
    )
}

/** Whole numbers to choose from, sharing one line equally so none is left over on the next. */
@Composable
fun NumberChoice(numbers: IntRange, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        numbers.forEach { number ->
            val on = number == selected
            Surface(
                selected = on,
                onClick = { onSelect(number) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                shape = MaterialTheme.shapes.small,
                color = if (on) scheme.primary else Color.Transparent,
                contentColor = if (on) scheme.onPrimary else scheme.onSurface,
                border = if (on) null else BorderStroke(1.dp, scheme.outline),
            ) {
                Text("$number", Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
fun ProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    height: Dp = 8.dp,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(500), label = "bar")
    val shape = RoundedCornerShape(3.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(trackColor),
    ) {
        Box(
            Modifier
                .fillMaxWidth(animated)
                .fillMaxHeight()
                .clip(shape)
                .background(color),
        )
    }
}

/** Protein, carbs and the like against the day's target: the amount leads, the target explains it. */
@Composable
fun MacroAmount(
    label: String,
    grams: Double,
    target: Int,
    modifier: Modifier = Modifier,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    track: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    Column(modifier) {
        Text("${grams.roundToInt()} g", style = MaterialTheme.typography.titleLarge, maxLines = 1)
        ProgressBar(
            if (target > 0) (grams / target).toFloat() else 0f,
            Modifier.padding(top = 5.dp, bottom = 6.dp),
            color = LocalContentColor.current,
            height = 5.dp,
            trackColor = track,
        )
        Text("of $target g ${label.lowercase()}", style = MaterialTheme.typography.bodySmall, color = muted)
    }
}

/** One nutrient against its daily value. A nutrient to limit turns red once it is past 100%. */
@Composable
fun NutrientRow(nutrient: Nutrient, amount: Double, target: Double) {
    val pct = if (target > 0) amount / target else 0.0
    val over = nutrient.isLimit && pct > 1.0
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(nutrient.label, Modifier.width(112.dp), style = MaterialTheme.typography.bodyMedium)
        ProgressBar(
            pct.toFloat(),
            Modifier.weight(1f),
            color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            height = 6.dp,
        )
        Text(
            "${formatAmount(amount)} ${nutrient.unit}",
            Modifier.width(84.dp),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.End,
        )
        Text(
            "${(pct * 100).roundToInt()}%",
            Modifier.width(46.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
}

/** Shown while the AI is working: a bar being loaded, and a line about what is going on. */
@Composable
fun ThinkingIndicator(messages: List<String>, modifier: Modifier = Modifier) {
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(messages) {
        while (true) {
            delay(2800)
            index = (index + 1) % messages.size
        }
    }
    val load by rememberInfiniteTransition(label = "loading").animateFloat(
        initialValue = 0f,
        targetValue = LOADING_PLATES + 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "plates",
    )
    val colors = LocalFormaColors.current.weights
    Column(modifier.fillMaxWidth()) {
        LoadedBar(
            plates = List(LOADING_PLATES) { BarPlate(colors[LOADING_PLATES - 1 - it].fill, 1f - it * 0.13f) },
            loaded = load.toInt().coerceAtMost(LOADING_PLATES),
            modifier = Modifier.width(168.dp),
            height = 72.dp,
        )
        Spacer(Modifier.height(20.dp))
        AnimatedContent(
            targetState = messages[index % messages.size],
            transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) },
            label = "message",
        ) { message -> Text(message, style = MaterialTheme.typography.titleLarge) }
    }
}

private const val LOADING_PLATES = 5

/** Something the coach says. The same speech bubble wherever it says it. */
@Composable
fun CoachNote(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = CoachBubble,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
            }
            MarkdownText(text)
            content?.invoke(this)
        }
    }
}

/** Square at the corner the words come from. */
val CoachBubble = RoundedCornerShape(topStart = 3.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 18.dp)
val UserBubble = RoundedCornerShape(topStart = 18.dp, topEnd = 3.dp, bottomEnd = 18.dp, bottomStart = 18.dp)

@Composable
fun ErrorNotice(message: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ErrorOutline, null)
            Spacer(Modifier.width(10.dp))
            Text(
                message,
                Modifier
                    .weight(1f)
                    .padding(vertical = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel, color = LocalContentColor.current) }
            }
        }
    }
}

/** Prompt to finish setting up an AI provider, shown wherever an AI feature would otherwise fail. */
@Composable
fun ApiKeyNotice(onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    Panel(modifier) {
        Text("Your coach needs an AI provider", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "Meal estimates, sessions and chat all run on it. Pick one and add its key.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        SecondaryButton(onClick = onOpenSettings) { Text("Set up your coach") }
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A figure and what it counts. */
@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Text field for a number. Keeps its own text so half-typed values such as "72." survive, and
 * reports a value only when the text parses. Change [resetKey] to reload from [value].
 */
@Composable
fun NumberField(
    value: Double,
    onValue: (Double) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    decimal: Boolean = false,
    resetKey: Any? = Unit,
) {
    var text by remember(resetKey) {
        mutableStateOf(if (decimal) formatAmount(value) else value.roundToInt().toString())
    }
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            val cleaned = input.replace(',', '.').filter { it.isDigit() || (decimal && it == '.') }.take(7)
            text = cleaned
            cleaned.toDoubleOrNull()?.let(onValue)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier,
    )
}

/**
 * Renders the light markdown the coach is asked to use: **bold**, *italic*, `code`, bullet and
 * numbered lists, and headings (shown as bold lines).
 */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = Color.Unspecified) {
    val rendered = remember(text) { renderMarkdown(text) }
    Text(rendered, modifier = modifier, style = style, color = color)
}

private val inlinePattern = Regex("""\*\*(.+?)\*\*|(?<![*\w])\*(?!\s)(.+?)(?<!\s)\*(?![*\w])|`([^`]+)`""")

private fun renderMarkdown(source: String): AnnotatedString = buildAnnotatedString {
    val lines = source.trim().lines()
    lines.forEachIndexed { i, raw ->
        val line = raw.trimEnd()
        val trimmed = line.trimStart()
        when {
            trimmed.startsWith("#") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(trimmed.trimStart('#').trim()) }
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                append(if (line.length - trimmed.length >= 2) "    ◦ " else "  •  ")
                appendInline(trimmed.drop(2))
            }
            else -> appendInline(line)
        }
        if (i < lines.lastIndex) append('\n')
    }
}

private fun AnnotatedString.Builder.appendInline(text: String) {
    var cursor = 0
    for (match in inlinePattern.findAll(text)) {
        append(text.substring(cursor, match.range.first))
        val (bold, italic, code) = match.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
            else -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
        }
        cursor = match.range.last + 1
    }
    append(text.substring(cursor))
}
