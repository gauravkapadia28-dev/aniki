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
include(":core", ":engine", ":store", ":record", ":phone", ":hand", ":companion", ":reader")

// Only for the simulated phones, never released.
include(":invented", ":guna", ":neighbour")
project(":invented").projectDir = file("tools/ci/invented")
project(":guna").projectDir = file("tools/ci/guna")
project(":neighbour").projectDir = file("tools/ci/neighbour")
