package io.github.robertscholz22.foodplanner.data.share

import io.github.robertscholz22.foodplanner.domain.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * MyHealth's payload format for shared ingredients and meals (its `SharePayloads`, schema 1). Field
 * names must not change: both apps read them. `MyHealthFormatTest` checks them against text
 * in MyHealth's format.
 */
object MyHealthFormat {
    const val INGREDIENT = "INGREDIENT"
    const val MEAL = "MEAL"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    @Serializable
    data class IngredientPayload(
        val name: String,
        val brand: String? = null,
        val barcode: String? = null,
        val basis: String,
        val pieceGrams: Double? = null,
        val servingGrams: Double? = null,
        val servingLabel: String? = null,
        val kcal: Double,
        val proteinG: Double? = null,
        val carbsG: Double? = null,
        val sugarG: Double? = null,
        val fatG: Double? = null,
        val satFatG: Double? = null,
        val fiberG: Double? = null,
        val saltG: Double? = null,
        val sodiumG: Double? = null,
        val source: String = "MANUAL",
    )

    @Serializable
    data class MealItemPayload(val ingredientShareId: String, val quantity: Double, val unit: String, val sortOrder: Int = 0)

    @Serializable
    data class MealPayload(
        val name: String,
        val defaultSlot: String? = null,
        val note: String? = null,
        val servings: Double = 1.0,
        val items: List<MealItemPayload> = emptyList(),
    )

    /** What MyHealth insists on before it accepts an ingredient. Empty when it can be shared. */
    fun missing(i: Ingredient): List<String> = listOfNotNull(
        "calories".takeIf { i.kcal == null },
        "protein".takeIf { i.proteinG == null },
        "carbs".takeIf { i.carbsG == null },
        "fat".takeIf { i.fatG == null },
        "weight per piece".takeIf { i.basis == MeasureBasis.PER_PIECE && i.pieceGrams == null },
    )

    fun encode(i: Ingredient): String = json.encodeToString(
        IngredientPayload.serializer(),
        IngredientPayload(
            i.name, i.brand, i.barcode, i.basis.name, i.pieceGrams, i.servingGrams, i.servingLabel, i.kcal ?: 0.0,
            i.proteinG, i.carbsG, i.sugarG, i.fatG, i.satFatG, i.fiberG, i.saltG, i.sodiumG, i.source,
        ),
    )

    fun encode(r: Recipe, shareIdOf: (ingredientId: String) -> String): String = json.encodeToString(
        MealPayload.serializer(),
        MealPayload(
            r.name, r.defaultSlot, r.note, r.servings,
            r.items.mapIndexed { index, it -> MealItemPayload(shareIdOf(it.ingredientId), it.quantity, it.unit.name, index) },
        ),
    )

    fun decodeIngredient(item: SharedItem, id: String): Ingredient? {
        val p = runCatching { json.decodeFromString(IngredientPayload.serializer(), item.payload) }.getOrNull() ?: return null
        return Ingredient(
            id = id, name = p.name, brand = p.brand, barcode = p.barcode,
            basis = MeasureBasis.entries.firstOrNull { it.name == p.basis } ?: MeasureBasis.PER_100G,
            pieceGrams = p.pieceGrams, servingGrams = p.servingGrams, servingLabel = p.servingLabel,
            kcal = p.kcal, proteinG = p.proteinG, carbsG = p.carbsG, sugarG = p.sugarG, fatG = p.fatG,
            satFatG = p.satFatG, fiberG = p.fiberG, saltG = p.saltG, sodiumG = p.sodiumG, source = p.source,
            origin = Origin(item.shareId, item.authorName, item.version),
        )
    }

    fun mealIngredients(item: SharedItem): List<String> = meal(item)?.items.orEmpty().map { it.ingredientShareId }.distinct()

    fun decodeRecipe(item: SharedItem, id: String, ingredientIdOf: (shareId: String) -> String?): Recipe? {
        val p = meal(item) ?: return null
        return Recipe(
            id = id, name = p.name, note = p.note, servings = p.servings.takeIf { it > 0 } ?: 1.0, defaultSlot = p.defaultSlot,
            items = p.items.sortedBy { it.sortOrder }.mapNotNull { row ->
                val ingredientId = ingredientIdOf(row.ingredientShareId) ?: return@mapNotNull null
                RecipeItem(ingredientId, row.quantity, QuantityUnit.entries.firstOrNull { it.name == row.unit } ?: QuantityUnit.G)
            },
            origin = Origin(item.shareId, item.authorName, item.version),
        )
    }

    private fun meal(item: SharedItem): MealPayload? =
        runCatching { json.decodeFromString(MealPayload.serializer(), item.payload) }.getOrNull()
}
