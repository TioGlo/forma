plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.forma.coach"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.forma.coach"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        // Empty means the real Claude API. Only debug builds can override it (see below).
        buildConfigField("String", "API_BASE_URL", "\"\"")
    }

    // Empty unless set, e.g. -Pforma.apiBaseUrl=http://10.0.2.2:8787 to use a local stand-in for
    // the Claude API from the emulator. The release build type never reads it.
    val testServer = providers.gradleProperty("forma.apiBaseUrl").orNull.orEmpty()

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"$testServer\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the debug key so `assembleRelease` yields an installable APK out of the box.
            // Swap in a real keystore before distributing.
            signingConfig = signingConfigs.getByName("debug")
        }
        // The release build with the same shrinking, but allowed to reach the test server, so the
        // optimized code can be exercised end to end without an API key.
        create("releaseTest") {
            initWith(getByName("release"))
            buildConfigField("String", "API_BASE_URL", "\"$testServer\"")
        }
    }

    sourceSets {
        // Shares the debug manifest overlay that permits plain HTTP to the development machine.
        getByName("releaseTest") {
            manifest.srcFile("src/debug/AndroidManifest.xml")
            res.srcDir("src/debug/res")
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

    packaging {
        resources {
            excludes += setOf(
                "META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST",
                "META-INF/*.kotlin_module",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.health.connect)
    implementation(libs.datastore.preferences)
    implementation(libs.coil.compose)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.anthropic.java)
    implementation(libs.okhttp)
    implementation(libs.mlkit.genai.prompt)

    testImplementation(libs.junit)
}
