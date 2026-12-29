plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
    id("com.google.devtools.ksp")
    id("androidx.room3")
    id("io.objectbox")
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

android {
    namespace = "ai.nexa.personal"
    compileSdk = 36
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "ai.nexa.personal"
        minSdk = 24
        targetSdk = 36
        versionCode = 10110
        versionName = "1.1.10"
        resourceConfigurations += listOf("en", "hi", "bn", "as")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        val storePath = System.getenv("NEXA_KEYSTORE_PATH")
        if (!storePath.isNullOrBlank() && file(storePath).exists()) {
            create("nexaRelease") {
                storeFile = file(storePath)
                storePassword = System.getenv("NEXA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("NEXA_KEY_ALIAS")
                keyPassword = System.getenv("NEXA_KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
        val debugStorePath = System.getenv("NEXA_DEBUG_KEYSTORE_PATH")
        val debugStorePass = System.getenv("NEXA_DEBUG_STORE_PASSWORD")
        val debugKeyAlias = System.getenv("NEXA_DEBUG_KEY_ALIAS")
        val debugKeyPass = System.getenv("NEXA_DEBUG_KEY_PASSWORD")
        if (!debugStorePath.isNullOrBlank() && file(debugStorePath).exists() &&
            !debugStorePass.isNullOrBlank() && !debugKeyAlias.isNullOrBlank() && !debugKeyPass.isNullOrBlank()
        ) {
            create("nexaDebug") {
                storeFile = file(debugStorePath)
                storePassword = debugStorePass
                keyAlias = debugKeyAlias
                keyPassword = debugKeyPass
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        val requestedTasks = gradle.startParameter.taskNames
        val isCi = System.getenv("CI") == "true" || System.getenv("GITHUB_ACTIONS") == "true"
        val requestsDebug = requestedTasks.isEmpty() || requestedTasks.any { it.contains("Debug", ignoreCase = true) }
        val requestsRelease = requestedTasks.any { it.contains("Release", ignoreCase = true) }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val releaseConfig = signingConfigs.findByName("nexaRelease")
            if (isCi && requestsRelease && releaseConfig == null) {
                throw GradleException(
                    "CI release build blocked: NEXA_KEYSTORE_PATH, NEXA_KEYSTORE_PASSWORD, " +
                        "NEXA_KEY_ALIAS, and NEXA_KEY_PASSWORD must be configured. " +
                        "Refusing to produce an unsigned or debug-signed release."
                )
            }
            signingConfig = releaseConfig
        }
        debug {
            applicationIdSuffix = ""
            val stableDebug = signingConfigs.findByName("nexaDebug")
            if (isCi && requestsDebug && stableDebug == null) {
                throw GradleException(
                    "CI debug build blocked: NEXA_DEBUG_KEYSTORE_PATH, NEXA_DEBUG_STORE_PASSWORD, " +
                        "NEXA_DEBUG_KEY_ALIAS, and NEXA_DEBUG_KEY_PASSWORD must be configured. " +
                        "Refusing to fall back to an ephemeral debug.keystore."
                )
            }
            if (stableDebug != null) {
                signingConfig = stableDebug
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        jniLibs.pickFirsts += setOf("**/libonnxruntime.so")
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    // Instrumentation runs in a separate APK with its own runtime classpath.
    androidTestImplementation("androidx.work:work-testing:2.12.0")
    implementation("androidx.room3:room3-runtime:3.0.3")
    ksp("androidx.room3:room3-compiler:3.0.3")
    implementation("androidx.sqlite:sqlite:2.7.1")
    implementation("net.zetetic:sqlcipher-android:4.20.0@aar")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.mlkit:object-detection:17.0.2")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("com.google.mediapipe:tasks-vision:0.10.29")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-analytics")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("net.java.dev.jna:jna:5.19.1@aar")
    implementation(files("libs/onnxruntime-android-1.28.0-nexa.aar"))
    // Sherpa ONNX is retained for verified multilingual offline ASR (not wake-word detection).
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))
}

if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}
