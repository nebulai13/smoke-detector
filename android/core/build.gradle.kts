// :core — the client's logic without Android classes (HLD §6.4): API layer, session, logbook and
// sync. Plain Kotlin/JVM, so its tests run in seconds on the JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    // Bytecode for Java 17: what the Android app (minSdk 26 with desugaring by D8) and the build JDK take.
    jvmToolchain(17)
}

// Android 8 (minSdk 26) has Java 8's classes and methods, not those of the JDK that builds this: the compiler refuses the
// newer ones (an invite link crashed the app below Android 13 over a `URLDecoder.decode` of Java 10). The tests may use all.
tasks.compileJava { options.release = 8 } // no Java here; Gradle wants both the same
tasks.compileKotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8
        freeCompilerArgs.add("-Xjdk-release=1.8")
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    api(libs.okhttp)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT
    }
}
