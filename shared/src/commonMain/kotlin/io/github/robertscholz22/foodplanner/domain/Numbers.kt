package io.github.robertscholz22.foodplanner.domain

import kotlin.math.abs
import kotlin.math.roundToLong

/** At most two decimals, no trailing zeros: 2.0 → "2", 0.333 → "0.33". */
fun Double.pretty(): String {
    val cents = (this * 100).roundToLong()
    val whole = abs(cents) / 100
    val rest = (abs(cents) % 100).toString().padStart(2, '0').trimEnd('0')
    return (if (cents < 0) "-" else "") + whole + if (rest.isEmpty()) "" else ".$rest"
}

/** Accepts a decimal comma. Null for anything that is not a plain non-negative number. */
fun String.toAmount(): Double? =
    trim().replace(',', '.').takeIf { Regex("""\d*\.?\d+|\d+\.""").matches(it) }?.toDoubleOrNull()

/** 1500 g → "1.5 kg"; small amounts are rounded to what a kitchen scale shows. */
fun amountText(quantity: Double, unit: QuantityUnit): String = when (unit) {
    QuantityUnit.G -> if (quantity >= 1000) "${(quantity / 1000).pretty()} kg" else "${quantity.kitchen()} g"
    QuantityUnit.ML -> if (quantity >= 1000) "${(quantity / 1000).pretty()} l" else "${quantity.kitchen()} ml"
    QuantityUnit.PIECE -> "${quantity.pretty()} pcs"
    QuantityUnit.SERVING -> "${quantity.pretty()} ${if (abs(quantity - 1) < EPS) "serving" else "servings"}"
}

private fun Double.kitchen(): String = if (this >= 10) roundToLong().toString() else ((this * 10).roundToLong() / 10.0).pretty()
