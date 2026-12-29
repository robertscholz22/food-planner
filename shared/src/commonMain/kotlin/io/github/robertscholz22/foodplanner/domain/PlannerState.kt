package io.github.robertscholz22.foodplanner.domain

/** Everything the app knows, decoded. Immutable; rebuilt on each change. */
data class PlannerState(
    val ingredients: Map<String, Ingredient> = emptyMap(),
    val recipes: Map<String, Recipe> = emptyMap(),
    val meals: Map<String, Meal> = emptyMap(),
    val rules: List<ShopRule> = emptyList(),
    val skips: Set<String> = emptySet(),
    val onces: List<ShopOnce> = emptyList(),
    val trips: Map<String, Trip> = emptyMap(),
    val listItems: Map<String, ListItem> = emptyMap(),
    val extras: List<Extra> = emptyList(),
) {
    val leftovers: Leftovers by lazy { Leftovers(meals.values) }
}
