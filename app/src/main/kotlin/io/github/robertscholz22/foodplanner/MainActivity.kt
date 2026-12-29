package io.github.robertscholz22.foodplanner

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.robertscholz22.foodplanner.data.openDatabase
import io.github.robertscholz22.foodplanner.ui.FoodPlannerRoot

class FoodPlannerApp : Application() {
    val graph by lazy { AppGraph(openDatabase(this)) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FoodPlannerRoot((application as FoodPlannerApp).graph) }
    }
}
