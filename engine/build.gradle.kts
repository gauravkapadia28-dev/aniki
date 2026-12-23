plugins {
    id("org.jetbrains.kotlin.jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// The invented people stand apart from the tests, because the app's tests want them too.
sourceSets.test { kotlin.srcDir("src/invented/kotlin") }

dependencies {
    implementation(project(":core"))

    testImplementation("junit:junit:4.13.2")
}

// The lives of the invented people are long, so two of them are lived at a time.
tasks.test {
    maxHeapSize = "2g"
    maxParallelForks = 2
}
