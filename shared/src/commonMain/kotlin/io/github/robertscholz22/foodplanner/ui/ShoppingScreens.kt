package io.github.robertscholz22.foodplanner.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.robertscholz22.foodplanner.data.DocCodec
import io.github.robertscholz22.foodplanner.data.Store
import io.github.robertscholz22.foodplanner.domain.*
import io.github.robertscholz22.foodplanner.domain.ListItem as ShopItem
import androidx.compose.material3.ListItem as Row3
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

@Composable
fun ShoppingScreen(state: PlannerState, nav: NavHostController) {
    val store = LocalGraph.current.store
    val today = rememberToday()
    val next = Shopping.next(state, today)
    val all = remember(state, today) { Shopping.times(state, today - DatePeriod(days = 14), today + DatePeriod(days = 28)) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val shop = all.firstOrNull { it.key == chosen } ?: next
    var editing by remember { mutableStateOf<ShopItem?>(null) }

    if (shop == null) return Page("Next shopping") { padding ->
        Column(Modifier.padding(padding)) {
            Empty("When do you go shopping?", "Set your shopping times, and the list will cover every meal until the following one.") {
                Button({ nav.navigate("times") }) { Text("Set shopping times") }
            }
        }
    }

    val index = all.indexOfFirst { it.key == shop.key }
    val isNext = shop.key == next?.key
    val window = remember(state, shop) { Shopping.window(state, shop) }
    val open = remember(state, window) { Shopping.openSlots(state, window) }
    val needs = remember(state, window) { Shopping.needs(state, window) }
    val trip = state.trips[shop.key]
    val compiled = trip?.compiled == true
    val done = trip?.done == true
    val lines = Shopping.itemsOf(state, shop.key).filter { it.needed > EPS || it.bought > EPS }.sortedBy { it.name.lowercase() }
    val (toBuy, settled) = lines.partition { it.remaining > EPS }
    val extras = state.extras.filter { it.tickedTripId == shop.key || (it.tickedTripId == null && isNext) }
    val outdated = compiled && !done && Shopping.outdated(state, shop.key, needs)

    fun compile() = store.change(
        (Shopping.compile(state, shop.key, needs) + Trip(shop.key, compiled = true)).map(DocCodec::put),
    )

    Page(if (isNext) "Next shopping" else "Shopping", actions = {
        IconButton({ chosen = all.getOrNull(index - 1)?.key }, enabled = index > 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Earlier shopping") }
        IconButton({ chosen = all.getOrNull(index + 1)?.key }, enabled = index in 0 until all.lastIndex) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Later shopping") }
        IconButton({ nav.navigate("times") }) { Icon(Icons.Filled.Schedule, "Shopping times") }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "head") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("${shop.date.label(today)}, ${shop.label}", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "${window.slots.size} meals" + (window.end?.let { " until ${it.date.label(today)}, ${it.label}" } ?: ", one week"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!isNext) TextButton({ chosen = null }, contentPadding = PaddingValues(0.dp)) { Text("Go to next shopping") }
                }
            }
            if (!done && open.isNotEmpty()) {
                item(key = "open") {
                    Section(if (open.size == 1) "1 meal still open" else "${open.size} meals still open")
                    Hint(if (compiled) "Fill or skip them, then update the list." else "Fill or skip them, then the list can be compiled.")
                }
                items(open, key = { (d, s) -> Meal.idOf(d, s) }) { (date, slot) ->
                    Row3(
                        headlineContent = { Text("${slot.label}, ${date.label(today)}") },
                        trailingContent = { TextButton({ store.save(Meal(date, slot, MealKind.SKIP)) }) { Text("Skip") } },
                        modifier = Modifier.clickable { nav.navigate("meal/${Meal.idOf(date, slot)}") },
                    )
                }
            }
            if (!done) item(key = "compile") {
                if (!compiled) Button(::compile, Modifier.fillMaxWidth().padding(16.dp), enabled = open.isEmpty()) { Text("Compile shopping list") }
                else if (outdated) Banner("The meal plan changed since this list was made.") { TextButton(::compile, enabled = open.isEmpty()) { Text("Update list") } }
            }
            if (compiled) {
                item(key = "buy") {
                    Section("To buy")
                    if (toBuy.isEmpty()) Hint(if (lines.isEmpty()) "These meals need no ingredients." else "Everything is in stock or bought.")
                }
                items(toBuy, key = { it.id }) { ItemRow(it, store) { editing = it } }
            }
            item(key = "extra") {
                Section("Extras")
                if (isNext) AddExtra(store)
            }
            items(extras, key = { it.id }) { extra ->
                val ticked = extra.tickedTripId != null
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(ticked, { store.save(extra.copy(tickedTripId = if (it) shop.key else null)) })
                    Text(extra.name, Modifier.weight(1f), textDecoration = if (ticked) TextDecoration.LineThrough else null)
                    IconButton({ store.delete(extra) }) { Icon(Icons.Filled.Close, "Remove ${extra.name}") }
                }
            }
            if (settled.isNotEmpty()) {
                item(key = "settled") { Section("In stock or bought") }
                items(settled, key = { it.id }) { ItemRow(it, store) { editing = it } }
            }
            if (compiled) item(key = "finish") {
                if (done) OutlinedButton({ store.save(Trip(shop.key, compiled = true)) }, Modifier.padding(16.dp)) { Text("Reopen this shopping") }
                else if (isNext) FilledTonalButton({ store.save(Trip(shop.key, compiled = true, done = true)); chosen = null }, Modifier.fillMaxWidth().padding(16.dp)) { Text("Finish shopping") }
            }
        }
    }
    editing?.let { StockDialog(it, store) { editing = null } }
}

@Composable
private fun ItemRow(item: ShopItem, store: Store, onStock: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
) {
    val stocked = item.toBuy < EPS
    Checkbox(
        item.ticked || stocked,
        { on -> store.edit { update(item) { it.copy(bought = if (on) it.toBuy else 0.0) } } },
        enabled = !stocked || item.bought > EPS,
    )
    Column(Modifier.weight(1f)) {
        Text(item.name, textDecoration = if (item.ticked || stocked) TextDecoration.LineThrough else null)
        Text(
            when {
                stocked && item.needed < EPS -> "no longer needed"
                stocked -> "needs ${amountText(item.needed, item.unit)}, all in stock"
                item.ticked -> "bought ${amountText(item.bought, item.unit)}"
                item.bought > EPS -> "buy ${amountText(item.remaining, item.unit)} more"
                item.have > EPS -> "buy ${amountText(item.toBuy, item.unit)} of ${amountText(item.needed, item.unit)}"
                else -> "buy ${amountText(item.toBuy, item.unit)}"
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    AssistChip(onStock, { Text(if (item.have > EPS) "Have ${amountText(item.have, item.unit)}" else "In stock?") })
}

@Composable
private fun StockDialog(item: ShopItem, store: Store, onClose: () -> Unit) {
    var text by remember { mutableStateOf(if (item.have > EPS) item.have.pretty() else "") }
    val amount = if (text.isBlank()) 0.0 else text.toAmount()
    fun set(have: Double) {
        store.edit { update(item) { it.copy(have = have) } }
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(item.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The meals need ${amountText(item.needed, item.unit)}.")
                NumberField("In stock (${item.unit.label})", text, { text = it }, Modifier.fillMaxWidth(), error = amount == null)
                TextButton({ set(item.needed) }, contentPadding = PaddingValues(0.dp)) { Text("We have enough") }
            }
        },
        confirmButton = { TextButton({ amount?.let(::set) }, enabled = amount != null) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
private fun AddExtra(store: Store) {
    var text by rememberSaveable { mutableStateOf("") }
    fun add() {
        if (text.isBlank()) return
        store.save(Extra(Store.newId(), text.trim()))
        text = ""
    }
    OutlinedTextField(
        text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        placeholder = { Text("Add something else, e.g. dish soap") }, singleLine = true,
        trailingIcon = { IconButton(::add, enabled = text.isNotBlank()) { Icon(Icons.Filled.Add, "Add to list") } },
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add() }),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
    )
}

@Composable
fun ShopTimesScreen(state: PlannerState, nav: NavHostController) {
    val store = LocalGraph.current.store
    val today = rememberToday()
    var addWeekly by remember { mutableStateOf(false) }
    var addOnce by remember { mutableStateOf(false) }
    val rules = state.rules.sortedWith(compareBy({ it.weekday }, { it.slot }, { it.after }))
    val days = List(14) { today + DatePeriod(days = it) }
    // Skipped dates stay visible, so that they can be brought back.
    val coming = days.flatMap { d ->
        rules.filter { it.weekday == d.dayOfWeek.ordinal + 1 }.map { ShopTime(d, it.after, it.slot, ruleId = it.id) } +
            state.onces.filter { it.date == d }.map { ShopTime(d, it.after, it.slot, onceId = it.id) }
    }.sortedBy { it.order }

    Page("Shopping times", onBack = { nav.back() }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Section("Every week"); if (rules.isEmpty()) Hint("No weekly shopping yet.") }
            items(rules, key = { it.id }) { rule ->
                Row3(
                    headlineContent = { Text("${WEEKDAYS[rule.weekday - 1]}, ${shopLabel(rule.after, rule.slot)}") },
                    trailingContent = { IconButton({ store.delete(rule) }) { Icon(Icons.Filled.Delete, "Delete") } },
                )
            }
            item { OutlinedButton({ addWeekly = true }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text("Add weekly time") } }
            item { Section("Next two weeks"); Hint("Changes here only affect that one day.") }
            items(coming, key = { it.key + it.ruleId + it.onceId }) { time ->
                val skip = time.ruleId?.let { ShopSkip(it, time.date) }
                val skipped = skip != null && skip.id in state.skips
                Row3(
                    headlineContent = { Text("${time.date.label(today)}, ${time.label}") },
                    supportingContent = if (skipped) ({ Text("Not this time") }) else if (time.onceId != null) ({ Text("Only this once") }) else null,
                    trailingContent = {
                        if (skip != null) Switch(!skipped, { on -> if (on) store.delete(skip) else store.save(skip) })
                        else IconButton({ state.onces.firstOrNull { it.id == time.onceId }?.let { store.delete(it) } }) { Icon(Icons.Filled.Delete, "Delete") }
                    },
                )
            }
            item { OutlinedButton({ addOnce = true }, Modifier.padding(16.dp)) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text("Add one-off time") } }
        }
    }
    if (addWeekly) TimeDialog("Weekly shopping", WEEKDAYS, { addWeekly = false }) { day, after, slot ->
        if (state.rules.none { it.weekday == day + 1 && it.after == after && it.slot == slot }) store.save(ShopRule(Store.newId(), day + 1, after, slot))
    }
    if (addOnce) TimeDialog("One-off shopping", days.map { it.label(today) }, { addOnce = false }) { day, after, slot ->
        store.save(ShopOnce(Store.newId(), days[day], after, slot))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimeDialog(title: String, days: List<String>, onClose: () -> Unit, onAdd: (Int, Boolean, MealSlot) -> Unit) {
    var day by remember { mutableStateOf(0) }
    var after by remember { mutableStateOf(false) }
    var slot by remember { mutableStateOf(MealSlot.LUNCH) }
    var menu by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton({ menu = true }, Modifier.fillMaxWidth()) { Text(days[day]); Icon(Icons.Filled.ArrowDropDown, "Choose day") }
                    DropdownMenu(menu, { menu = false }) { days.forEachIndexed { i, d -> DropdownMenuItem({ Text(d) }, { day = i; menu = false }) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!after, { after = false }, { Text("Before") })
                    FilterChip(after, { after = true }, { Text("After") })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in MealSlot.entries) FilterChip(slot == s, { slot = s }, { Text(s.label) })
                }
            }
        },
        confirmButton = { TextButton({ onAdd(day, after, slot); onClose() }) { Text("Add") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
