package io.github.robertscholz22.foodplanner.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.HttpTimeout

/** OkHttp on Android, NSURLSession on iOS. */
expect fun httpEngine(): HttpClientEngineFactory<*>

fun newHttpClient(): HttpClient = HttpClient(httpEngine()) {
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        socketTimeoutMillis = 15_000
        requestTimeoutMillis = 15_000
    }
}
