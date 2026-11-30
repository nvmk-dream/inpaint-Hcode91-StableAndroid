plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hcode91.stableandroid"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.nvmkdream.inpaint.stableandroid"
        minSdk = 29
        targetSdk = 36
        val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 18
        versionCode = buildNumber
        versionName = "V0.1.0-R$buildNumber"

        ndk { abiFilters += listOf("arm64-v8a") }

        externalNativeBuild {
            cmake {
                // Always build the native engine optimised, even in debug APKs:
                // an unoptimised ggml build is unusably slow.
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DANDROID_STL=c++_shared",
                )
                cppFlags += listOf("-std=c++17")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    signingConfigs {
        create("release") {
            storeFile = file("release.keystore")
            storePassword = System.getenv("KEYSTORE_PASS") ?: "InpaintSD2026!"
            keyAlias = System.getenv("KEY_ALIAS") ?: "inpaint_release"
            keyPassword = System.getenv("KEY_PASS") ?: "InpaintSD2026!"
        }
    }
    buildTypes {
        debug {
            isJniDebuggable = false
        }
        release {
            isMinifyEnabled = false
            // Signed with the debug key so the release APK installs directly.
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // libadrenotools needs its hook libraries extracted on disk.
        jniLibs { useLegacyPackaging = true }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Runs the Florence-2 image-description models (Describe button).
    // Pinned to 1.28.0 on purpose: 1.29.0 added Microsoft telemetry (an auto-started
    // provider, an HTTP client and INTERNET permission). Do not upgrade without re-checking;
    // CI fails the build if any of that reappears.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
}
