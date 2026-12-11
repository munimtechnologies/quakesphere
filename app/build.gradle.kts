// Copyright 2026 Munim, Inc. Licensed under the Apache License, Version 2.0 (Apache-2.0).
// Quakesphere: a PICO OS 6 spatial app (Kotlin, PICO Spatial SDK).
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** PICO Spatial SDK BOM version (gradle.properties; CI may pass -PspatialBom=6.2.8 as a fallback). */
val spatialBom: String = (findProperty("spatialBom") as String?) ?: "6.3.4"

android {
    namespace = "com.munimtech.quakesphere"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.munimtech.quakesphere"
        minSdk = 35
        targetSdk = 35
        versionCode = 11
        versionName = "0.11.0"
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions { jvmTarget = "11" }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // The unit tests are small; a capped test JVM lets the whole build fit in a 2.5 GB CI container.
        unitTests.all { it.maxHeapSize = "384m" }
    }
}

// Spatial UI ships its own replacements for these Compose artifacts (same as PICO's public samples).
configurations.all {
    exclude(group = "androidx.compose.ui", module = "ui")
    exclude(group = "androidx.compose.ui", module = "ui-graphics")
    exclude(group = "androidx.compose.ui", module = "ui-text")
    exclude(group = "androidx.compose.foundation", module = "foundation")
}

dependencies {
    implementation(platform("com.pico.spatial:bom:$spatialBom"))
    implementation("com.pico.spatial.core:core:$spatialBom")
    implementation("com.pico.spatial.ui:platform")
    implementation("com.pico.spatial.ui:foundation")
    implementation("com.pico.spatial.ui:design")
    implementation("androidx.core:core-ktx:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
}
