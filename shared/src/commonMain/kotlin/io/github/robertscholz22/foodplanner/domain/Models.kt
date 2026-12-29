package io.github.robertscholz22.foodplanner.domain

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/** The three planned meals of a day, in order. Names match MyHealth's `MealSlot`. */
@Serializable
enum class MealSlot(val label: String) { BREAKFAST("Breakfast"), LUNCH("Lunch"), DINNER("Dinner") }

/** What an ingredient's nutrients refer to. Names match MyHealth. */
@Serializable
enum class MeasureBasis(val label: String) { PER_100G("100 g"), PER_100ML("100 ml"), PER_PIECE("piece") }

/** Names match MyHealth. */
@Serializable
enum class QuantityUnit(val label: String) { G("g"), ML("ml"), PIECE("pcs"), SERVING("servings") }

/** An item this household has put into the MyHealth family library. Only [ownerUid]'s phone may update it. */
@Serializable
data class Published(val shareId: String, val ownerUid: String, val version: Long, val payloadHash: Int)

/** Where an imported item came from. Imported items are read-only; editing makes a copy. */
@Serializable
data class Origin(val shareId: String, val authorName: String, val version: Long)

/** One synced document. */
sealed interface Doc { val id: String }

/** Same fields as MyHealth's ingredient, but calories may be missing. Nutrients are per [basis]. */
@Serializable
data class Ingredient(
    override val id: String,
    val name: String,
    val brand: String? = null,
    val barcode: String? = null,
    val basis: MeasureBasis = MeasureBasis.PER_100G,
    val pieceGrams: Double? = null,
    val servingGrams: Double? = null,
    val servingLabel: String? = null,
    val kcal: Double? = null,
    val proteinG: Double? = null,
    val carbsG: Double? = null,
    val sugarG: Double? = null,
    val fatG: Double? = null,
    val satFatG: Double? = null,
    val fiberG: Double? = null,
    val saltG: Double? = null,
    val sodiumG: Double? = null,
    val source: String = "MANUAL",
    val archived: Boolean = false,
    val published: Published? = null,
    val origin: Origin? = null,
) : Doc {
    val baseUnit: QuantityUnit
        get() = when (basis) {
            MeasureBasis.PER_100G -> QuantityUnit.G
            MeasureBasis.PER_100ML -> QuantityUnit.ML
            MeasureBasis.PER_PIECE -> QuantityUnit.PIECE
        }
}

@Serializable
data class RecipeItem(val ingredientId: String, val quantity: Double, val unit: QuantityUnit)

/** [items] make [servings] servings in total. */
@Serializable
data class Recipe(
    override val id: String,
    val name: String,
    val note: String? = null,
    val servings: Double = 2.0,
    /** A MyHealth meal slot name; may be one the planner does not have. */
    val defaultSlot: String? = null,
    val items: List<RecipeItem> = emptyList(),
    val archived: Boolean = false,
    val published: Published? = null,
    val origin: Origin? = null,
) : Doc

@Serializable
enum class MealKind { RECIPE, LEFTOVERS, SKIP }

/**
 * One dish of a meal, or the mark that a meal is skipped. A slot can hold several dishes (each of us
 * eating something else); each has its own [dish] id, so dishes added on two phones never overwrite
 * each other. Skip marks and meals from version 0.1 have none. A slot without a document is still open.
 */
@Serializable
data class Meal(
    val date: LocalDate,
    val slot: MealSlot,
    val kind: MealKind,
    /** The recipe's name when it was planned; still readable if the recipe is gone. */
    val title: String = "",
    val recipeId: String? = null,
    /** RECIPE: names this cooking, so leftovers never point at a different dish in the same slot. LEFTOVERS: the cooking eaten from. */
    val cookId: String? = null,
    val cook: Double = 0.0,
    val eat: Double = 0.0,
    /** RECIPE: leftover servings thrown away. */
    val discarded: Double = 0.0,
    val dish: String = "",
) : Doc {
    override val id: String get() = if (dish.isEmpty()) idOf(date, slot) else "${idOf(date, slot)}_$dish"
    val order: Int get() = mealOrder(date, slot)

    companion object {
        /** The slot's id, also the id of its skip mark. */
        fun idOf(date: LocalDate, slot: MealSlot): String = "${date}_${slot.name}"
    }
}

/** A weekly shopping time: before or after a meal on [weekday] (1 = Monday). */
@Serializable
data class ShopRule(override val id: String, val weekday: Int, val after: Boolean, val slot: MealSlot) : Doc

/** The shopping of [ruleId] on [date] does not happen. */
@Serializable
data class ShopSkip(val ruleId: String, val date: LocalDate) : Doc {
    override val id: String get() = "${ruleId}_$date"
}

/** A shopping time for one date only. */
@Serializable
data class ShopOnce(override val id: String, val date: LocalDate, val after: Boolean, val slot: MealSlot) : Doc

/** The compiled list of one shopping; [id] is [ShopTime.key]. */
@Serializable
data class Trip(override val id: String, val compiled: Boolean = false, val done: Boolean = false) : Doc

/** One ingredient on a compiled list. [have] is what is in stock, [bought] what was ticked off. */
@Serializable
data class ListItem(
    val tripId: String,
    val ingredientId: String,
    val name: String,
    val unit: QuantityUnit,
    val needed: Double,
    val have: Double = 0.0,
    val bought: Double = 0.0,
) : Doc {
    override val id: String get() = idOf(tripId, ingredientId, unit)
    val toBuy: Double get() = (needed - have).coerceAtLeast(0.0)
    val remaining: Double get() = (toBuy - bought).coerceAtLeast(0.0)
    val ticked: Boolean get() = bought > 0.0 && remaining < EPS

    companion object {
        fun idOf(tripId: String, ingredientId: String, unit: QuantityUnit) = "${tripId}_${ingredientId}_${unit.name}"
    }
}

/** Something that is not in a recipe. It stays on the next list until it is ticked on one. */
@Serializable
data class Extra(override val id: String, val name: String, val tickedTripId: String? = null) : Doc

const val EPS: Double = 1e-6

/** Position of a meal on a time line shared with [ShopTime.order]; "before" and "after" fit on either side. */
fun mealOrder(date: LocalDate, slot: MealSlot): Int = date.toEpochDays().toInt() * 12 + slot.ordinal * 4 + 1

data class ShopTime(val date: LocalDate, val after: Boolean, val slot: MealSlot, val ruleId: String? = null, val onceId: String? = null) {
    val key: String get() = "${date}_${if (after) "after" else "before"}_${slot.name}"
    val order: Int get() = date.toEpochDays().toInt() * 12 + slot.ordinal * 4 + if (after) 2 else 0
    val label: String get() = shopLabel(after, slot)
}

fun shopLabel(after: Boolean, slot: MealSlot): String = "${if (after) "after" else "before"} ${slot.label.lowercase()}"
