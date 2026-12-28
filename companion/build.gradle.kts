plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The part of Aniki that hears notifications and reads texts. It has no screen, and answers nobody but the recorder.
android {
    namespace = "app.aniki.companion"
    defaultConfig {
        applicationId = "app.aniki.companion"
        minSdk = 31
        targetSdk = 35
    }
    lint {
        checkOnly += listOf("NewApi", "MissingPermission", "UnspecifiedRegisterReceiverFlag", "MissingClass", "MissingSuperCall")
        abortOnError = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":hand"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
