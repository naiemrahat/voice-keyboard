plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.naiem.voicekb"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.naiem.voicekb"
        minSdk = 34
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1) + 100
        versionName = "0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "1")
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // স্থায়ী সাইনিং কী: নতুন বিল্ড পুরনোটার উপর আপডেট হিসেবে বসবে।
    signingConfigs {
        create("fixed") {
            storeFile = file("release.keystore")
            storePassword = "voicekb123"
            keyAlias = "voicekb"
            keyPassword = "voicekb123"
            enableV1Signing = true   // পুরনো পদ্ধতির সার্টিফিকেট (vivo ইনস্টলার এটা খোঁজে)
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("fixed")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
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
    implementation("androidx.core:core-ktx:1.13.1")
    // অফলাইন কথা→লেখা (sherpa-onnx); বিল্ডের সময় GitHub Actions নামিয়ে আনে
    implementation(files("libs/sherpa-onnx.aar"))
}
