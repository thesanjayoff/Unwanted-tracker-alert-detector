plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure Kotlin/JVM module: the follow-detection algorithm, identity linking,
// geo helpers, and synthetic scenario generator. Depends only on
// ble-parsers (for the ParsedAdvertisement/TrackerFamily types), not on
// Android, so it is fully unit-testable with plain Gradle+JDK.

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":ble-parsers"))

    testImplementation(libs.junit5.api)
    testRuntimeOnly(libs.junit5.engine)
    testImplementation(libs.junit5.params)
}

tasks.test {
    useJUnitPlatform()
}
