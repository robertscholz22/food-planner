package io.github.robertscholz22.foodplanner.data.share

import io.github.robertscholz22.foodplanner.domain.*

enum class LibraryStatus { OURS, NEW, IMPORTED, UPDATE }

/** Pure planning of an import from the MyHealth library. */
object LibraryImport {

    fun status(state: PlannerState, item: SharedItem): LibraryStatus {
        if (state.recipes.values.any { it.published?.shareId == item.shareId } ||
            state.ingredients.values.any { it.published?.shareId == item.shareId }
        ) return LibraryStatus.OURS
        val origin = state.recipes[localId(item.shareId)]?.origin ?: state.ingredients[localId(item.shareId)]?.origin
        return when {
            origin == null -> LibraryStatus.NEW
            origin.version < item.version -> LibraryStatus.UPDATE
            else -> LibraryStatus.IMPORTED
        }
    }

    /** The same id on both phones, so importing twice never makes a duplicate. */
    fun localId(shareId: String): String = "lib-$shareId"

    /** The documents to write, or null when [item] or an ingredient it needs cannot be read. */
    fun plan(state: PlannerState, item: SharedItem, all: List<SharedItem>): List<Doc>? {
        if (item.kind == MyHealthFormat.INGREDIENT) return MyHealthFormat.decodeIngredient(item, localId(item.shareId))?.let(::listOf)
        val byId = all.associateBy { it.shareId }
        val out = mutableListOf<Doc>()
        val local = HashMap<String, String>()
        for (shareId in MyHealthFormat.mealIngredients(item)) {
            val own = state.ingredients.values.firstOrNull { it.published?.shareId == shareId }
            val remote = byId[shareId]
            val imported = state.ingredients[localId(shareId)]
            local[shareId] = when {
                own != null -> own.id
                remote == null -> imported?.id ?: return null
                else -> {
                    val new = MyHealthFormat.decodeIngredient(remote, localId(shareId)) ?: return null
                    // Our own ingredient with the same barcode is the same product: use it.
                    val same = new.barcode?.let { code -> state.ingredients.values.firstOrNull { it.barcode == code && it.origin == null && !it.archived } }
                    if (imported == null && same != null) {
                        same.id
                    } else {
                        if (imported == null || imported.archived || imported.origin!!.version < remote.version) out += new
                        new.id
                    }
                }
            }
        }
        out += MyHealthFormat.decodeRecipe(item, localId(item.shareId)) { local[it] } ?: return null
        return out
    }
}
