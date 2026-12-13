plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val launcherVersion = providers.gradleProperty("launcherVersion")
    .orElse(file("../VERSION").readText().trim())
    .get()
val launcherVersionParts = launcherVersion.split('.').map { it.toIntOrNull() }
require(launcherVersionParts.size == 3 && launcherVersionParts.all { it != null }) {
    "VERSION must use MAJOR.MINOR.PATCH, for example 0.2.0"
}
val (launcherMajor, launcherMinor, launcherPatch) = launcherVersionParts.map { it!! }
require(launcherMinor < 1000 && launcherPatch < 1000) { "MINOR and PATCH version numbers must be below 1000" }

android {
    namespace = "app.minimallauncher.demo"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.minimallauncher.demo"
        minSdk = 24
        targetSdk = 35
        versionCode = launcherMajor * 1_000_000 + launcherMinor * 1_000 + launcherPatch
        versionName = launcherVersion
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
