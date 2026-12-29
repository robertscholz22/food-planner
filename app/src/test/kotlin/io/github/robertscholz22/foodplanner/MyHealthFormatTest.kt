package io.github.robertscholz22.foodplanner

import io.github.robertscholz22.foodplanner.data.share.*
import io.github.robertscholz22.foodplanner.domain.*
import org.junit.Assert.*
import org.junit.Test

/** The JSON below is MyHealth's format (its SharePayloads, schema 1). */
class MyHealthFormatTest {
    private val oats = """{"name":"Oats","brand":"Kölln","barcode":"4000540000108","basis":"PER_100G","servingGrams":50.0,"kcal":372.0,"proteinG":13.5,"carbsG":58.7,"fatG":7.0,"source":"OFF"}"""
    private val porridge = """{"name":"Porridge","defaultSlot":"BREAKFAST","note":"Top with seeds","servings":2.0,"items":[{"ingredientShareId":"i1","quantity":100.0,"unit":"G"},{"ingredientShareId":"i2","quantity":1.0,"unit":"PIECE","sortOrder":1}]}"""
    private val apple = """{"name":"Apple","basis":"PER_PIECE","pieceGrams":180.0,"kcal":94.0,"proteinG":0.5,"carbsG":25.0,"fatG":0.3}"""
    private fun item(id: String, kind: String, payload: String, version: Long = 1) = SharedItem(id, kind, "anna", "Anna", id, version, 0, payload)
    private val all = listOf(item("i1", "INGREDIENT", oats), item("i2", "INGREDIENT", apple), item("m1", "MEAL", porridge))

    @Test fun `reads and writes MyHealth's exact format`() {
        assertEquals(oats, MyHealthFormat.encode(MyHealthFormat.decodeIngredient(all[0], "x")!!))
        val recipe = MyHealthFormat.decodeRecipe(all[2], "x") { it }!!
        assertEquals(porridge, MyHealthFormat.encode(recipe) { it })
    }

    @Test fun `a meal brings its ingredients`() {
        val docs = LibraryImport.plan(PlannerState(), all[2], all)!!
        assertEquals(listOf("lib-i1", "lib-i2", "lib-m1"), docs.map { it.id })
        assertEquals(listOf("lib-i1", "lib-i2"), (docs.last() as Recipe).items.map { it.ingredientId })
        assertNull(LibraryImport.plan(PlannerState(), all[2], all.drop(1)))
    }

    @Test fun `our own ingredient with the same barcode is reused`() {
        val ours = Ingredient("o", "Haferflocken", barcode = "4000540000108")
        val docs = LibraryImport.plan(PlannerState(ingredients = mapOf("o" to ours)), all[2], all)!!
        assertEquals(listOf("o", "lib-i2"), (docs.last() as Recipe).items.map { it.ingredientId })
    }

    @Test fun `updates are noticed`() {
        val recipe = LibraryImport.plan(PlannerState(), all[2], all)!!.last() as Recipe
        val s = PlannerState(recipes = mapOf(recipe.id to recipe))
        assertEquals(LibraryStatus.IMPORTED, LibraryImport.status(s, all[2]))
        assertEquals(LibraryStatus.UPDATE, LibraryImport.status(s, all[2].copy(version = 2)))
    }

    @Test fun `what MyHealth would refuse is reported`() {
        assertEquals(listOf("calories", "protein", "carbs", "fat"), MyHealthFormat.missing(Ingredient("a", "Salt")))
        assertTrue(MyHealthFormat.missing(MyHealthFormat.decodeIngredient(all[1], "x")!!).isEmpty())
    }
}
