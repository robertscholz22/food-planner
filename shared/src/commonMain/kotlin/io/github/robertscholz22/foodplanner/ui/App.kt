package io.github.robertscholz22.foodplanner.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.*
import androidx.savedstate.read
import io.github.robertscholz22.foodplanner.AppGraph
import io.github.robertscholz22.foodplanner.domain.MealSlot
import kotlinx.datetime.LocalDate

private val TABS = listOf(
    Triple("week", "Week", Icons.Filled.CalendarMonth),
    Triple("recipes", "Recipes", Icons.AutoMirrored.Filled.MenuBook),
    Triple("shopping", "Next shopping", Icons.Filled.ShoppingCart),
    Triple("more", "More", Icons.Filled.MoreHoriz),
)

@Composable
fun FoodPlannerRoot(graph: AppGraph) = CompositionLocalProvider(LocalGraph provides graph) {
    PlannerTheme {
        val owner = LocalLifecycleOwner.current
        LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { graph.family.runWhileVisible() } }
        val state by graph.store.state.collectAsState()
        val nav = rememberNavController()
        val route = nav.currentBackStackEntryAsState().value?.destination?.route
        Surface(Modifier.fillMaxSize()) {
            val planner = state
            if (planner == null) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Surface
            }
            Column(Modifier.fillMaxSize()) {
                NavHost(nav, "week", Modifier.weight(1f).then(if (route in TABS.map { it.first }) Modifier else Modifier.navigationBarsPadding())) {
                    composable("week") { WeekScreen(planner, nav) }
                    composable("recipes") { RecipesScreen(planner, nav) }
                    composable("shopping") { ShoppingScreen(planner, nav) }
                    composable("more") { MoreScreen(planner, nav) }
                    composable("meal/{id}") { entry ->
                        val id = entry.arguments!!.read { getString("id") }
                        MealScreen(planner, nav, LocalDate.parse(id.substringBefore('_')), MealSlot.valueOf(id.substringAfter('_')))
                    }
                    composable("recipe/{id}") { RecipeScreen(planner, nav, it.arguments!!.read { getString("id") }) }
                    composable("recipeEdit") { RecipeEditScreen(nav) }
                    composable("pick") { PickIngredientScreen(planner, nav) }
                    composable("ingredients") { IngredientsScreen(planner, nav) }
                    composable("ingredient/{id}") { IngredientScreen(planner, nav, it.arguments!!.read { getString("id") }) }
                    composable("times") { ShopTimesScreen(planner, nav) }
                    composable("family") { FamilyScreen(nav) }
                    composable("library") { LibraryScreen(planner, nav) }
                }
                if (route in TABS.map { it.first }) NavigationBar {
                    for ((target, label, icon) in TABS) NavigationBarItem(
                        selected = route == target,
                        onClick = { nav.tab(target) },
                        icon = { Icon(icon, null) },
                        label = { Text(label, textAlign = TextAlign.Center) },
                    )
                }
            }
        }
    }
}

fun NavHostController.tab(route: String) = navigate(route) {
    popUpTo("week") { saveState = true }
    launchSingleTop = true
    restoreState = true
}

/** Ignores the second tap of a double tap, which would leave one screen too many. */
fun NavHostController.back() {
    if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) popBackStack()
}
