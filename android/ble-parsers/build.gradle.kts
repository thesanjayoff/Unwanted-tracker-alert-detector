plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Pure Kotlin/JVM module: no Android dependency. Advertisement bytes in,
// ParsedAdvertisement out -- the same logic runs in a JVM unit test here
// as in the Android app, with no emulator or BLE hardware required.

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.junit5.api)
    testRuntimeOnly(libs.junit5.engine)
    testImplementation(libs.junit5.params)
}

tasks.test {
    useJUnitPlatform()
}
