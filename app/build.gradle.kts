plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.cdda.floatingkeyboard"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.cdda.floatingkeyboard"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "2.3"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
