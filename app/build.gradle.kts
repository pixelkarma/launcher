plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val pkRocketVersion = providers.gradleProperty("pkRocketVersion")
    .orElse(file("../VERSION").readText().trim())
    .get()
val pkRocketVersionParts = pkRocketVersion.split('.').map { it.toIntOrNull() }
require(pkRocketVersionParts.size == 3 && pkRocketVersionParts.all { it != null }) {
    "VERSION must use MAJOR.MINOR.PATCH, for example 0.2.0"
}
val (major, minor, patch) = pkRocketVersionParts.map { it!! }
require(minor < 1000 && patch < 1000) { "MINOR and PATCH version numbers must be below 1000" }

android {
    namespace = "com.pixelkarma.pkrocket"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pixelkarma.pkrocket"
        minSdk = 24
        targetSdk = 35
        versionCode = major * 1_000_000 + minor * 1_000 + patch
        versionName = pkRocketVersion
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
