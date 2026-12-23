plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":core"))

    testImplementation("junit:junit:4.13.2")
}

// The lives of the invented people are long.
tasks.test { maxHeapSize = "2g" }
