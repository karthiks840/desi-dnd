import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// SARVAM_API_KEY is read from local.properties (preferred) or an environment
// variable. Never hardcode the key. If neither is present, the field is the
// empty string and SarvamApiClient fails gracefully with a typed error.
val sarvamApiKey: String = providers.gradleProperty("SARVAM_API_KEY").orNull
    ?: System.getenv("SARVAM_API_KEY")
    ?: run {
        val localProps = rootProject.file("local.properties")
        if (localProps.exists()) Properties().apply { localProps.inputStream().use { load(it) } }.getProperty("SARVAM_API_KEY") else null
    }
    ?: ""

// GEMINI_API_KEY powers the optional scene-art generation (FILL_NODE_IMAGE
// jobs). Same lookup chain as the Sarvam key; when absent the field is the
// empty string and the image worker fails those jobs silently.
val geminiApiKey: String = providers.gradleProperty("GEMINI_API_KEY").orNull
    ?: System.getenv("GEMINI_API_KEY")
    ?: run {
        val localProps = rootProject.file("local.properties")
        if (localProps.exists()) Properties().apply { localProps.inputStream().use { load(it) } }.getProperty("GEMINI_API_KEY") else null
    }
    ?: ""

android {
    namespace = "com.example.test1"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.test1"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "SARVAM_API_KEY", "\"${sarvamApiKey.replace("\"", "\\\"")}\"")
        buildConfigField("String", "GEMINI_API_KEY", "\"${geminiApiKey.replace("\"", "\\\"")}\"")
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        // android.util.Log calls (diagnostic logging) return default values
        // instead of throwing "not mocked" in JVM unit tests.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.client.logging)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.exifinterface)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}