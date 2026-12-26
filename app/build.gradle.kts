plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "local.gametl"
    compileSdk = 35

    defaultConfig {
        applicationId = "local.gametl"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Japanese text recognition that runs on the device (model bundled in the app).
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
}
