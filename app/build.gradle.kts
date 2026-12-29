plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

android {
    namespace = "com.example.calmbuds"
    compileSdk = 37
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.example.calmbuds"
        minSdk = 28 // Android 9+ required for DynamicsProcessing API
        targetSdk = 37
        versionCode = 14
        versionName = "2.0.0"

        // Phase 3: Uncomment when integrating RNNoise via NDK/CMake
        // externalNativeBuild {
        //     cmake {
        //         cppFlags += "-std=c++17"
        //     }
        // }
    }

    signingConfigs {
        create("release") {
            val ks = rootProject.file("keystore/calmbuds-release.jks")
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("CALMBUDS_STORE_PASS") ?: "calmbuds2026"
                keyAlias = "calmbuds"
                keyPassword = System.getenv("CALMBUDS_KEY_PASS") ?: "calmbuds2026"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // Phase 3: Uncomment after adding RNNoise sources in src/main/cpp/rnnoise
    // externalNativeBuild {
    //     cmake {
    //         path = file("src/main/cpp/CMakeLists.txt")
    //         version = "3.22.1"
    //     }
    // }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")

    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
