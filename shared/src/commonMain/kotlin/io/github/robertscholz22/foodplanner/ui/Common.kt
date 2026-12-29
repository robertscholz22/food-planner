package io.github.robertscholz22.foodplanner.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.robertscholz22.foodplanner.AppGraph
import io.github.robertscholz22.foodplanner.domain.pretty
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.todayIn
import kotlin.time.Clock

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("no graph") }

/** Null when this phone cannot scan. The callback gets null when scanning was cancelled or failed. */
@Composable
expect fun rememberBarcodeScanner(onResult: (String?) -> Unit): (() -> Unit)?

private val Light = lightColorScheme(
    primary = Color(0xFF0B6E4F), onPrimary = Color.White, primaryContainer = Color(0xFFB8F0D6), onPrimaryContainer = Color(0xFF002115),
    secondary = Color(0xFF4C6358), secondaryContainer = Color(0xFFCEE9DB), onSecondaryContainer = Color(0xFF092017),
    tertiary = Color(0xFF8A5100), tertiaryContainer = Color(0xFFFFDDBA), onTertiaryContainer = Color(0xFF2B1700),
    background = Color(0xFFF7FBF7), surface = Color(0xFFF7FBF7), surfaceVariant = Color(0xFFDBE5DE),
    surfaceContainer = Color(0xFFEBF0EB), surfaceContainerLow = Color(0xFFF1F6F1), surfaceContainerHigh = Color(0xFFE5EBE6), surfaceContainerHighest = Color(0xFFDFE5E0),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF80D8B2), onPrimary = Color(0xFF003827), primaryContainer = Color(0xFF00513A), onPrimaryContainer = Color(0xFFB8F0D6),
    secondary = Color(0xFFB2CCBF), secondaryContainer = Color(0xFF354B41), onSecondaryContainer = Color(0xFFCEE9DB),
    tertiary = Color(0xFFFFB866), tertiaryContainer = Color(0xFF693C00), onTertiaryContainer = Color(0xFFFFDDBA),
    background = Color(0xFF0F1512), surface = Color(0xFF0F1512), surfaceVariant = Color(0xFF404944),
    surfaceContainer = Color(0xFF1B211E), surfaceContainerLow = Color(0xFF171D1A), surfaceContainerHigh = Color(0xFF262B28), surfaceContainerHighest = Color(0xFF303633),
)

@Composable
fun PlannerTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)

fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

/** Today's date, also after midnight. */
@Composable
fun rememberToday(): LocalDate = produceState(today()) {
    while (true) {
        delay(30_000)
        value = today()
    }
}.value

val WEEKDAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

fun LocalDate.weekday(): String = WEEKDAYS[dayOfWeek.isoDayNumber - 1]
fun LocalDate.short(): String = "$day ${MONTHS[month.number - 1]}"
fun LocalDate.label(today: LocalDate): String = when ((toEpochDays() - today.toEpochDays()).toInt()) {
    0 -> "Today"
    1 -> "Tomorrow"
    -1 -> "Yesterday"
    else -> "${weekday().take(3)} ${short()}"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    snackbar: SnackbarHostState? = null,
    fab: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) = Scaffold(
    topBar = {
        TopAppBar(
            title = { Text(title, maxLines = 1) },
            navigationIcon = { if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = actions,
        )
    },
    snackbarHost = { if (snackbar != null) SnackbarHost(snackbar) },
    floatingActionButton = fab,
    // The tab bar around this page already keeps clear of the bottom edge.
    contentWindowInsets = WindowInsets(0),
    content = content,
)

@Composable
fun Section(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
)

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun Empty(title: String, text: String, action: @Composable () -> Unit = {}) = Column(
    Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    action()
}

@Composable
fun Banner(text: String, warning: Boolean = true, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) = Surface(
    modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    shape = MaterialTheme.shapes.medium,
    color = if (warning) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
        action?.invoke()
    }
}

/** − value + in whole steps; a fractional value steps from where it is. */
@Composable
fun Stepper(label: String, value: Double, onChange: (Double) -> Unit, min: Double = 1.0, max: Double = 99.0, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        FilledTonalIconButton({ onChange((value - 1).coerceAtLeast(min)) }, enabled = value > min) { Icon(Icons.Filled.Remove, "Less: $label") }
        Text(value.pretty(), Modifier.widthIn(min = 48.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        FilledTonalIconButton({ onChange((value + 1).coerceAtMost(max)) }, enabled = value < max) { Icon(Icons.Filled.Add, "More: $label") }
    }

@Composable
fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, error: Boolean = false) = OutlinedTextField(
    value, onChange, modifier, label = { Text(label) }, singleLine = true, isError = error,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
)

@Composable
fun Confirm(title: String, text: String, button: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(button) } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)
