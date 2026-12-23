plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.aniki.invented"
    defaultConfig {
        applicationId = "app.aniki.invented"
        // Before this version Health Connect was an app of its own, which the simulated phones don't have.
        minSdk = 34
        targetSdk = 35
    }
}
