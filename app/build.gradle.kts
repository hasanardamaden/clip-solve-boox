plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.clipsolve.boox"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.clipsolve.boox"
        minSdk = 28
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    // A fixed debug key, so each new build installs over the previous one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        resources {
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
        jniLibs {
            pickFirsts += setOf("**/libc++_shared.so")
            useLegacyPackaging = true
        }
    }
}

dependencies {
    // Lets the Onyx SDK reach the hidden system APIs it needs (Android 10+).
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")

    // Onyx BOOX pen SDK: same low-latency pen as the built-in Notes app.
    implementation("com.onyx.android.sdk:onyxsdk-pen:1.4.12") { isTransitive = false }
    implementation("com.onyx.android.sdk:onyxsdk-base:1.7.7") { isTransitive = false }
    implementation("com.onyx.android.sdk:onyxsdk-device:1.2.31") { isTransitive = false }
    implementation("io.reactivex.rxjava2:rxjava:2.2.21")
    implementation("io.reactivex.rxjava2:rxandroid:2.1.1")

    // Writes the question marks into the book PDF as annotations.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
}
