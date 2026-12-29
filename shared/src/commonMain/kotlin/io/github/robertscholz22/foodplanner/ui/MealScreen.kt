package io.github.robertscholz22.foodplanner.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.robertscholz22.foodplanner.data.DocCodec
import io.github.robertscholz22.foodplanner.data.Store
import io.github.robertscholz22.foodplanner.domain.*
import kotlinx.datetime.LocalDate

/** Servings eaten unless the household says otherwise: the two of us. */
private const val HOUSEHOLD = 2.0

/** What the recipe list is open for: a further dish, or another dish in place of the one with this id. */
private const val ADD = "add"

/** Choices are saved as they are made. */
@Composable
fun MealScreen(state: PlannerState, nav: NavHostController, date: LocalDate, slot: MealSlot) {
    val store = LocalGraph.current.store
    val today = rememberToday()
    val planned = state.dishes(date, slot)
    val dishes = planned.filter { it.kind != MealKind.SKIP }
    val skipped = dishes.isEmpty() && planned.isNotEmpty()
    var query by rememberSaveable { mutableStateOf("") }
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    val replaced = dishes.firstOrNull { it.id == choosing }
    val open = dishes.isEmpty() || choosing == ADD || replaced != null
    val options = state.leftovers.optionsFor(replaced?.id.orEmpty(), mealOrder(date, slot))
    val recipes = state.recipes.values.filter { !it.archived && it.name.contains(query.trim(), ignoreCase = true) }
        .sortedWith(compareBy({ it.defaultSlot != slot.name }, { it.name.lowercase() }))
    // Whoever has no dish yet; a further dish is for one of us.
    val eaters = replaced?.eat ?: (HOUSEHOLD - dishes.sumOf { it.eat }).coerceAtLeast(1.0)

    // The recipe list opens below the dishes, possibly off screen.
    val list = rememberLazyListState()
    LaunchedEffect(choosing) { if (choosing != null && dishes.isNotEmpty()) list.animateScrollToItem(planned.size) }

    fun choose(dish: Meal) {
        val gone = state.meals.values.filter { it.date == date && it.slot == slot && (it.kind == MealKind.SKIP || it.id == replaced?.id) }
        store.change(gone.map(DocCodec::delete) + DocCodec.put(dish))
        choosing = null
        query = ""
    }

    Page("${slot.label}, ${date.label(today)}", onBack = { nav.back() }, actions = {
        if (planned.isNotEmpty()) TextButton({ nav.back() }) { Text("Done") }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            items(planned, key = { "dish-" + it.id }) { dish -> Current(state, dish, store, nav) { choosing = dish.id } }
            if (!open) {
                item(key = "add") {
                    OutlinedButton({ choosing = ADD }, Modifier.padding(horizontal = 16.dp)) {
                        Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text("Add another dish")
                    }
                }
                return@LazyColumn
            }
            if (dishes.isNotEmpty()) item(key = "choosing") {
                Banner(if (replaced != null) "Choose what replaces ${mealTitle(state, replaced)}." else "Choose another dish for this meal.", warning = false) {
                    TextButton({ choosing = null }) { Text("Cancel") }
                }
            }

            if (options.isNotEmpty()) {
                item { Section("Leftovers") }
                items(options, key = { "left-" + it.source.id }) { option ->
                    ListItem(
                        headlineContent = { Text(mealTitle(state, option.source)) },
                        supportingContent = { Text("${option.available.pretty()} left over · cooked ${option.source.date.label(today)}") },
                        modifier = Modifier.clickable {
                            choose(
                                Meal(
                                    date, slot, MealKind.LEFTOVERS, mealTitle(state, option.source), cookId = option.source.cookId,
                                    eat = minOf(eaters, option.available), dish = Store.newId(),
                                ),
                            )
                        },
                    )
                }
            }
            if (dishes.isEmpty() && !skipped) item {
                Section("Not at home")
                ListItem(
                    headlineContent = { Text("Eating out / skip") },
                    supportingContent = { Text("Nothing to cook or buy") },
                    modifier = Modifier.clickable { store.save(Meal(date, slot, MealKind.SKIP)); nav.back() },
                )
            }
            item {
                Section("Recipes")
                if (state.recipes.values.any { !it.archived }) OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text("Search recipes") }, leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true,
                )
                if (recipes.isEmpty()) Hint(if (query.isBlank()) "No recipes yet. Add them in the Recipes tab." else "No recipe matches \"$query\".")
            }
            items(recipes, key = { "recipe-" + it.id }) { recipe ->
                ListItem(
                    headlineContent = { Text(recipe.name) },
                    supportingContent = { Text("Makes ${amountText(recipe.servings, QuantityUnit.SERVING)}") },
                    modifier = Modifier.clickable {
                        choose(
                            Meal(
                                date, slot, MealKind.RECIPE, recipe.name, recipe.id, cookId = Store.newId(),
                                cook = recipe.servings, eat = minOf(eaters, recipe.servings), dish = Store.newId(),
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun Current(state: PlannerState, meal: Meal, store: Store, nav: NavHostController, onChange: () -> Unit) =
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(mealTitle(state, meal), style = MaterialTheme.typography.titleLarge)
        state.leftovers.problems[meal.id]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when (meal.kind) {
            MealKind.RECIPE -> {
                Stepper("Servings to cook", meal.cook, { cook -> store.save(meal.copy(cook = cook, eat = minOf(meal.eat, cook), discarded = 0.0)) }, min = minOf(1.0, meal.cook))
                Stepper("Servings eaten", meal.eat, { store.save(meal.copy(eat = it, discarded = 0.0)) }, min = minOf(1.0, meal.eat), max = meal.cook)
                val free = state.leftovers.free(meal)
                val planned = state.leftovers.eatersOf(meal)
                val text = when {
                    planned.isNotEmpty() && free > EPS -> "${free.pretty()} still left over; the rest is planned."
                    planned.isNotEmpty() -> "All leftovers are planned."
                    free > EPS -> "${free.pretty()} left over for a later meal."
                    else -> "No leftovers."
                }
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row {
                    if (state.recipes[meal.recipeId] != null) TextButton({ nav.navigate("recipe/${meal.recipeId}") }) { Text("Open recipe") }
                    if (free > EPS) TextButton({ store.save(meal.copy(discarded = meal.discarded + free)) }) { Text("Drop leftovers") }
                    if (meal.discarded > EPS) TextButton({ store.save(meal.copy(discarded = 0.0)) }) { Text("Keep leftovers") }
                }
            }
            MealKind.LEFTOVERS -> {
                val source = state.leftovers.source(meal.cookId)
                val max = maxOf(meal.eat, source?.let { state.leftovers.free(it, except = meal.id) } ?: 0.0)
                Stepper("Servings eaten", meal.eat, { store.save(meal.copy(eat = it)) }, min = minOf(1.0, meal.eat), max = max)
            }
            MealKind.SKIP -> Text("Nothing to cook or buy.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (meal.kind != MealKind.SKIP) OutlinedButton(onChange) { Text("Change") }
            OutlinedButton({ store.delete(meal) }) { Text(if (meal.kind == MealKind.SKIP) "Clear" else "Remove") }
        }
    }
}
