plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// The watch app is released with the phone app: same version (read from the line the builder reads) and the same
// application ID, which the Data Layer requires along with the same signing key.
val lfVersion = rootProject.file("app/build.gradle.kts").readLines()
    .firstNotNullOf { Regex("^val lfVersion = \"(.*)\"$").find(it)?.groupValues?.get(1) }
val lfVersionCode = lfVersion.split(".").map { it.toInt() }.let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }
val lfAppSuffix = (findProperty("lfAppSuffix") as String?)?.trim().orEmpty()
val lfDisplayName = (findProperty("lfDisplayName") as String?)?.trim()?.takeIf { it.isNotEmpty() }
    ?: if (lfAppSuffix.isEmpty()) "LoopFollow" else "LoopFollow_$lfAppSuffix"
require(lfAppSuffix.matches(Regex("[A-Za-z0-9]*"))) { "lfAppSuffix may only contain letters and digits" }

android {
    namespace = "com.loopandlearn.loopfollow.wear"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.loopandlearn.loopfollow"
        minSdk = 30
        targetSdk = 34
        versionCode = lfVersionCode
        versionName = lfVersion
        if (lfAppSuffix.isNotEmpty()) applicationIdSuffix = "." + lfAppSuffix.lowercase()
        resValue("string", "app_name", lfDisplayName)
    }

    val releaseKeystore = System.getenv("LF_KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("LF_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("LF_KEY_ALIAS") ?: "loopfollow"
                keyPassword = System.getenv("LF_KEY_PASSWORD") ?: System.getenv("LF_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Shrinking keeps the watch download small; the icon library alone is tens of megabytes.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += "-opt-in=androidx.wear.compose.foundation.ExperimentalWearFoundationApi"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":watchshared"))
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.wear.compose:compose-material:1.4.0")
    implementation("androidx.wear.compose:compose-foundation:1.4.0")
    implementation("androidx.wear.compose:compose-navigation:1.4.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.wear:wear:1.3.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
}
