plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ai.nexa.personal"
    compileSdk = 35

    defaultConfig {
        applicationId = "ai.nexa.personal"
        minSdk = 24
        targetSdk = 35
        versionCode = 10009
        versionName = "1.0.9"
        resourceConfigurations += listOf("en", "hi", "bn", "as")
        buildConfigField("String", "NEXA_GATEWAY_BASE_URL", "\"https://nexa-gemini-proxy-staging.sbn50088.workers.dev\"")
    }

    signingConfigs {
        // The release keystore is supplied by CI as a path plus env passwords. Without it the
        // release build is unsigned, which is exactly what a local `assembleDebug` needs.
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
    }

    buildTypes {
        release {
            // R8 stays off on purpose. v1.0.7 shipped this way too, so shrinking was never the
            // cause of the Self Test hang or the doubled typed message; turning it on now would
            // add an untested runtime risk to Vosk/JNA reflection on a build nobody has run on a
            // phone yet. proguard-rules.pro already pins every reflective surface, so enabling
            // minify later is a one-line change after device verification.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("nexaRelease")
        }
        debug {
            applicationIdSuffix = ""
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

dependencies {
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
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("net.java.dev.jna:jna:5.19.1@aar")
}
