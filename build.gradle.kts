// UltraBar X dashboard app. Single-module Gradle project: this folder is the app.
// Build with ./gradlew assembleDebug or ./gradlew assembleRelease.
plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.3.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21"
}

android {
    namespace = "cloud.baes.ultrabar"
    compileSdk = 36

    defaultConfig {
        // Also the LineOS plugin id: the manifest meta-data uses ${applicationId}, so keep
        // debug and release on the same id (no applicationIdSuffix).
        applicationId = "cloud.baes.ultrabar"
        minSdk = 26
        // The CoreBar runs Android 10 (API 29). Targeting 29 keeps behaviour identical on the
        // bar and an API 29 emulator, and avoids foreground-service-type rules from API 34.
        targetSdk = 29
        versionCode = 23
        versionName = "1.3.1"
        // No HA URL or token here, ever. Both are entered on the device at runtime.
    }

    buildTypes {
        debug {
            // Debug builds start in demo mode with the emulator keyboard mapped to the modules.
            buildConfigField("boolean", "DEV_DEFAULTS", "true")
        }
        release {
            buildConfigField("boolean", "DEV_DEFAULTS", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sideloaded only, never published: signed with the debug key so it installs over debug.
            signingConfig = signingConfigs.getByName("debug")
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
            // Mandatory for the Netty inside the UltraBar plugin SDK (SDK README 2.1).
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/io.netty.versions.properties"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "META-INF/LICENSE*"
            excludes += "META-INF/NOTICE*"
            excludes += "META-INF/*.kotlin_module"
        }
    }

    lint {
        // Sideloaded onto an Android 10 bar, never published: targeting 29 is deliberate.
        disable += "ExpiredTargetSdkVersion"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.maxHeapSize = "3g"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // Tile icons (Material Rounded). R8 keeps only the handful used, so the release APK barely grows.
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Sanytron UltraBar X plugin SDK (LineOS module events), plus what its README lists.
    implementation("com.github.Qinkunex:ultrabarx-integration-sdk:1.1.1")
    implementation("io.netty:netty-all:4.1.94.Final")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.15.2")
    implementation("org.slf4j:slf4j-simple:2.0.7")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.50.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.50.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test.ext:junit:1.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
