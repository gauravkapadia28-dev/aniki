plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.aniki.watch"
    defaultConfig {
        // The same name and key as on the phone.
        applicationId = "app.aniki"
        minSdk = 30
        targetSdk = 35
    }
    buildFeatures.buildConfig = true
    lint {
        checkOnly += listOf("NewApi", "MissingPermission", "UnspecifiedRegisterReceiverFlag", "ForegroundServiceType", "ForegroundServicePermission", "MissingClass", "MissingSuperCall")
        abortOnError = true
    }
}

dependencies {
    implementation(project(":record"))
    // Listens in on what the watch measures for itself. It talks to a part of Wear OS, not to a server.
    implementation("androidx.health:health-services-client:1.0.0")
    implementation("com.google.guava:listenablefuture:1.0") // the type of its answers
    // Samsung's kit, if someone puts it here before building. Normally a script brings it to the watch instead.
    implementation(fileTree("libs") { include("*.aar") })

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
