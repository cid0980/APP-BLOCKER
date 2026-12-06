plugins {
    id("com.android.application")
}

android {
    namespace = "com.whatsapp.w4b"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.whatsapp.w4b"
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
