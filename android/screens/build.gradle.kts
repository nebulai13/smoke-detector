// :screens — what each screen of the app does, without Android classes (android/README.md "Screens"): one screen
// model per screen, its state in a StateFlow, its texts as keys of the string resources. Plain Kotlin/JVM like :core,
// so its tests run on the JVM in seconds. The Compose UI in :app only collects the state and calls the actions.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":core"))

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The strings test reads the string resources of :app and the words of the web client (they must not drift apart).
val appResources = rootProject.layout.projectDirectory.dir("app/src/main/res")
val webTexts = rootProject.layout.projectDirectory.dir("../web/src/i18n")

tasks.test {
    useJUnitPlatform()
    inputs.dir(appResources).withPropertyName("appResources").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(webTexts).withPropertyName("webTexts").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("smokedetector.appResources", appResources.asFile.absolutePath)
    systemProperty("smokedetector.webTexts", webTexts.asFile.absolutePath)
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT
    }
}
