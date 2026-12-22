import com.android.build.gradle.BaseExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("com.android.application") version "8.7.3" apply false
    id("com.android.library") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}

// What all Android modules have in common.
subprojects {
    tasks.withType<KotlinCompile>().configureEach { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }
    // Robolectric fetches its Android by itself.
    tasks.withType<Test>().configureEach { systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2") }

    listOf("com.android.application", "com.android.library").forEach { plugin ->
        pluginManager.withPlugin(plugin) {
            extensions.configure<BaseExtension>("android") {
                compileSdkVersion(35)
                defaultConfig {
                    // Every build is newer than the last, so each installs over the one before it and keeps the ledger.
                    val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
                    versionCode = run
                    versionName = "0.1.$run"
                    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                testOptions.unitTests.isIncludeAndroidResources = true
            }
        }
    }

    // One key for every build, or updates would not install. It is a throwaway: see docs/decisions.md.
    pluginManager.withPlugin("com.android.application") {
        extensions.configure<BaseExtension>("android") {
            val key = signingConfigs.create("aniki") {
                storeFile = rootProject.file("keys/test.keystore")
                storePassword = "android"
                keyAlias = "aniki-test"
                keyPassword = "android"
            }
            buildTypes.forEach { it.signingConfig = key }
        }
    }
}
