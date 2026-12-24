plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9 has Kotlin support built in, so the kotlin-android plugin is never applied.
    // Declaring it here only pins the Kotlin Gradle plugin version on the build classpath.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
