plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.aniki"
    defaultConfig {
        applicationId = "app.aniki"
        minSdk = 31
        targetSdk = 35
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // The invented people live with the engine's tests, and are guests here.
    sourceSets.getByName("test").kotlin.srcDir("../engine/src/invented/kotlin")
    // A tool for finding faults that comes with a library. The app has no use for it.
    packaging.resources.excludes += "DebugProbesKt.bin"
    lint {
        checkOnly += listOf("NewApi", "MissingPermission", "UnspecifiedRegisterReceiverFlag", "ForegroundServiceType", "ForegroundServicePermission", "MissingClass", "MissingSuperCall")
        abortOnError = true
    }
}

dependencies {
    implementation(project(":record"))
    implementation(project(":engine"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.health.connect:connect-client:1.1.0-alpha10")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
