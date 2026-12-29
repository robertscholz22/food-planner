package io.github.robertscholz22.foodplanner.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.robertscholz22.foodplanner.data.AppError
import io.github.robertscholz22.foodplanner.data.Outcome
import io.github.robertscholz22.foodplanner.data.Store
import io.github.robertscholz22.foodplanner.data.share.MyHealthFormat
import io.github.robertscholz22.foodplanner.domain.*
import kotlinx.coroutines.launch

private fun subtitle(i: Ingredient): String = listOfNotNull(
    i.brand, i.kcal?.let { "${it.pretty()} kcal per ${i.basis.label}" } ?: "no nutrition facts", i.origin?.let { "from ${it.authorName}" },
).joinToString(" · ")

@Composable
fun IngredientsScreen(state: PlannerState, nav: NavHostController) = IngredientSearch(
    state, nav, "Ingredients", onPick = { nav.navigate("ingredient/${it.id}") },
)

/** Adds the chosen ingredient to the recipe being edited. */
@Composable
fun PickIngredientScreen(state: PlannerState, nav: NavHostController) {
    val graph = LocalGraph.current
    IngredientSearch(state, nav, "Add ingredient", onPick = {
        graph.recipeDraft?.add(it)
        nav.popBackStack("recipeEdit", inclusive = false)
    })
}

@Composable
private fun IngredientSearch(state: PlannerState, nav: NavHostController, title: String, onPick: (Ingredient) -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }
    var online by remember { mutableStateOf<List<Ingredient>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val own = state.ingredients.values.filter { i -> !i.archived && (i.name.contains(query.trim(), true) || i.brand?.contains(query.trim(), true) == true || i.barcode == query.trim()) }
        .sortedBy { it.name.lowercase() }

    fun create(from: Ingredient) {
        graph.ingredientDraft = from
        nav.navigate("ingredient/new")
    }

    fun lookUp(code: String) {
        state.ingredients.values.firstOrNull { it.barcode == code && !it.archived }?.let { return onPick(it) }
        busy = true
        scope.launch {
            when (val r = graph.off.byBarcode(code)) {
                is Outcome.Ok -> create(r.value)
                is Outcome.Err ->
                    if ((r.error as? AppError.Network)?.code == 404) create(Ingredient("", "", barcode = code)) else snackbar.showSnackbar(r.error.text())
            }
            busy = false
        }
    }

    fun searchOnline() {
        busy = true
        scope.launch {
            when (val r = graph.off.search(query)) {
                is Outcome.Ok -> online = r.value
                is Outcome.Err -> snackbar.showSnackbar(r.error.text())
            }
            busy = false
        }
    }

    val scan = rememberBarcodeScanner(onError = { scope.launch { snackbar.showSnackbar(it) } }) { lookUp(it) }
    val isBarcode = query.trim().let { it.length in 8..14 && it.all(Char::isDigit) }

    Page(title, onBack = { nav.back() }, snackbar = snackbar, actions = {
        if (scan != null) IconButton(scan) { Icon(Icons.Filled.QrCodeScanner, "Scan barcode") }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                OutlinedTextField(
                    query, { query = it; online = null }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text("Name or barcode number") }, leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true,
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            items(own, key = { it.id }) { i ->
                ListItem(headlineContent = { Text(i.name) }, supportingContent = { Text(subtitle(i)) }, modifier = Modifier.clickable { onPick(i) })
            }
            item {
                if (query.isBlank()) {
                    if (own.isEmpty()) Hint("Type a name to create an ingredient or look it up in Open Food Facts.")
                } else if (isBarcode) {
                    ListItem(headlineContent = { Text("Look up barcode ${query.trim()}") }, leadingContent = { Icon(Icons.Filled.QrCodeScanner, null) },
                        modifier = Modifier.clickable(enabled = !busy) { lookUp(query.trim()) })
                } else {
                    ListItem(headlineContent = { Text("Create \"${query.trim()}\"") }, leadingContent = { Icon(Icons.Filled.Add, null) },
                        modifier = Modifier.clickable { create(Ingredient("", query.trim())) })
                    if (online == null) ListItem(headlineContent = { Text("Search Open Food Facts") }, leadingContent = { Icon(Icons.Filled.Public, null) },
                        modifier = Modifier.clickable(enabled = !busy) { searchOnline() })
                }
            }
            online?.let { found ->
                item { Section("Open Food Facts"); if (found.isEmpty()) Hint("Nothing found.") }
                items(found) { i ->
                    ListItem(headlineContent = { Text(i.name) }, supportingContent = { Text(subtitle(i)) }, modifier = Modifier.clickable { create(i) })
                }
            }
        }
    }
}

@Composable
fun IngredientScreen(state: PlannerState, nav: NavHostController, id: String) {
    val graph = LocalGraph.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val isNew = id == "new"
    val stored = state.ingredients[id]
    val start = remember { if (isNew) graph.ingredientDraft ?: Ingredient("", "") else stored }
    if (start == null) return Page("Ingredient", onBack = { nav.back() }) { Hint("This ingredient is gone.", Modifier.padding(it)) }
    val readOnly = start.origin != null
    val connected = graph.family.status.collectAsState().value.membership != null

    var name by rememberSaveable { mutableStateOf(start.name) }
    var brand by rememberSaveable { mutableStateOf(start.brand.orEmpty()) }
    var basis by rememberSaveable { mutableStateOf(start.basis) }
    fun text(value: Double?) = value?.pretty().orEmpty()
    var piece by rememberSaveable { mutableStateOf(text(start.pieceGrams)) }
    var serving by rememberSaveable { mutableStateOf(text(start.servingGrams)) }
    var kcal by rememberSaveable { mutableStateOf(text(start.kcal)) }
    var protein by rememberSaveable { mutableStateOf(text(start.proteinG)) }
    var carbs by rememberSaveable { mutableStateOf(text(start.carbsG)) }
    var fat by rememberSaveable { mutableStateOf(text(start.fatG)) }
    var deleting by remember { mutableStateOf(false) }

    fun save() {
        val texts = listOf(piece, serving, kcal, protein, carbs, fat)
        val error = when {
            name.isBlank() -> "Give the ingredient a name."
            texts.any { it.isNotBlank() && it.toAmount() == null } -> "One of the numbers can't be read."
            else -> null
        }
        if (error != null) {
            scope.launch { snackbar.showSnackbar(error) }
            return
        }
        // A copy of an imported ingredient, or an update of what is stored now (the share mark may have changed meanwhile).
        val base = if (isNew) start.copy(id = Store.newId()) else (stored ?: start)
        val saved = base.copy(
            name = name.trim(), brand = brand.trim().ifBlank { null }, basis = basis,
            pieceGrams = piece.toAmount()?.takeIf { it > 0 }, servingGrams = serving.toAmount()?.takeIf { it > 0 },
            kcal = kcal.toAmount(), proteinG = protein.toAmount(), carbsG = carbs.toAmount(), fatG = fat.toAmount(),
        )
        graph.store.save(saved)
        graph.ingredientDraft = null
        // From "Add ingredient": straight back into the recipe.
        val picking = isNew && nav.previousBackStackEntry?.destination?.route == "pick"
        if (picking) {
            graph.recipeDraft?.add(saved)
            nav.popBackStack("recipeEdit", inclusive = false)
        } else {
            nav.back()
        }
    }

    Page(if (isNew) "New ingredient" else "Ingredient", onBack = { nav.back() }, snackbar = snackbar, actions = {
        if (!isNew) IconButton({ deleting = true }) { Icon(Icons.Filled.Delete, "Delete") }
        if (readOnly) TextButton({
            graph.ingredientDraft = start.copy(origin = null, barcode = null)
            nav.navigate("ingredient/new")
        }) { Text("Copy") } else TextButton(::save) { Text("Save") }
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (readOnly) Text("From ${start.origin?.authorName} in the MyHealth library. Copy it to change it.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, readOnly = readOnly)
            OutlinedTextField(brand, { brand = it }, Modifier.fillMaxWidth(), label = { Text("Brand") }, singleLine = true, readOnly = readOnly)
            start.barcode?.let { Text("Barcode $it", style = MaterialTheme.typography.bodySmall) }
            Text("Measured per")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (b in MeasureBasis.entries) FilterChip(basis == b, { basis = b }, { Text(b.label) }, enabled = !readOnly || basis == b)
            }
            val unit = if (basis == MeasureBasis.PER_100ML) "ml" else "g"
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("1 piece in $unit", piece, { if (!readOnly) piece = it }, Modifier.weight(1f))
                NumberField("1 serving in $unit", serving, { if (!readOnly) serving = it }, Modifier.weight(1f))
            }
            Text("Nutrition per ${basis.label} (optional; MyHealth needs it)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("kcal", kcal, { if (!readOnly) kcal = it }, Modifier.weight(1f))
                NumberField("Protein g", protein, { if (!readOnly) protein = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Carbs g", carbs, { if (!readOnly) carbs = it }, Modifier.weight(1f))
                NumberField("Fat g", fat, { if (!readOnly) fat = it }, Modifier.weight(1f))
            }
            if (!isNew && !readOnly && connected && stored != null) {
                HorizontalDivider()
                if (stored.published == null && MyHealthFormat.missing(stored).isNotEmpty()) {
                    Text("To share it with MyHealth, add and save: ${MyHealthFormat.missing(stored).joinToString()}.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    ShareSwitch(stored, stored.published) { scope.launch { snackbar.showSnackbar(it) } }
                }
            }
        }
        if (deleting && stored != null) {
            val users = state.recipes.values.filter { r -> !r.archived && r.items.any { it.ingredientId == id } }
            if (users.isNotEmpty()) AlertDialog(
                { deleting = false }, { TextButton({ deleting = false }) { Text("OK") } },
                title = { Text("Still in use") }, text = { Text("Remove it from these recipes first: ${users.joinToString { it.name }}.") },
            ) else Confirm("Delete ${stored.name}?", "No recipe uses it.", "Delete", { deleting = false }) {
                graph.store.save(stored.copy(archived = true))
                nav.back()
            }
        }
    }
}
