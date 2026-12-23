plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.abd.cinematicengine"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.abd.cinematicengine"
        minSdk = 26
        targetSdk = 34
        versionCode = 8
        versionName = "1.6.1"
    }

    signingConfigs {
        getByName("debug") {
            // Stable app-owned signing key (PKCS12) so every future version
            // installs over the previous one. Same pattern as Abd's other apps.
            storeFile = file("app-signing.p12")
            storePassword = "android"
            storeType = "PKCS12"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    }
    // v1.5 optional local story model: llama.cpp JNI, arm64 only.
    // Other ABIs install and run everything else; local model says so.
    ndkVersion = "26.3.11579264"
    defaultConfig {
        // v1.5 arm64 only: Pose Accurate + llama.cpp native libs for 3 ABIs
        // measured 59MB universal; Abd's phone is arm64, keep download sane.
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild {
            cmake { cppFlags += "-O3" }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("native/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    packaging {
        jniLibs { useLegacyPackaging = false }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.02.00"))
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    // Professional on-device background cut (ML Kit, official Google Maven):
    // Subject Segmentation primary (unbundled model via Play services, ~200KB),
    // Bundled Selfie was measured at a 90MB APK (native ~21MB/ABI) and
    // rejected for mobile data; simple cut + brush is the fallback.
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    // v1.5 realistic animation: Pose Accurate (33 landmarks, bundled,
    // ~13.3MB official) + Face Detection unbundled via Play services.
    implementation("com.google.mlkit:pose-detection-accurate:18.0.0-beta5")
    implementation("com.google.android.gms:play-services-mlkit-face-detection:17.1.0")
    // v1.6 own models runtime (Apache-2.0, mobile package, ORT format)
    implementation("com.microsoft.onnxruntime:onnxruntime-mobile:1.18.0")
    testImplementation("junit:junit:4.13.2")
}
