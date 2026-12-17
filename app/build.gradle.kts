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
        versionCode = 1
        versionName = "0.1"
        // GitHub Secret GOOGLE_STT_KEY থেকে আসে; সেট না থাকলে খালি থাকে।
        buildConfigField("String", "GOOGLE_STT_KEY", "\"" + (System.getenv("GOOGLE_STT_KEY") ?: "") + "\"")
    }

    buildFeatures {
        buildConfig = true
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
