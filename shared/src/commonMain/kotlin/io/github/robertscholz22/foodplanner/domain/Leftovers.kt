package io.github.robertscholz22.foodplanner.domain

/** Servings of [source] still free for a later meal. */
data class LeftoverOption(val source: Meal, val available: Double)

/** What each cooking leaves over, who eats it, and which leftover meals no longer add up. */
class Leftovers(meals: Collection<Meal>) {

    private val sources: Map<String, Meal> =
        meals.filter { it.kind == MealKind.RECIPE && it.cookId != null }.associateBy { it.cookId!! }

    private val eaters: Map<String, List<Meal>> =
        meals.filter { it.kind == MealKind.LEFTOVERS && it.cookId != null }.sortedBy { it.order }.groupBy { it.cookId!! }

    /** Mealid → why it does not add up. */
    val problems: Map<String, String> = buildMap {
        for ((cookId, list) in eaters) {
            val source = sources[cookId]
            var left = source?.let(::made) ?: 0.0
            for (meal in list) {
                when {
                    source == null -> put(meal.id, "The meal these leftovers came from is gone")
                    source.order >= meal.order -> put(meal.id, "Planned before it is cooked")
                    meal.eat > left + EPS -> put(meal.id, if (left > EPS) "Only ${left.pretty()} left over" else "Nothing left over")
                }
                left = (left - meal.eat).coerceAtLeast(0.0)
            }
        }
    }

    /** Servings of [source] that nobody has planned to eat; [except] is not counted as an eater. */
    fun free(source: Meal, except: String? = null): Double =
        (made(source) - eaters[source.cookId].orEmpty().filter { it.id != except }.sumOf { it.eat }).coerceAtLeast(0.0)

    fun source(cookId: String?): Meal? = sources[cookId]

    fun eatersOf(source: Meal): List<Meal> = eaters[source.cookId].orEmpty()

    /** Leftovers that can fill the slot at [order], the latest cooked first. */
    fun optionsFor(mealId: String, order: Int): List<LeftoverOption> = sources.values
        .filter { it.order < order && it.id != mealId }
        .map { LeftoverOption(it, free(it, except = mealId)) }
        .filter { it.available > EPS }
        .sortedByDescending { it.source.order }

    private fun made(source: Meal): Double = (source.cook - source.eat - source.discarded).coerceAtLeast(0.0)
}
