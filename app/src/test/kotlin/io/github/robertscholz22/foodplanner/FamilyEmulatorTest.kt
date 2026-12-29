package io.github.robertscholz22.foodplanner

import io.github.robertscholz22.foodplanner.data.*
import io.github.robertscholz22.foodplanner.data.share.*
import io.github.robertscholz22.foodplanner.domain.*
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Two phones against the real rules on the Firebase emulator (tools/firebase.sh test). */
class FamilyEmulatorTest {
    private val http = newHttpClient()
    private val joinCode = ShareCode.newJoinCode()
    private val connection = ShareCode.encode(ShareConnection("demo-family", "fake", joinCode))
    private var now = 1_000_000L

    private inner class Phone {
        val dao = FakeDao()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store = Store(dao, scope) { now }
        val family = Family(dao, store, http, scope)
        suspend fun put(vararg docs: Doc) = store.write(docs.map(DocCodec::put))
        suspend fun sync() = family.sync().also { assertTrue("$it", it is Outcome.Ok) }
        fun json(doc: Doc) = dao.rows.value[DocCodec.key(doc)]?.takeIf { !it.deleted }?.let(DocCodec::decode)
        suspend fun seen(predicate: (PlannerState) -> Boolean) = withTimeout(5000) { store.state.first { it != null && predicate(it) }!! }
    }

    @Before fun rules() {
        assumeTrue(System.getenv("FIREBASE_EMULATOR_HOST") != null)
        load(ShareRules.text(joinCode))
    }

    private fun load(rules: String) = runBlocking {
        val body = buildJsonObject { putJsonObject("rules") { putJsonArray("files") { addJsonObject { put("content", rules) } } } }
        val r = http.put("http://127.0.0.1:8080/emulator/v1/projects/demo-family:securityRules") { setBody(body.toString()) }
        assertEquals(r.bodyAsText(), 200, r.status.value)
    }

    @Test fun `two phones, offline ticks and conflicts`() = runBlocking<Unit> {
        val a = Phone(); val b = Phone()
        val rice = ListItem("t-$joinCode", "rice", "Rice", QuantityUnit.G, 200.0)
        val milk = rice.copy(ingredientId = "milk", name = "Milk")
        a.put(rice, milk)
        assertTrue(a.family.join(connection, "Robert") is Outcome.Ok)
        assertTrue(b.family.join(connection, "Anna") is Outcome.Ok)
        assertEquals(rice, b.json(rice))

        // Both offline, different items: both survive.
        now += 1000; a.put(rice.copy(bought = 200.0))
        now += 1000; b.put(milk.copy(have = 50.0))
        a.sync(); b.sync(); a.sync()
        for (p in listOf(a, b)) { assertEquals(200.0, (p.json(rice) as ListItem).bought, 0.0); assertEquals(50.0, (p.json(milk) as ListItem).have, 0.0) }

        // The same item: the last edit wins although the older one is uploaded later.
        now += 1000; a.put(rice.copy(have = 1.0))
        now += 1000; b.put(rice.copy(have = 2.0))
        b.sync(); a.sync(); b.sync()
        assertEquals(2.0, (a.json(rice) as ListItem).have, 0.0)
        assertEquals(2.0, (b.json(rice) as ListItem).have, 0.0)

        // Deletes travel.
        now += 1000; a.store.write(listOf(DocCodec.delete(milk)))
        a.sync(); b.sync()
        assertNull(b.json(milk))
    }

    @Test fun `more documents than one page`() = runBlocking<Unit> {
        val a = Phone(); val b = Phone()
        a.put(*(1..650).map { Extra("n-$joinCode-$it", "Item $it") }.toTypedArray())
        assertTrue(a.family.join(connection, "Robert") is Outcome.Ok)
        assertTrue(b.family.join(connection, "Anna") is Outcome.Ok)
        assertEquals(650, b.dao.rows.value.keys.count { joinCode in it })
        assertEquals(0, a.dao.dirty(10).size)
    }

    @Test fun `rules refuse older edits, strangers and wrong codes`() = runBlocking<Unit> {
        val a = Phone()
        assertTrue(a.family.join(connection, "Robert") is Outcome.Ok)
        val client = FirestoreClient("demo-family", "fake", http, System::currentTimeMillis)
        val s = (client.signUpAnonymous() as Outcome.Ok).value
        val row = DocRow("EXTRA~r-$joinCode", "{}", 10)
        fun code(o: Outcome<*>) = ((o as Outcome.Err).error as AppError.Network).code
        assertEquals(403, code(client.push(s, listOf(row))))
        assertEquals(403, code(client.pull(s, null)))
        assertEquals(403, code(client.putMember(s, "Eve", "wrongwrongwrongwrong")))
        assertTrue(client.putMember(s, "Anna", joinCode) is Outcome.Ok)
        assertTrue(client.push(s, listOf(row)) is Outcome.Ok)
        assertEquals(403, code(client.push(s, listOf(row.copy(editedAt = 9)))))
        assertTrue(client.push(s, listOf(row.copy(editedAt = 11))) is Outcome.Ok)
    }

    @Test fun `missing planner rules are explained`() = runBlocking<Unit> {
        load(ShareRules.text(joinCode).replace("match /planner/{id}", "match /other/{id}"))
        val a = Phone()
        a.family.join(connection, "Robert")
        assertTrue(a.family.status.value.error!!.contains("Firebase rules"))
        assertNotNull(a.family.status.value.membership)
    }

    @Test fun `sharing a recipe, editing it on the other phone, importing it elsewhere`() = runBlocking<Unit> {
        val a = Phone(); val b = Phone()
        val oats = Ingredient("oats-$joinCode", "Oats", kcal = 372.0, proteinG = 13.0, carbsG = 58.0, fatG = 7.0)
        val recipe = Recipe("rec-$joinCode", "Porridge", items = listOf(RecipeItem(oats.id, 100.0, QuantityUnit.G)))
        a.put(oats.copy(kcal = null), recipe)
        a.family.join(connection, "Robert"); b.family.join(connection, "Anna")
        a.seen { it.recipes.containsKey(recipe.id) }
        val refused = a.family.publish(recipe) as Outcome.Err
        assertTrue(refused.error.text(), refused.error.text().contains("calories for Oats"))

        now += 1000; a.put(oats)
        a.seen { it.ingredients[oats.id]?.kcal != null }
        assertTrue(a.family.publish(recipe) is Outcome.Ok)
        a.seen { it.recipes[recipe.id]?.published != null }
        a.sync(); b.sync()

        // Anna's phone edits; Robert's phone, which owns the shared item, publishes the change.
        val onB = b.seen { it.recipes[recipe.id]?.published != null }.recipes.getValue(recipe.id)
        now += 1000; b.put(onB.copy(note = "With honey"))
        b.sync(); a.sync()
        a.seen { it.recipes[recipe.id]?.note != null }; a.sync()
        val items = (a.family.libraryItems() as Outcome.Ok).value.filter { it.ownerUid == a.family.status.value.membership!!.uid }
        val meal = items.single { it.kind == "MEAL" }
        assertEquals(2L, meal.version)
        assertTrue(meal.payload.contains("With honey"))

        val other = Phone()
        other.family.join(connection.let { it }, "Tom")
        assertEquals(LibraryStatus.OURS, LibraryImport.status(other.seen { it.recipes.isNotEmpty() }, meal))
        val imported = LibraryImport.plan(PlannerState(), meal, items)!!.last() as Recipe
        assertEquals("With honey", imported.note)
        a.seen { it.recipes[recipe.id]?.published?.version == 2L }.let { assertTrue(a.family.unpublish(it.recipes.getValue(recipe.id)) is Outcome.Ok) }
        assertTrue((a.family.libraryItems() as Outcome.Ok).value.none { it.shareId == meal.shareId })
    }
}
