package io.github.robertscholz22.foodplanner

import io.github.robertscholz22.foodplanner.domain.*
import io.github.robertscholz22.foodplanner.domain.MealSlot.*
import kotlinx.datetime.LocalDate
import org.junit.Assert.*
import org.junit.Test

/** 2026-12-28 is a Monday. */
private fun day(n: Int) = LocalDate(2026, 12, 28).let { LocalDate.fromEpochDays(it.toEpochDays() + n) }

class PlanningTest {
    private val rice = Ingredient("rice", "Rice")
    private val onion = Ingredient("onion", "Onion", pieceGrams = 100.0)
    private val curry = Recipe("curry", "Curry", servings = 4.0, items = listOf(
        RecipeItem("rice", 400.0, QuantityUnit.G), RecipeItem("onion", 2.0, QuantityUnit.PIECE)))
    private val soup = Recipe("soup", "Soup", servings = 2.0, items = listOf(RecipeItem("onion", 150.0, QuantityUnit.G)))

    private fun cooked(d: Int, slot: MealSlot, r: Recipe, cook: Double, eat: Double) =
        Meal(day(d), slot, MealKind.RECIPE, r.name, r.id, "c$d${slot.name}", cook, eat)
    private fun leftover(d: Int, slot: MealSlot, from: Meal, eat: Double) =
        Meal(day(d), slot, MealKind.LEFTOVERS, from.title, cookId = from.cookId, eat = eat)
    private fun state(vararg meals: Meal, rules: List<ShopRule> = emptyList()) = PlannerState(
        ingredients = listOf(rice, onion).associateBy { it.id }, recipes = listOf(curry, soup).associateBy { it.id },
        meals = meals.associateBy { it.id }, rules = rules)

    // The owner's example: Monday before lunch, Tuesday after lunch, Friday after dinner.
    private val rules = listOf(ShopRule("mo", 1, false, LUNCH), ShopRule("tu", 2, true, LUNCH), ShopRule("fr", 5, true, DINNER))

    @Test fun `leftovers are cook minus eat and only for later meals`() {
        val mon = cooked(0, DINNER, curry, 4.0, 1.0)
        val s = state(mon)
        assertEquals(3.0, s.leftovers.free(mon), 0.0)
        assertTrue(s.leftovers.optionsFor("x", mealOrder(day(0), LUNCH)).isEmpty())
        assertEquals(3.0, s.leftovers.optionsFor("x", mealOrder(day(1), BREAKFAST)).single().available, 0.0)
    }

    @Test fun `leftovers run out`() {
        val mon = cooked(0, DINNER, curry, 4.0, 2.0)
        val tue = leftover(1, LUNCH, mon, 2.0)
        val s = state(mon, tue)
        assertTrue(s.leftovers.optionsFor("x", mealOrder(day(2), LUNCH)).isEmpty())
        // Editing the leftover meal itself still offers what it already uses.
        assertEquals(2.0, s.leftovers.optionsFor(tue.id, tue.order).single().available, 0.0)
        assertTrue(s.leftovers.problems.isEmpty())
    }

    @Test fun `changed source flags the meals that no longer add up`() {
        val mon = cooked(0, DINNER, curry, 4.0, 2.0)
        val tue = leftover(1, LUNCH, mon, 1.0)
        val wed = leftover(2, LUNCH, mon, 1.0)
        assertEquals(setOf(wed.id), state(mon.copy(eat = 3.0), tue, wed).leftovers.problems.keys)
        assertEquals(setOf(tue.id, wed.id), state(tue, wed).leftovers.problems.keys)
        assertEquals(setOf(tue.id, wed.id), state(mon.copy(cookId = "other dish"), tue, wed).leftovers.problems.keys)
        assertEquals(setOf(tue.id, wed.id), state(mon.copy(discarded = 2.0), tue, wed).leftovers.problems.keys)
    }

    @Test fun `two dishes in one meal are bought and leave leftovers separately`() {
        val his = cooked(0, DINNER, curry, 4.0, 1.0).copy(dish = "a")
        val hers = cooked(0, DINNER, soup, 2.0, 1.0).copy(dish = "b", cookId = "soup")
        val s = state(his, hers)
        assertEquals(listOf(his, hers), s.dishes(day(0), DINNER))
        val window = ShopWindow(ShopTime(day(0), false, DINNER), null, listOf(day(0) to DINNER, day(1) to LUNCH))
        assertEquals(listOf(day(1) to LUNCH), Shopping.openSlots(s, window))
        // Curry: 400 g rice and 2 onions of 100 g; soup: 150 g onion.
        assertEquals(mapOf("rice" to 400.0, "onion" to 350.0), Shopping.needs(s, window).associate { it.ingredientId to it.quantity })
        assertEquals(mapOf(his.id to 3.0, hers.id to 1.0), s.leftovers.optionsFor("", mealOrder(day(1), LUNCH)).associate { it.source.id to it.available })
    }

    @Test fun `a dish beats a skip mark, and meals from version 0,1 stay`() {
        val skip = Meal(day(0), DINNER, MealKind.SKIP)
        val old = cooked(1, DINNER, curry, 4.0, 2.0)
        val s = state(skip, cooked(0, DINNER, soup, 2.0, 1.0).copy(dish = "b"), old, old.copy(dish = "c", cookId = "c"), Meal(day(2), LUNCH, MealKind.SKIP))
        assertEquals(listOf("Soup"), s.dishes(day(0), DINNER).map { it.title })
        assertEquals("2026-12-29_DINNER", old.id)
        assertEquals(2, s.dishes(day(1), DINNER).size)
        assertEquals(MealKind.SKIP, s.dishes(day(2), LUNCH).single().kind)
    }

    @Test fun `weekly shopping times`() {
        val times = Shopping.times(state(rules = rules), day(0), day(6))
        assertEquals(listOf("2026-12-28_before_LUNCH", "2026-12-29_after_LUNCH", "2027-01-01_after_DINNER"), times.map { it.key })
    }

    @Test fun `skipping one week and one-off times`() {
        val s = state(rules = rules).copy(skips = setOf(ShopSkip("tu", day(1)).id), onces = listOf(ShopOnce("o", day(2), false, DINNER)))
        assertEquals(listOf(day(0), day(2), day(4)), Shopping.times(s, day(0), day(6)).map { it.date })
        assertEquals(3, Shopping.times(s, day(7), day(13)).size)
    }

    @Test fun `window runs from one shopping to the next`() {
        val s = state(rules = rules)
        val mon = Shopping.window(s, Shopping.next(s, day(0))!!)
        assertEquals(listOf(day(0) to LUNCH, day(0) to DINNER, day(1) to BREAKFAST, day(1) to LUNCH), mon.slots)
        val fri = Shopping.window(s, Shopping.next(s, day(4))!!)
        assertEquals(day(5) to BREAKFAST, fri.slots.first())
        assertEquals(day(7) to BREAKFAST, fri.slots.last())
        assertEquals(7, fri.slots.size)
    }

    @Test fun `a one-off only list covers a week`() {
        val s = state().copy(onces = listOf(ShopOnce("o", day(0), false, LUNCH)))
        assertEquals(21, Shopping.window(s, Shopping.next(s, day(0))!!).slots.size)
    }

    @Test fun `finished shopping moves on`() {
        val s = state(rules = rules).copy(trips = mapOf("2026-12-28_before_LUNCH" to Trip("2026-12-28_before_LUNCH", true, true)))
        assertEquals("2026-12-29_after_LUNCH", Shopping.next(s, day(0))!!.key)
    }

    @Test fun `needs scale with cooked servings and skip leftovers and meals out`() {
        val mon = cooked(0, LUNCH, curry, 2.0, 1.0)
        val s = state(mon, leftover(0, DINNER, mon, 1.0), Meal(day(1), BREAKFAST, MealKind.SKIP), cooked(1, LUNCH, soup, 2.0, 2.0),
            cooked(1, DINNER, curry, 4.0, 4.0), rules = rules)
        val w = Shopping.window(s, Shopping.next(s, day(0))!!)
        assertTrue(Shopping.openSlots(s, w).isEmpty())
        val needs = Shopping.needs(s, w)
        // 1 onion (100 g) for half a curry + 150 g for the soup; Tuesday's dinner is the next list.
        assertEquals(listOf(Need("onion", "Onion", QuantityUnit.G, 250.0), Need("rice", "Rice", QuantityUnit.G, 200.0)), needs)
    }

    @Test fun `open meals are reported`() {
        val s = state(cooked(0, LUNCH, curry, 2.0, 2.0), rules = rules)
        assertEquals(3, Shopping.openSlots(s, Shopping.window(s, Shopping.next(s, day(0))!!)).size)
    }

    @Test fun `recompiling keeps stock and ticks and leaves unchanged lines alone`() {
        val t = "trip"
        val rice = ListItem(t, "rice", "Rice", QuantityUnit.G, 200.0, have = 50.0, bought = 150.0)
        val milk = ListItem(t, "milk", "Milk", QuantityUnit.ML, 500.0, have = 100.0)
        val s = PlannerState(listItems = listOf(rice, milk).associateBy { it.id })
        val out = Shopping.compile(s, t, listOf(Need("rice", "Rice", QuantityUnit.G, 300.0)))
        assertEquals(listOf(rice.copy(needed = 300.0), milk.copy(needed = 0.0)), out)
        assertEquals(100.0, out[0].remaining, 0.0)
        assertFalse(out[0].ticked)
        assertTrue(Shopping.compile(s, t, listOf(Need("rice", "Rice", QuantityUnit.G, 200.0), Need("milk", "Milk", QuantityUnit.ML, 500.0))).isEmpty())
    }

    @Test fun `stock follows a changed unit there and back`() {
        val t = "trip"
        val pcs = ListItem(t, "onion", "Onion", QuantityUnit.PIECE, 3.0, have = 2.0)
        val base = PlannerState(ingredients = mapOf("onion" to onion), listItems = mapOf(pcs.id to pcs))
        val grams = Shopping.compile(base, t, listOf(Need("onion", "Onion", QuantityUnit.G, 350.0))).associateBy { it.id }
        assertEquals(200.0, grams.getValue(ListItem.idOf(t, "onion", QuantityUnit.G)).have, 1e-9)
        val back = Shopping.compile(base.copy(listItems = base.listItems + grams), t, listOf(Need("onion", "Onion", QuantityUnit.PIECE, 3.0)))
        assertEquals(2.0, back.first { it.unit == QuantityUnit.PIECE }.have, 1e-9)
    }

    @Test fun `outdated when the plan changed`() {
        val item = ListItem("t", "rice", "Rice", QuantityUnit.G, 200.0)
        val s = PlannerState(listItems = mapOf(item.id to item))
        assertFalse(Shopping.outdated(s, "t", listOf(Need("rice", "Rice", QuantityUnit.G, 200.0))))
        assertTrue(Shopping.outdated(s, "t", listOf(Need("rice", "Rice", QuantityUnit.G, 250.0))))
        assertTrue(Shopping.outdated(s, "t", emptyList()))
    }

    @Test fun numbers() {
        assertEquals("0.33", (1 / 3.0).pretty()); assertEquals("2", 2.0.pretty()); assertEquals("1.5 kg", amountText(1500.0, QuantityUnit.G))
        assertEquals(1.5, "1,5".toAmount()!!, 0.0); assertNull("-1".toAmount()); assertNull("".toAmount()); assertNull(".".toAmount())
        assertEquals("1 serving", amountText(1.0, QuantityUnit.SERVING))
    }
}
