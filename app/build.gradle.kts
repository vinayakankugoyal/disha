import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun git(vararg args: String): String? = runCatching {
    providers.exec { commandLine("git", *args); isIgnoreExitValue = true }
        .standardOutput.asText.get().trim().ifEmpty { null }
}.getOrNull()

// The version follows git: the code is the number of commits, so every new
// build installs over the last; the name is the latest tag, e.g. v0.2 -> "0.2".
val commits = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1
val version = git("describe", "--tags", "--always", "--dirty")?.removePrefix("v") ?: "dev"

// Release key: from the environment on CI, else from ~/.android/disha-release.properties
// (storeFile=..., password=...). Without one, release builds use the debug key.
val releaseKey: Pair<File, String>? =
    System.getenv("DISHA_KEYSTORE")?.let { File(it) to System.getenv("DISHA_KEYSTORE_PASSWORD").orEmpty() }
        ?: File(System.getProperty("user.home"), ".android/disha-release.properties").takeIf { it.isFile }?.let { f ->
            val p = Properties().apply { f.inputStream().use { load(it) } }
            File(p.getProperty("storeFile")) to p.getProperty("password")
        }

android {
    namespace = "app.disha"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "app.disha"
        minSdk = 26
        targetSdk = 35
        versionCode = commits
        versionName = version
    }

    signingConfigs {
        if (releaseKey != null) create("release") {
            storeFile = releaseKey.first
            storePassword = releaseKey.second
            keyAlias = "disha"
            keyPassword = releaseKey.second
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.maplibre.gl:android-sdk:11.13.5")
}
