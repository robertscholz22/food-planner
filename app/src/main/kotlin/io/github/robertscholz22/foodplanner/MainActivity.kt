package io.github.robertscholz22.foodplanner

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity

class FoodPlannerApp : Application()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState) }
}
