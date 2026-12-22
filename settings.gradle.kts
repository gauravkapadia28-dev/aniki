pluginManagement {
    repositories {
        google()
        // Google's copy of Maven Central. Maven Central itself turns GitHub's machines away on busy days.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}

rootProject.name = "aniki"
include(":core", ":store", ":record", ":phone")

// Only for the simulated phones, never released.
include(":invented")
project(":invented").projectDir = file("tools/ci/invented")
