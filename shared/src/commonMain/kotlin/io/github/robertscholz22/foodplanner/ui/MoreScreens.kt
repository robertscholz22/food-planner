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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import io.github.robertscholz22.foodplanner.data.Outcome
import io.github.robertscholz22.foodplanner.data.share.*
import io.github.robertscholz22.foodplanner.domain.PlannerState
import kotlinx.coroutines.launch
import kotlin.time.Clock

@Composable
fun MoreScreen(state: PlannerState, nav: NavHostController) {
    val status by LocalGraph.current.family.status.collectAsState()
    Page("More") { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            @Composable
            fun entry(title: String, text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, route: String) = ListItem(
                headlineContent = { Text(title) }, supportingContent = { Text(text) }, leadingContent = { Icon(icon, null) },
                modifier = Modifier.clickable { nav.navigate(route) },
            )
            entry("Shopping times", if (state.rules.isEmpty()) "Not set yet" else "${state.rules.size} a week", Icons.Filled.Schedule, "times")
            entry("Ingredients", "${state.ingredients.values.count { !it.archived }} saved", Icons.Filled.Egg, "ingredients")
            entry("Family sync", status.error ?: if (status.membership == null) "Not connected: this plan is only on this phone" else "Connected as ${status.membership?.name}", Icons.Filled.Sync, "family")
            entry("MyHealth library", "Import ingredients and recipes", Icons.Filled.FavoriteBorder, "library")
            Hint("Product data comes from Open Food Facts (openfoodfacts.org), available under the Open Database License.")
        }
    }
}

@Suppress("DEPRECATION") // The replacement clipboard has no common way to set plain text yet.
@Composable
fun FamilyScreen(nav: NavHostController) {
    val family = LocalGraph.current.family
    val status by family.status.collectAsState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var code by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val member = status.membership
    val joinCode = member?.joinCode ?: ShareCode.decode(code)?.joinCode

    Page("Family sync", onBack = { nav.back() }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (member == null) {
                Text("Both phones share one plan through the family library you already use in MyHealth. Paste the same connection code here, on each phone.")
                OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("Connection code") }, maxLines = 3)
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Your name") }, singleLine = true)
                Button({
                    busy = true
                    error = null
                    scope.launch {
                        val r = family.join(code, name)
                        busy = false
                        // Once joined, a failed first sync shows in the status below.
                        if (r is Outcome.Err && family.status.value.membership == null) error = r.error.text()
                    }
                }, enabled = !busy && code.isNotBlank() && name.isNotBlank()) { Text(if (busy) "Connecting…" else "Connect") }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } else {
                Text("Connected as ${member.name}", style = MaterialTheme.typography.titleMedium)
                val ago = status.lastSyncMillis?.let { (Clock.System.now().toEpochMilliseconds() - it) / 60_000 }
                Text(status.error ?: when (ago) { null -> "Not synced yet"; 0L -> "Up to date"; else -> "Last synced $ago min ago" },
                    color = if (status.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                Text("While the app is open, changes from the other phone arrive within about 15 seconds.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ scope.launch { family.sync() } }, enabled = !status.syncing) { Text("Sync now") }
                    OutlinedButton({ leaving = true }) { Text("Disconnect") }
                }
            }
            if (joinCode != null) {
                HorizontalDivider()
                Text("Firebase rules", style = MaterialTheme.typography.titleMedium)
                Text("Needed once per library. In the Firebase console, open Firestore Database › Rules, replace everything with this text and publish. MyHealth's own rules are included, so it keeps working. Publishing MyHealth's text again later would switch this app's sync off.")
                OutlinedButton({ clipboard.setText(AnnotatedString(ShareRules.text(joinCode))) }) { Text("Copy rules") }
            }
        }
        if (leaving) Confirm("Disconnect this phone?", "The plan stays on this phone but no longer syncs.", "Disconnect", { leaving = false }) { scope.launch { family.leave() } }
    }
}

@Composable
fun LibraryScreen(state: PlannerState, nav: NavHostController) {
    val family = LocalGraph.current.family
    val status by family.status.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var items by remember { mutableStateOf<List<SharedItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }
    val connected = status.membership != null

    LaunchedEffect(round, connected) {
        if (!connected) return@LaunchedEffect
        error = null
        when (val r = family.libraryItems()) {
            is Outcome.Ok -> items = r.value
            is Outcome.Err -> error = r.error.text()
        }
    }
    Page("MyHealth library", onBack = { nav.back() }, snackbar = snackbar, actions = {
        if (connected) IconButton({ items = null; round++ }) { Icon(Icons.Filled.Refresh, "Refresh") }
    }) { padding ->
        val all = items
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (!connected) {
                item { Empty("Not connected", "Connect to your family library first.") { Button({ nav.navigate("family") }) { Text("Connect") } } }
            } else if (error != null) {
                item { Banner(error!!) }
            } else if (all == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
            } else {
                item { Hint("Recipes (\"meals\" in MyHealth) and ingredients your family shared from MyHealth. To send yours there, open a recipe and switch on Share with MyHealth.") }
                for ((kind, title) in listOf(MyHealthFormat.MEAL to "Recipes", MyHealthFormat.INGREDIENT to "Ingredients")) {
                    val group = all.filter { it.kind == kind && LibraryImport.status(state, it) != LibraryStatus.OURS }.sortedBy { it.name.lowercase() }
                    item { Section(title); if (group.isEmpty()) Hint("Nothing shared yet.") }
                    items(group, key = { it.shareId }) { item ->
                        val itemStatus = LibraryImport.status(state, item)
                        ListItem(
                            headlineContent = { Text(item.name) },
                            supportingContent = { Text("from ${item.authorName}") },
                            trailingContent = {
                                if (itemStatus == LibraryStatus.IMPORTED) Text("Imported") else FilledTonalButton({
                                    scope.launch {
                                        val r = family.import(item, all)
                                        snackbar.showSnackbar(if (r is Outcome.Err) r.error.text() else "${item.name} imported")
                                    }
                                }) { Text(if (itemStatus == LibraryStatus.UPDATE) "Update" else "Import") }
                            },
                        )
                    }
                }
            }
        }
    }
}
