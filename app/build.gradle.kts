plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.snapnote.boox"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.snapnote.boox"
        minSdk = 28
        // 33, not 34: on Android 14+ apps targeting 34 must ask for screen capture before every snip.
        targetSdk = 33
        // Each GitHub build gets its own number, shown in the app and in the APK's file name.
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = maxOf(3, build)
        versionName = "build $build"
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
    testImplementation("junit:junit:4.13.2")
    // Onyx BOOX pen SDK: same low-latency pen as the built-in Notes app.
    // Versions and exclusions known to work on current BOOX firmware (same as the Notable app).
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
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
    // RxJava 2, which the Onyx SDK runs on.
    implementation("io.reactivex.rxjava2:rxjava:2.2.21")
    implementation("io.reactivex.rxjava2:rxandroid:2.1.1")
}
