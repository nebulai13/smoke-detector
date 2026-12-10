// :app — the Android application (HLD §6: Jetpack Compose, minSdk 26). For now an empty screen:
// the screens, Room, WorkManager, the token storage and FCM come in the next parts of step 10.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.smokedetector.app"
    compileSdk {
        // The platform installed on the build machine is android-36.1 (API 36, minor level 1).
        version = release(36) {
            minorApiLevel = 1
        }
    }

    // The build tools installed on the build machine; without this line AGP downloads its own default version.
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "org.smokedetector.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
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

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
}
