package io.github.robertscholz22.foodplanner.data

import android.content.Context
import androidx.room.Room
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.okhttp.OkHttp

actual fun httpEngine(): HttpClientEngineFactory<*> = OkHttp

fun openDatabase(context: Context): PlannerDatabase =
    PlannerDatabase.open(Room.databaseBuilder(context.applicationContext, PlannerDatabase::class.java, PlannerDatabase.NAME))
