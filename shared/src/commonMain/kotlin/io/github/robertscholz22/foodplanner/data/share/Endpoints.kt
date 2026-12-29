package io.github.robertscholz22.foodplanner.data.share

/** Where the Firebase services live: Google, or the local emulator in tests. */
data class FirebaseEndpoints(val auth: String, val token: String, val firestore: String) {
    companion object {
        val PRODUCTION = FirebaseEndpoints(
            auth = "https://identitytoolkit.googleapis.com",
            token = "https://securetoken.googleapis.com",
            firestore = "https://firestore.googleapis.com",
        )

        fun emulator(host: String) = FirebaseEndpoints(
            auth = "http://$host:9099/identitytoolkit.googleapis.com",
            token = "http://$host:9099/securetoken.googleapis.com",
            firestore = "http://$host:8080",
        )

        /** Real Firebase project ids can never start with `demo-`, so this never redirects a real library. */
        fun of(projectId: String) = if (projectId.startsWith("demo-")) emulator(emulatorHost()) else PRODUCTION
    }
}

/** The development machine, as seen from the emulator or simulator. */
expect fun emulatorHost(): String
