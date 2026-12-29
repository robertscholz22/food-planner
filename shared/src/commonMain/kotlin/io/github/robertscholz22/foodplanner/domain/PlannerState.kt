package io.github.robertscholz22.foodplanner.domain

import kotlinx.datetime.LocalDate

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

    private val slots: Map<String, List<Meal>> by lazy {
        meals.values.groupBy { Meal.idOf(it.date, it.slot) }.mapValues { (_, all) ->
            // A dish beats a skip mark that the other phone set at the same time.
            all.filter { it.kind != MealKind.SKIP }.sortedWith(compareBy({ it.title.lowercase() }, { it.id })).ifEmpty { all.take(1) }
        }
    }

    /** The dishes of one meal, or its skip mark; empty while the meal is open. */
    fun dishes(date: LocalDate, slot: MealSlot): List<Meal> = slots[Meal.idOf(date, slot)].orEmpty()
}
