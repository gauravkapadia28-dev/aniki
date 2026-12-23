plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.guna.tracker"
    defaultConfig {
        // Guna's own name, because Aniki asks nobody else. It never goes to a phone that has Guna.
        applicationId = "app.guna.tracker"
        minSdk = 29
        targetSdk = 35
    }
}
