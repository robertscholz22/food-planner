package io.github.robertscholz22.foodplanner

import io.github.robertscholz22.foodplanner.data.DocChange
import io.github.robertscholz22.foodplanner.data.DocCodec
import io.github.robertscholz22.foodplanner.data.DocRow
import io.github.robertscholz22.foodplanner.domain.*
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.*
import org.junit.Test

class StoreTest {
    private val dao = FakeDao()
    private fun remote(json: String, at: Long, deleted: Boolean = false) = DocRow("EXTRA~a", json, at, deleted, dirty = false)

    @Test fun `newer edit wins in both directions`() = runTest {
        dao.edit(listOf(DocChange("EXTRA~a", "mine")), now = 100)
        dao.merge(listOf(remote("theirs, older", 90)))
        assertEquals("mine", dao.get("EXTRA~a")!!.json)
        dao.merge(listOf(remote("theirs, newer", 110)))
        assertEquals("theirs, newer" to false, dao.get("EXTRA~a")!!.let { it.json to it.dirty })
    }

    @Test fun `an edit after a remote one is newer even if this clock is behind`() = runTest {
        dao.merge(listOf(remote("theirs", 5000)))
        dao.edit(listOf(DocChange("EXTRA~a", "mine")), now = 100)
        assertEquals(5001L, dao.get("EXTRA~a")!!.editedAt)
    }

    @Test fun `deleting leaves a marker that syncs`() = runTest {
        dao.edit(listOf(DocChange("EXTRA~a", "x")), 1)
        dao.edit(listOf(DocChange("EXTRA~a", null)), 2)
        assertTrue(dao.get("EXTRA~a")!!.let { it.deleted && it.dirty })
        dao.edit(listOf(DocChange("EXTRA~never", null)), 3)
        assertNull(dao.get("EXTRA~never"))
    }

    @Test fun `every document survives encoding`() {
        val d = LocalDate(2026, 12, 30)
        val docs = listOf(
            Ingredient("i", "Milch", basis = MeasureBasis.PER_100ML, kcal = 64.0, published = Published("s", "u", 2, 7)),
            Recipe("r", "R", items = listOf(RecipeItem("i", 1.5, QuantityUnit.ML)), origin = Origin("s", "Anna", 3)),
            Meal(d, MealSlot.LUNCH, MealKind.RECIPE, "R", "r", "c", 4.0, 2.0, dish = "d"), ShopRule("w", 5, true, MealSlot.DINNER),
            ShopSkip("w", d), ShopOnce("o", d, false, MealSlot.LUNCH), Trip("t", true), ListItem("t", "i", "Milch", QuantityUnit.ML, 500.0, 100.0), Extra("e", "Soap"),
        )
        for (doc in docs) assertEquals(doc, DocCodec.decode(DocCodec.put(doc).let { DocRow(it.key, it.json!!, 1) }))
        assertNull(DocCodec.decode(DocRow("FUTURE~x", "{}", 1)))
        assertNull(DocCodec.decode(DocRow("RECIPE~x", "not json", 1)))
    }
}
