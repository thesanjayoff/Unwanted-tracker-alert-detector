import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
}

// Single-source-of-truth app name/package: read from product.config.json
// at the repo root, so the whole product can be renamed by editing one
// file (per product requirement). Kept as a tiny manual parse rather
// than pulling in a JSON library at build-script scope.
fun readProductConfigField(key: String): String {
    val file = rootProject.projectDir.parentFile.resolve("product.config.json")
    val text = file.readText()
    val regex = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"")
    return regex.find(text)?.groupValues?.get(1)
        ?: error("product.config.json is missing required key \"$key\"")
}

val productAppName = readProductConfigField("app_name")
val productDiscreetAppName = readProductConfigField("discreet_app_name")
val productPackageId = readProductConfigField("package_id")

android {
    namespace = productPackageId
    compileSdk = 34

    defaultConfig {
        applicationId = productPackageId
        minSdk = 26 // Android 8.0: needed for reliable BLE scan-filter batching and foreground service types
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"

        resValue("string", "app_name", productAppName)
        resValue("string", "discreet_app_name", productDiscreetAppName)
        buildConfigField("String", "APP_NAME", "\"$productAppName\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api")
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":detection-core"))
    implementation(project(":ble-parsers"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.security.crypto)
    implementation(libs.work.runtime.ktx)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment.ktx)

    testImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.espresso)
}
