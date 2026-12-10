plugins {
    id("com.android.application")
}

android {
    namespace = "com.mindful.spike"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.mindful.spike"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1-spike"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Deliberately no dependencies: plain framework APIs only, so the spike measures
// the platform, not a library, and builds with nothing but the SDK.
