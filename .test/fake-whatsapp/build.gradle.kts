plugins {
    id("com.android.application")
}

android {
    namespace = "com.whatsapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.whatsapp"
        // Same package name as the real WhatsApp so uniShield's watch-list matches.
        // This is a harmless local stub used ONLY by the automated device test.
        minSdk = 26
        targetSdk = 33
        versionCode = 1
        versionName = "stub"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            // Debug-signed so the test APK installs on the emulator without extra setup.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    lint {
        abortOnError = false
    }
}
