package io.github.robertscholz22.foodplanner.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.robertscholz22.foodplanner.data.Outcome
import io.github.robertscholz22.foodplanner.data.Store
import io.github.robertscholz22.foodplanner.domain.*
import kotlinx.coroutines.launch

class DraftRow(val ingredient: Ingredient, amount: String, unit: QuantityUnit) {
    var amount by mutableStateOf(amount)
    var unit by mutableStateOf(unit)
}

/** The recipe editor's fields. [base] is what is saved over (a new recipe, or a copy of an imported one). */
class RecipeDraft(val base: Recipe, ingredients: Map<String, Ingredient>) {
    var name by mutableStateOf(base.name)
    var note by mutableStateOf(base.note.orEmpty())
    var servings by mutableStateOf(base.servings)
    var slot by mutableStateOf(base.defaultSlot)
    val rows = mutableStateListOf<DraftRow>().apply {
        base.items.forEach { item ->
            add(DraftRow(ingredients[item.ingredientId] ?: Ingredient(item.ingredientId, "Unknown ingredient"), item.quantity.pretty(), item.unit))
        }
    }
    var showErrors by mutableStateOf(false)

    fun add(ingredient: Ingredient) {
        rows.add(DraftRow(ingredient, "", ingredient.baseUnit))
    }

    /** Null while something is missing. */
    fun build(): Recipe? {
        val items = rows.map { RecipeItem(it.ingredient.id, it.amount.toAmount()?.takeIf { q -> q > 0 } ?: return null, it.unit) }
        if (name.isBlank()) return null
        return base.copy(name = name.trim(), note = note.trim().ifBlank { null }, servings = servings, defaultSlot = slot, items = items)
    }
}

@Composable
fun RecipesScreen(state: PlannerState, nav: NavHostController) {
    val graph = LocalGraph.current
    var query by rememberSaveable { mutableStateOf("") }
    val recipes = state.recipes.values.filter { !it.archived && it.name.contains(query.trim(), true) }.sortedBy { it.name.lowercase() }
    Page("Recipes", fab = {
        ExtendedFloatingActionButton(text = { Text("New recipe") }, icon = { Icon(Icons.Filled.Add, "New recipe") }, onClick = {
            graph.recipeDraft = RecipeDraft(Recipe(Store.newId(), ""), state.ingredients)
            nav.navigate("recipeEdit")
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text("Search recipes") }, leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true,
                )
                if (recipes.isEmpty()) {
                    if (query.isBlank()) Empty("No recipes yet", "Add your first one, or import recipes from MyHealth under More.")
                    else Hint("No recipe matches \"$query\".")
                }
            }
            items(recipes, key = { it.id }) { recipe ->
                ListItem(
                    headlineContent = { Text(recipe.name) },
                    supportingContent = {
                        Text(
                            listOfNotNull(
                                amountText(recipe.servings, QuantityUnit.SERVING), if (recipe.items.size == 1) "1 ingredient" else "${recipe.items.size} ingredients",
                                recipe.origin?.let { "from ${it.authorName}" }, "shared".takeIf { recipe.published != null },
                            ).joinToString(" · "),
                        )
                    },
                    modifier = Modifier.clickable { nav.navigate("recipe/${recipe.id}") },
                )
            }
        }
    }
}

@Composable
fun RecipeScreen(state: PlannerState, nav: NavHostController, id: String) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val recipe = state.recipes[id]
    var servings by rememberSaveable(recipe?.servings) { mutableStateOf(recipe?.servings ?: 1.0) }
    var deleting by remember { mutableStateOf(false) }
    val connected = graph.family.status.collectAsState().value.membership != null

    Page(recipe?.name ?: "Recipe", onBack = { nav.back() }, snackbar = snackbar, actions = {
        if (recipe != null) {
            IconButton({
                val base = if (recipe.origin == null) recipe else recipe.copy(id = Store.newId(), name = recipe.name + " (our version)", origin = null)
                graph.recipeDraft = RecipeDraft(base, state.ingredients)
                nav.navigate("recipeEdit")
            }) { Icon(Icons.Filled.Edit, "Edit") }
            IconButton({ deleting = true }) { Icon(Icons.Filled.Delete, "Delete") }
        }
    }) { padding ->
        if (recipe == null) return@Page Hint("This recipe is gone.", Modifier.padding(padding))
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                recipe.origin?.let { Banner("From ${it.authorName} in the MyHealth library. Editing makes your own copy.", warning = false) }
                Stepper("Amounts for servings", servings, { servings = it }, min = minOf(1.0, servings), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                Section("Ingredients")
                if (recipe.items.isEmpty()) Hint("None yet, so this recipe adds nothing to the shopping list.")
            }
            items(recipe.items) { item ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(state.ingredients[item.ingredientId]?.name ?: "Unknown ingredient", Modifier.weight(1f))
                    Text(amountText(item.quantity * servings / recipe.servings, item.unit), color = MaterialTheme.colorScheme.primary)
                }
            }
            recipe.note?.let { note ->
                item {
                    Section("Notes")
                    Text(note, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
            }
            if (recipe.origin == null && connected) item {
                Section("MyHealth")
                ShareSwitch(recipe, recipe.published) { message -> scope.launch { snackbar.showSnackbar(message) } }
            }
        }
        if (deleting) Confirm("Delete ${recipe.name}?", "Meals already planned with it stay.", "Delete", { deleting = false }) {
            graph.store.save(recipe.copy(archived = true))
            nav.back()
        }
    }
}

/** Puts an own recipe or ingredient into the library MyHealth reads, or takes it out. */
@Composable
fun ShareSwitch(doc: Doc, published: Published?, onError: (String) -> Unit) {
    val family = LocalGraph.current.family
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun toggle(on: Boolean) {
        busy = true
        scope.launch {
            val result = if (on) family.publish(doc) else family.unpublish(doc)
            busy = false
            if (result is Outcome.Err) onError(result.error.text())
        }
    }
    ListItem(
        headlineContent = { Text("Share with MyHealth") },
        supportingContent = { Text(if (published != null) "In the family library. Changes are published automatically." else "Puts it into the family library") },
        trailingContent = { if (busy) CircularProgressIndicator(Modifier.size(24.dp)) else Switch(published != null, onCheckedChange = null) },
        modifier = Modifier.toggleable(published != null, enabled = !busy, role = Role.Switch, onValueChange = ::toggle),
    )
}

@Composable
fun RecipeEditScreen(nav: NavHostController) {
    val graph = LocalGraph.current
    val draft = graph.recipeDraft
    if (draft == null) {
        // Only after the system restored the app into this screen.
        LaunchedEffect(Unit) { nav.popBackStack() }
        return
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    Page(if (draft.base.name.isEmpty()) "New recipe" else "Edit recipe", onBack = { nav.back() }, snackbar = snackbar, actions = {
        TextButton({
            val recipe = draft.build()
            if (recipe == null) {
                draft.showErrors = true
                scope.launch { snackbar.showSnackbar(if (draft.name.isBlank()) "Give the recipe a name." else "Every ingredient needs an amount.") }
            } else {
                graph.store.save(recipe)
                nav.back()
            }
        }) { Text("Save") }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(draft.name, { draft.name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, isError = draft.showErrors && draft.name.isBlank())
                    Stepper("Makes servings", draft.servings, { draft.servings = it }, min = minOf(1.0, draft.servings))
                    Text("Usually for", style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (slot in MealSlot.entries) FilterChip(draft.slot == slot.name, { draft.slot = if (draft.slot == slot.name) null else slot.name }, { Text(slot.label) })
                    }
                }
                Section("Ingredients")
            }
            itemsIndexed(draft.rows) { index, row ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.ingredient.name, Modifier.weight(1f))
                    NumberField("Amount", row.amount, { row.amount = it }, Modifier.width(104.dp), error = draft.showErrors && (row.amount.toAmount() ?: 0.0) <= 0.0)
                    UnitMenu(row)
                    IconButton({ draft.rows.removeAt(index) }) { Icon(Icons.Filled.Close, "Remove ${row.ingredient.name}") }
                }
            }
            item {
                OutlinedButton({ nav.navigate("pick") }, Modifier.padding(16.dp)) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text("Add ingredient") }
                OutlinedTextField(draft.note, { draft.note = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), label = { Text("Notes") }, minLines = 4)
            }
        }
    }
}

@Composable
private fun UnitMenu(row: DraftRow) {
    var open by remember { mutableStateOf(false) }
    val units = QuantityUnit.entries.filter { it != QuantityUnit.SERVING || row.ingredient.servingGrams != null || row.unit == it }
    Box {
        TextButton({ open = true }) { Text(row.unit.label); Icon(Icons.Filled.ArrowDropDown, "Unit") }
        DropdownMenu(open, { open = false }) {
            for (unit in units) DropdownMenuItem({ Text(unit.label) }, { row.unit = unit; open = false })
        }
    }
}
