plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The part of Aniki that reads the text on the screen. It has no screen of its own, and answers nobody but the recorder.
android {
    namespace = "app.aniki.reader"
    defaultConfig {
        applicationId = "app.aniki.reader"
        minSdk = 31
        targetSdk = 35
    }
    // A JVM for each class of tests: after another class has used Android's announcements, Robolectric no longer puts
    // TypingTest's own shadow in their place.
    testOptions { unitTests.all { it.forkEvery = 1 } }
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
