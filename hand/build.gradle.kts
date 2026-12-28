plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// What every app that helps Aniki needs to hand things over: a box, Aniki's orders, and a door that answers Aniki alone.
android {
    namespace = "app.aniki.hand"
    defaultConfig.minSdk = 31
    lint {
        checkOnly += listOf("NewApi", "MissingPermission", "UnspecifiedRegisterReceiverFlag", "MissingClass", "MissingSuperCall")
        abortOnError = true
    }
}

dependencies {
    api(project(":core"))
}
