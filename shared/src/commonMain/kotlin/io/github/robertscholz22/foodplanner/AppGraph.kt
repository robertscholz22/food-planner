package io.github.robertscholz22.foodplanner

import io.github.robertscholz22.foodplanner.data.PlannerDatabase
import io.github.robertscholz22.foodplanner.data.Store
import io.github.robertscholz22.foodplanner.data.newHttpClient
import io.github.robertscholz22.foodplanner.data.off.OffClient
import io.github.robertscholz22.foodplanner.data.share.Family
import io.github.robertscholz22.foodplanner.domain.Ingredient
import io.github.robertscholz22.foodplanner.ui.RecipeDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Everything that lives as long as the app. */
class AppGraph(db: PlannerDatabase) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = newHttpClient()
    val store = Store(db.docs(), scope)
    val family = Family(db.docs(), store, http, scope)
    val off = OffClient(http)

    /** The recipe being edited; outlives the trips to the ingredient screens. */
    var recipeDraft: RecipeDraft? = null

    /** What the ingredient editor starts from (a scan or search result), instead of a stored one. */
    var ingredientDraft: Ingredient? = null
}
