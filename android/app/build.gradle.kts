// :app — the Android application (HLD §6.4): the Compose UI over the screen models of :screens, and the device
// storage behind the interfaces of :core and :screens (Keystore, SharedPreferences, Room). FCM and WorkManager come in
// a later part of step 10.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

/**
 * The API root a debug build talks to: the production server unless `-Psmokedetector.apiBaseUrl=…` names another (for
 * a server on the development machine: `http://10.0.2.2:8080/api/v1` from the emulator). A release build always talks to
 * the production server. The core refuses anything but https, except plain http to localhost, 127.0.0.1 and 10.0.2.2.
 */
val productionApi = "https://smoke-detector.witch13.org/api/v1"
val debugApi = (findProperty("smokedetector.apiBaseUrl") as String?) ?: productionApi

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
        debug {
            buildConfigField("String", "API_BASE_URL", "\"$debugApi\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "API_BASE_URL", "\"$productionApi\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    bundle {
        // The app speaks the account's language, which need not be the phone's (FR-I18N-01): every language must be
        // installed, so an app bundle is not split by language.
        language {
            enableSplit = false
        }
    }
}

ksp {
    // The logbook's schema is version 1 and has no migrations yet; it is not exported.
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(project(":core"))
    implementation(project(":screens"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
}
