plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ai.nexa.sherpaspike"
    compileSdk = 35

    defaultConfig {
        applicationId = "ai.nexa.sherpaspike"
        minSdk = 24
        targetSdk = 35
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
    testImplementation("junit:junit:4.13.2")
}
