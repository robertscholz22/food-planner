package io.github.robertscholz22.foodplanner.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.robertscholz22.foodplanner.domain.*
import kotlinx.datetime.*

private fun mondayOf(date: LocalDate) = date - DatePeriod(days = date.dayOfWeek.isoDayNumber - 1)

@Composable
fun WeekScreen(state: PlannerState, nav: NavHostController) {
    val today = rememberToday()
    var offset by rememberSaveable { mutableStateOf(0) }
    val monday = mondayOf(today) + DatePeriod(days = 7 * offset)
    val days = List(7) { monday + DatePeriod(days = it) }
    val list = rememberLazyListState(if (offset == 0) today.dayOfWeek.isoDayNumber - 1 else 0)
    LaunchedEffect(monday) { if (offset == 0) list.scrollToItem(today.dayOfWeek.isoDayNumber - 1) else list.scrollToItem(0) }
    val shops = remember(state, monday) { Shopping.times(state, days.first(), days.last()) }

    Page(
        title = when (offset) { 0 -> "This week"; 1 -> "Next week"; -1 -> "Last week"; else -> "${days.first().short()} – ${days.last().short()}" },
        actions = {
            if (offset != 0) TextButton({ offset = 0 }) { Text("Today") }
            IconButton({ offset-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous week") }
            IconButton({ offset++ }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Following week") }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), list, PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(days, key = { it.toString() }) { date ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (date == today) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    ),
                ) {
                    Text(
                        "${date.weekday()}, ${date.short()}" + if (date == today) " · Today" else "",
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    )
                    for (slot in MealSlot.entries) {
                        shops.filter { it.date == date && it.slot == slot && !it.after }.forEach { ShopMarker(it, nav) }
                        state.dishes(date, slot).ifEmpty { listOf(null) }.forEachIndexed { i, dish ->
                            MealRow(state, if (i == 0) slot.label else "", dish) { nav.navigate("meal/${Meal.idOf(date, slot)}") }
                        }
                        shops.filter { it.date == date && it.slot == slot && it.after }.forEach { ShopMarker(it, nav) }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun ShopMarker(shop: ShopTime, nav: NavHostController) = Row(
    Modifier.fillMaxWidth().clickable { nav.tab("shopping") }.padding(horizontal = 16.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Icon(Icons.Filled.ShoppingCart, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
    Text("Shopping ${shop.label}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
}

@Composable
private fun MealRow(state: PlannerState, label: String, meal: Meal?, onClick: () -> Unit) {
    val problem = meal?.let { state.leftovers.problems[it.id] }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(84.dp * LocalDensity.current.fontScale), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(
                mealTitle(state, meal), maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (meal == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            val sub = when {
                problem != null -> problem
                meal?.kind == MealKind.RECIPE -> {
                    val free = state.leftovers.free(meal)
                    "for ${meal.eat.pretty()}" + if (free > EPS) " · ${free.pretty()} left over" else ""
                }
                meal?.kind == MealKind.LEFTOVERS -> "for ${meal.eat.pretty()}"
                else -> null
            }
            if (sub != null) Text(
                sub, style = MaterialTheme.typography.bodySmall,
                color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun mealTitle(state: PlannerState, meal: Meal?): String = when (meal?.kind) {
    null -> "Choose a meal"
    MealKind.SKIP -> "Eating out / skipped"
    MealKind.RECIPE -> state.recipes[meal.recipeId]?.name ?: meal.title
    MealKind.LEFTOVERS -> "Leftovers: " + (state.leftovers.source(meal.cookId)?.let { mealTitle(state, it) } ?: meal.title)
}
