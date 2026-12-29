package io.github.robertscholz22.foodplanner

import io.github.robertscholz22.foodplanner.data.Outcome
import io.github.robertscholz22.foodplanner.data.newHttpClient
import io.github.robertscholz22.foodplanner.data.off.OffClient
import io.github.robertscholz22.foodplanner.domain.MeasureBasis
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Shortened answers of the two Open Food Facts services. */
class OffClientTest {
    private val off = OffClient(newHttpClient())

    @Test fun `search service`() {
        val json = """{"hits":[{"code":"19117926","serving_size":"50.0g","nutriments":{"energy-kcal_100g":371.0,"proteins_100g":13.2},"product_name":"Haferflocken","_score":13.7},
            {"code":"4260070610493","brands":["xx:k-classic"],"quantity":"500g","nutriments":null,"product_name":"","product_name_de":"Zarte Haferflocken"},{"code":"1"}],"count":141}"""
        val found = (off.parseSearch(json) as Outcome.Ok).value
        assertEquals(listOf("Haferflocken", "Zarte Haferflocken"), found.map { it.name })
        assertEquals(listOf(null, "k-classic"), found.map { it.brand })
        assertEquals(371.0 to 50.0, found[0].kcal to found[0].servingGrams)
        assertNull(found[1].kcal)
    }

    @Test fun `product service`() {
        val json = """{"status":1,"product":{"product_name":"H-Milch","brands":"ja!, Rewe","quantity":"1 l","nutriments":{"energy-kj_100g":"268","salt_100g":0.1}}}"""
        val milk = (off.parseProduct(json, "123") as Outcome.Ok).value
        assertEquals(listOf("H-Milch", "ja!", "123", MeasureBasis.PER_100ML, 64.0, 0.04), listOf(milk.name, milk.brand, milk.barcode, milk.basis, milk.kcal, milk.sodiumG))
        assertTrue(off.parseProduct("""{"status":0}""", "1") is Outcome.Err)
        assertTrue(off.parseSearch("<html>") is Outcome.Err)
    }

    /** Only on request (OFF_LIVE=1): whether the real services still answer. */
    @Test fun live() = runBlocking {
        assumeTrue(System.getenv("OFF_LIVE") != null)
        assertTrue((off.search("Milch: 3,5% (") as Outcome.Ok).value.isNotEmpty())
        assertEquals("Nutella", (off.byBarcode("3017620422003") as Outcome.Ok).value.name)
    }
}
