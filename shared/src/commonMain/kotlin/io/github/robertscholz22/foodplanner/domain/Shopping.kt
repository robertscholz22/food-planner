package io.github.robertscholz22.foodplanner.domain

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

/** The meals a shopping has to cover: everything from [start] until [end] (the next shopping). */
data class ShopWindow(val start: ShopTime, val end: ShopTime?, val slots: List<Pair<LocalDate, MealSlot>>)

data class Need(val ingredientId: String, val name: String, val unit: QuantityUnit, val quantity: Double)

object Shopping {

    /** With no following shopping time at all, a list covers a week. */
    private const val OPEN_END_DAYS = 7

    /** All shopping times from [from] to [to] inclusive, in order, one per moment. */
    fun times(state: PlannerState, from: LocalDate, to: LocalDate): List<ShopTime> {
        val weekly = generateSequence(from) { it + DatePeriod(days = 1) }.takeWhile { it <= to }.flatMap { date ->
            state.rules.filter { it.weekday == date.dayOfWeek.isoDayNumber && ShopSkip(it.id, date).id !in state.skips }
                .map { ShopTime(date, it.after, it.slot, ruleId = it.id) }
        }
        val once = state.onces.filter { it.date in from..to }.map { ShopTime(it.date, it.after, it.slot, onceId = it.id) }
        return (weekly + once).sortedBy { it.order }.distinctBy { it.order }.toList()
    }

    /** The first shopping from [today] on that is not finished. Today's stays "next" until finished or the day ends. */
    fun next(state: PlannerState, today: LocalDate): ShopTime? =
        times(state, today, today + DatePeriod(days = 28)).firstOrNull { state.trips[it.key]?.done != true }

    fun window(state: PlannerState, start: ShopTime): ShopWindow {
        val end = times(state, start.date, start.date + DatePeriod(days = 28)).firstOrNull { it.order > start.order }
        val lastDate = end?.date ?: (start.date + DatePeriod(days = OPEN_END_DAYS))
        val endOrder = end?.order ?: (mealOrder(lastDate, MealSlot.BREAKFAST) - 1 + start.order % 12)
        val slots = generateSequence(start.date) { it + DatePeriod(days = 1) }.takeWhile { it <= lastDate }
            .flatMap { d -> MealSlot.entries.map { d to it } }
            .filter { (d, s) -> mealOrder(d, s) in (start.order + 1) until endOrder }
            .toList()
        return ShopWindow(start, end, slots)
    }

    /** Slots of [window] with nothing decided yet; the list can be compiled once there are none. */
    fun openSlots(state: PlannerState, window: ShopWindow): List<Pair<LocalDate, MealSlot>> =
        window.slots.filter { (d, s) -> Meal.idOf(d, s) !in state.meals }

    /** Ingredient totals of everything cooked in [window]. Leftovers and skipped meals add nothing. */
    fun needs(state: PlannerState, window: ShopWindow): List<Need> {
        val raw = window.slots.mapNotNull { (d, s) -> state.meals[Meal.idOf(d, s)] }
            .filter { it.kind == MealKind.RECIPE }
            .flatMap { meal ->
                val recipe = state.recipes[meal.recipeId] ?: return@flatMap emptyList()
                val factor = meal.cook / (recipe.servings.takeIf { it > 0 } ?: 1.0)
                recipe.items.map { it.copy(quantity = it.quantity * factor) }
            }
            .filter { it.quantity > 0 }
        return raw.groupBy { it.ingredientId }.flatMap { (id, items) -> total(state.ingredients[id], id, items) }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.unit.ordinal }))
    }

    /** One line when every amount can be expressed in one unit, else one line per unit. */
    private fun total(ingredient: Ingredient?, id: String, items: List<RecipeItem>): List<Need> {
        val name = ingredient?.name ?: "Unknown ingredient"
        val single = items.map { it.unit }.distinct().singleOrNull()
        val sums = LinkedHashMap<QuantityUnit, Double>()
        for (item in items) {
            val weight = if (ingredient?.basis == MeasureBasis.PER_100ML) QuantityUnit.ML else QuantityUnit.G
            val converted = if (single != null) null else convert(item.quantity, item.unit, weight, ingredient)
            val unit = if (converted != null) weight else item.unit
            sums[unit] = (sums[unit] ?: 0.0) + (converted ?: item.quantity)
        }
        return sums.map { (unit, quantity) -> Need(id, name, unit, quantity) }
    }

    /** Null when the ingredient does not say how heavy a piece or serving is, or g and ml would mix. */
    fun convert(quantity: Double, from: QuantityUnit, to: QuantityUnit, ingredient: Ingredient?): Double? {
        if (from == to) return quantity
        val base = perUnit(from, ingredient) ?: return null
        val target = perUnit(to, ingredient) ?: return null
        val solids = setOf(from, to)
        if (QuantityUnit.G in solids && QuantityUnit.ML in solids) return null
        return quantity * base / target
    }

    private fun perUnit(unit: QuantityUnit, ingredient: Ingredient?): Double? = when (unit) {
        QuantityUnit.G, QuantityUnit.ML -> 1.0
        QuantityUnit.PIECE -> ingredient?.pieceGrams?.takeIf { it > 0 }
        QuantityUnit.SERVING -> ingredient?.servingGrams?.takeIf { it > 0 }
    }

    fun itemsOf(state: PlannerState, tripId: String): List<ListItem> =
        state.listItems.values.filter { it.tripId == tripId }

    /**
     * The list documents to write so that trip [tripId] matches [needs]. Stock and ticks stay, also
     * on lines that are not needed now, and move along when an ingredient's unit changed.
     * Unchanged lines are left out, so a recompile never overwrites the other phone's newer tick.
     */
    fun compile(state: PlannerState, tripId: String, needs: List<Need>): List<ListItem> {
        val old = itemsOf(state, tripId).associateBy { it.id }
        val wanted = needs.associateBy { ListItem.idOf(tripId, it.ingredientId, it.unit) }
        val out = LinkedHashMap<String, ListItem>()
        for ((id, need) in wanted) {
            val before = old[id]
            out[id] = before?.copy(needed = need.quantity, name = need.name)
                ?: ListItem(tripId, need.ingredientId, need.name, need.unit, need.quantity)
        }
        for ((id, item) in old) {
            if (id in wanted) continue
            val target = out.entries.firstOrNull { (key, new) -> key in wanted && new.ingredientId == item.ingredientId }
            val rate = target?.let { convert(1.0, item.unit, it.value.unit, state.ingredients[item.ingredientId]) }
            if (target != null && rate != null) {
                target.setValue(target.value.let { it.copy(have = it.have + item.have * rate, bought = it.bought + item.bought * rate) })
                out[id] = item.copy(needed = 0.0, have = 0.0, bought = 0.0)
            } else {
                out[id] = item.copy(needed = 0.0)
            }
        }
        return out.values.filter { old[it.id] != it }
    }

    /** True when the plan changed since trip [tripId] was compiled. */
    fun outdated(state: PlannerState, tripId: String, needs: List<Need>): Boolean {
        val now = needs.associate { ListItem.idOf(tripId, it.ingredientId, it.unit) to it.quantity }
        val listed = itemsOf(state, tripId).filter { it.needed > EPS }.associate { it.id to it.needed }
        return now.keys != listed.keys || now.any { (id, q) -> kotlin.math.abs(q - listed.getValue(id)) > 1e-3 }
    }
}
