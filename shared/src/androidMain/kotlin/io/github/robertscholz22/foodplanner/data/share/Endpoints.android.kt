package io.github.robertscholz22.foodplanner.data.share

actual fun emulatorHost(): String = System.getenv("FIREBASE_EMULATOR_HOST") ?: "10.0.2.2"
