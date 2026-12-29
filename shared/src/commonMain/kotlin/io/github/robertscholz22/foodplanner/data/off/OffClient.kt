package io.github.robertscholz22.foodplanner.data.off

import io.github.robertscholz22.foodplanner.data.AppError
import io.github.robertscholz22.foodplanner.data.Outcome
import io.github.robertscholz22.foodplanner.domain.Ingredient
import io.github.robertscholz22.foodplanner.domain.MeasureBasis
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.floor

@Serializable
private data class OffResponse(val status: Int = 0, val code: String? = null, val product: OffProductDto? = null)

@Serializable
private data class OffSearchResponse(val products: List<OffProductDto> = emptyList())

@Serializable
private data class OffProductDto(
    val code: String? = null,
    @SerialName("product_name") val name: String? = null,
    @SerialName("product_name_de") val nameDe: String? = null,
    @SerialName("product_name_en") val nameEn: String? = null,
    val brands: String? = null,
    val quantity: String? = null,
    @SerialName("serving_size") val servingSize: String? = null,
    /** Numbers arrive as JSON numbers or as strings. */
    val nutriments: Map<String, JsonElement> = emptyMap(),
)

/** Open Food Facts lookup by barcode or name; adapted from MyHealth's client and mapper. */
class OffClient(private val http: HttpClient, private val baseUrl: String = "https://world.openfoodfacts.org") {

    /** An unsaved [Ingredient] with an empty id. */
    suspend fun byBarcode(barcode: String): Outcome<Ingredient> {
        val code = barcode.trim()
        if (code.length !in 6..14 || !code.all { it.isDigit() }) return Outcome.Err(AppError.Validation("That is not a barcode number."))
        return when (val r = get("$baseUrl/api/v2/product/$code.json?fields=code,$FIELDS")) {
            is Outcome.Err -> r
            is Outcome.Ok -> parse {
                val response = JSON.decodeFromString(OffResponse.serializer(), r.value)
                response.product?.takeIf { response.status == 1 }?.toIngredient(code)
            }
        }
    }

    suspend fun search(query: String): Outcome<List<Ingredient>> {
        val url = "$baseUrl/cgi/search.pl?search_terms=${query.trim().encodeURLParameter()}&search_simple=1&action=process" +
            "&json=1&page_size=20&fields=code,$FIELDS"
        return when (val r = get(url)) {
            is Outcome.Err -> r
            is Outcome.Ok -> parse {
                JSON.decodeFromString(OffSearchResponse.serializer(), r.value).products.mapNotNull { it.toIngredient(it.code) }
            }
        }
    }

    private suspend fun get(url: String): Outcome<String> = try {
        val response = http.get(url) { header(HttpHeaders.UserAgent, "FoodPlanner/0.1 (personal app)") }
        if (response.status.isSuccess()) Outcome.Ok(response.bodyAsText())
        else Outcome.Err(AppError.Network(response.status.value, null))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Outcome.Err(AppError.Network(null, e.message))
    }

    private fun <T : Any> parse(block: () -> T?): Outcome<T> = try {
        block()?.let { Outcome.Ok(it) } ?: Outcome.Err(AppError.Network(404, null))
    } catch (e: IllegalArgumentException) {
        Outcome.Err(AppError.Parse(e.message.orEmpty()))
    }

    private fun OffProductDto.toIngredient(barcode: String?): Ingredient? {
        val title = listOf(name, nameDe, nameEn).firstNotNullOfOrNull { it?.trim()?.ifBlank { null } } ?: return null
        val isLiquid = listOfNotNull(quantity, servingSize).any { ML_HINT.containsMatchIn(it) }
        val salt = number("salt_100g")
        val sodium = number("sodium_100g")
        return Ingredient(
            id = "",
            name = title,
            brand = brands?.substringBefore(',')?.trim()?.ifBlank { null },
            barcode = barcode?.trim()?.ifBlank { null },
            basis = if (isLiquid) MeasureBasis.PER_100ML else MeasureBasis.PER_100G,
            servingGrams = servingSize?.let { SERVING.find(it) }?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 },
            servingLabel = servingSize?.trim()?.ifBlank { null },
            kcal = number("energy-kcal_100g") ?: number("energy-kj_100g")?.let { floor(it / 4.184 + 0.5) },
            proteinG = number("proteins_100g"),
            carbsG = number("carbohydrates_100g"),
            sugarG = number("sugars_100g"),
            fatG = number("fat_100g"),
            satFatG = number("saturated-fat_100g"),
            fiberG = number("fiber_100g"),
            saltG = salt ?: sodium?.let { it * 2.5 },
            sodiumG = sodium ?: salt?.let { it / 2.5 },
            source = "OFF",
        )
    }

    private fun OffProductDto.number(key: String): Double? =
        (nutriments[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.trim().replace(',', '.').toDoubleOrNull() }?.takeIf { it >= 0 }

    private companion object {
        const val FIELDS = "product_name,product_name_de,product_name_en,brands,quantity,serving_size,nutriments"
        val ML_HINT = Regex("""\d\s*(ml|cl|l)\b""", RegexOption.IGNORE_CASE)
        val SERVING = Regex("""(\d+(?:[.,]\d+)?)\s*(g|ml|gr|gramm|grams?)\b""", RegexOption.IGNORE_CASE)
        val JSON = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
