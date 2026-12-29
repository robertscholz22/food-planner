package io.github.robertscholz22.foodplanner.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.robertscholz22.foodplanner.data.Store
import io.github.robertscholz22.foodplanner.domain.*
import kotlinx.datetime.LocalDate

/** Servings eaten unless the household says otherwise: the two of us. */
private const val HOUSEHOLD = 2.0

/** Choices are saved as they are made. */
@Composable
fun MealScreen(state: PlannerState, nav: NavHostController, date: LocalDate, slot: MealSlot) {
    val store = LocalGraph.current.store
    val today = rememberToday()
    val id = Meal.idOf(date, slot)
    val meal = state.meals[id]
    var query by rememberSaveable { mutableStateOf("") }
    val options = state.leftovers.optionsFor(id, mealOrder(date, slot))
    val recipes = state.recipes.values.filter { !it.archived && it.name.contains(query.trim(), ignoreCase = true) }
        .sortedWith(compareBy({ it.defaultSlot != slot.name }, { it.name.lowercase() }))

    Page("${slot.label}, ${date.label(today)}", onBack = { nav.back() }, actions = {
        if (meal != null) TextButton({ nav.back() }) { Text("Done") }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (meal != null) item(key = "current") { Current(state, meal, store, nav) }

            if (options.isNotEmpty() && meal?.kind != MealKind.LEFTOVERS) {
                item { Section("Leftovers") }
                items(options, key = { "left-" + it.source.id }) { option ->
                    ListItem(
                        headlineContent = { Text(mealTitle(state, option.source)) },
                        supportingContent = { Text("${option.available.pretty()} left over · cooked ${option.source.date.label(today)}") },
                        modifier = Modifier.clickable {
                            store.save(
                                Meal(date, slot, MealKind.LEFTOVERS, mealTitle(state, option.source), cookId = option.source.cookId, eat = minOf(HOUSEHOLD, option.available)),
                            )
                        },
                    )
                }
            }
            if (meal?.kind != MealKind.SKIP) item {
                Section("Not at home")
                ListItem(
                    headlineContent = { Text("Eating out / skip") },
                    supportingContent = { Text("Nothing to cook or buy") },
                    modifier = Modifier.clickable { store.save(Meal(date, slot, MealKind.SKIP)); nav.back() },
                )
            }
            item {
                Section(if (meal == null) "Recipes" else "Change to another recipe")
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
                        store.save(
                            Meal(
                                date, slot, MealKind.RECIPE, recipe.name, recipe.id, cookId = Store.newId(),
                                cook = recipe.servings, eat = minOf(HOUSEHOLD, recipe.servings),
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun Current(state: PlannerState, meal: Meal, store: Store, nav: NavHostController) = Card(Modifier.fillMaxWidth().padding(16.dp)) {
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
        OutlinedButton({ store.delete(meal) }) { Text("Clear this meal") }
    }
}
