// :app — the Android application (HLD §6.4): the Compose UI over the screen models of :screens, and the device
// storage behind the interfaces of :core and :screens (Keystore, SharedPreferences, Room), and the background sync
// (WorkManager). FCM needs a Firebase project, which does not exist yet: no Firebase dependency or plugin here.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

/**
 * Which server a build talks to. No real server is named in this file.
 *
 * - A debug build talks to a server on the development machine: `http://10.0.2.2:8080/api/v1` (the emulator's name for
 *   the machine it runs on), unless `-Psmokedetector.apiBaseUrl=…` names another. It never talks to the production
 *   server by itself: a test run must not write into real accounts.
 * - A release build needs `-Psmokedetector.releaseApiBaseUrl=https://…/api/v1` (or the same line in the untracked
 *   `~/.gradle/gradle.properties`); without it the release build fails, with a message that says so.
 *
 * The core refuses anything but https, except plain http to localhost, 127.0.0.1 and 10.0.2.2.
 */
val debugApi = (findProperty("smokedetector.apiBaseUrl") as String?) ?: "http://10.0.2.2:8080/api/v1"
val releaseApi = findProperty("smokedetector.releaseApiBaseUrl") as String?

/**
 * Pictures of the app's screens, for working on it: a **debug** build made with `-Psmokedetector.allowScreenshots=true`
 * leaves `FLAG_SECURE` off. Off unless asked for, and a release build never reads it: there the value is the constant
 * `false`.
 */
val allowScreenshots = (findProperty("smokedetector.allowScreenshots") as String?) == "true"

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
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Every test in a process of its own, with the app's data cleared before it: a signed-in account, a logbook or
        // a question left by one test is never the next one's.
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"$debugApi\"")
            buildConfigField("boolean", "ALLOW_SCREENSHOTS", "$allowScreenshots")
        }
        release {
            // R8 shrinks and obfuscates the release; the keep rules are in proguard-rules.pro (the libraries bring
            // their own as well). Resources no code names are left out.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "API_BASE_URL", "\"${releaseApi ?: ""}\"")
            buildConfigField("boolean", "ALLOW_SCREENSHOTS", "false")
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

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
        animationsDisabled = true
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
    // The logbook's schema is exported to app/schemas (committed): a later version can be migrated against it and the
    // migration tested.
    arg("room.generateKotlin", "true")
    arg("room.schemaLocation", "$projectDir/schemas")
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
    implementation(libs.androidx.work.runtime.ktx)

    // The tests on a device or an emulator, against the local server (README "The tests on a device").
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4.accessibility)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestUtil(libs.androidx.test.orchestrator)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// A release build without a server to talk to is refused when it is put together, not when it first runs.
tasks.matching { task -> Regex("^(assemble|bundle|package).*Release$").matches(task.name) }.configureEach {
    doFirst {
        require(!releaseApi.isNullOrBlank()) {
            "A release build needs -Psmokedetector.releaseApiBaseUrl=https://…/api/v1 (see the comment at the top of app/build.gradle.kts)."
        }
    }
}
