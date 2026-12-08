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
        versionCode = 2
        versionName = "1.1"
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
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "/META-INF/{AL2.0,LGPL2.1}")
        }
        jniLibs {
            pickFirsts += setOf("**/*.so")
            useLegacyPackaging = true
        }
    }
}

dependencies {
    // Onyx BOOX pen SDK: same low-latency pen as the built-in Notes app.
    // Same versions and exclusions as the Notable app, which runs on current BOOX firmware.
    implementation("com.onyx.android.sdk:onyxsdk-device:1.3.7") {
        exclude(group = "com.android.support", module = "support-compat")
    }
    implementation("com.onyx.android.sdk:onyxsdk-pen:1.5.9") {
        exclude(group = "com.android.support", module = "support-compat")
        exclude(group = "com.android.support", module = "appcompat-v7")
        exclude(group = "com.onyx.android.sdk", module = "onyxsdk-geometry")
        exclude(group = "com.tencent", module = "mmkv")
    }
    implementation("com.onyx.android.sdk:onyxsdk-base:1.8.10") {
        exclude(group = "com.android.support", module = "support-compat")
        exclude(group = "com.android.support", module = "appcompat-v7")
        exclude(group = "com.tencent", module = "mmkv")
    }
    // Lets the Onyx SDK call hidden Android APIs.
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.2")
    // RxJava 2, which the Onyx SDK runs on.
    implementation("io.reactivex.rxjava2:rxjava:2.2.21")
    implementation("io.reactivex.rxjava2:rxandroid:2.1.1")
}
