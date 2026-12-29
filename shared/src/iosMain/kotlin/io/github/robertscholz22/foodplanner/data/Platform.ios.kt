package io.github.robertscholz22.foodplanner.data

import androidx.room.Room
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

actual fun httpEngine(): HttpClientEngineFactory<*> = Darwin

@OptIn(ExperimentalForeignApi::class)
fun openDatabase(): PlannerDatabase {
    val dir = NSFileManager.defaultManager.URLForDirectory(NSApplicationSupportDirectory, NSUserDomainMask, null, true, null)
    return PlannerDatabase.open(Room.databaseBuilder<PlannerDatabase>(name = requireNotNull(dir?.path) + "/" + PlannerDatabase.NAME))
}
