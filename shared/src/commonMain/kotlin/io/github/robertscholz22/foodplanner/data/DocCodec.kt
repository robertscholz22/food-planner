package io.github.robertscholz22.foodplanner.data

import io.github.robertscholz22.foodplanner.domain.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** Documents ↔ rows. An unreadable or unknown document (from a newer app) is ignored, not deleted. */
object DocCodec {

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    fun key(doc: Doc): String = "${kindOf(doc)}~${doc.id}"

    fun put(doc: Doc): DocChange = DocChange(key(doc), encode(doc))

    fun delete(doc: Doc): DocChange = DocChange(key(doc), null)

    private fun kindOf(doc: Doc): String = when (doc) {
        is Ingredient -> "INGREDIENT"
        is Recipe -> "RECIPE"
        is Meal -> "MEAL"
        is ShopRule -> "SHOP_RULE"
        is ShopSkip -> "SHOP_SKIP"
        is ShopOnce -> "SHOP_ONCE"
        is Trip -> "TRIP"
        is ListItem -> "LIST_ITEM"
        is Extra -> "EXTRA"
    }

    private fun encode(doc: Doc): String = when (doc) {
        is Ingredient -> json.encodeToString(Ingredient.serializer(), doc)
        is Recipe -> json.encodeToString(Recipe.serializer(), doc)
        is Meal -> json.encodeToString(Meal.serializer(), doc)
        is ShopRule -> json.encodeToString(ShopRule.serializer(), doc)
        is ShopSkip -> json.encodeToString(ShopSkip.serializer(), doc)
        is ShopOnce -> json.encodeToString(ShopOnce.serializer(), doc)
        is Trip -> json.encodeToString(Trip.serializer(), doc)
        is ListItem -> json.encodeToString(ListItem.serializer(), doc)
        is Extra -> json.encodeToString(Extra.serializer(), doc)
    }

    fun decode(row: DocRow): Doc? = when (row.key.substringBefore('~')) {
        "INGREDIENT" -> read(Ingredient.serializer(), row)
        "RECIPE" -> read(Recipe.serializer(), row)
        "MEAL" -> read(Meal.serializer(), row)
        "SHOP_RULE" -> read(ShopRule.serializer(), row)
        "SHOP_SKIP" -> read(ShopSkip.serializer(), row)
        "SHOP_ONCE" -> read(ShopOnce.serializer(), row)
        "TRIP" -> read(Trip.serializer(), row)
        "LIST_ITEM" -> read(ListItem.serializer(), row)
        "EXTRA" -> read(Extra.serializer(), row)
        else -> null
    }

    private fun <T> read(serializer: KSerializer<T>, row: DocRow): T? =
        runCatching { json.decodeFromString(serializer, row.json) }.getOrNull()

    fun state(docs: List<Doc>): PlannerState = PlannerState(
        ingredients = docs.filterIsInstance<Ingredient>().associateBy { it.id },
        recipes = docs.filterIsInstance<Recipe>().associateBy { it.id },
        meals = docs.filterIsInstance<Meal>().associateBy { it.id },
        rules = docs.filterIsInstance<ShopRule>(),
        skips = docs.filterIsInstance<ShopSkip>().map { it.id }.toSet(),
        onces = docs.filterIsInstance<ShopOnce>(),
        trips = docs.filterIsInstance<Trip>().associateBy { it.id },
        listItems = docs.filterIsInstance<ListItem>().associateBy { it.id },
        extras = docs.filterIsInstance<Extra>().sortedBy { it.name.lowercase() },
    )
}
