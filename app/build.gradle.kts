plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.mirchiradio"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.mirchiradio"
        minSdk = 26
        targetSdk = 35
        versionCode = 23
        versionName = "2.11"
    }
    // The key every released APK has been signed with. Keep using it: an APK signed
    // with a different key won't install over the app already on the phone.
    signingConfigs {
        create("app") {
            storeFile = rootProject.file("signing/app.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("app")
        }
        debug {
            signingConfig = signingConfigs.getByName("app")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.palette:palette:1.0.0")
    // Wi-Fi speakers: Google Cast (DLNA/UPnP is our own code, see Dlna.kt).
    implementation("com.google.android.gms:play-services-cast-framework:22.1.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    testImplementation("junit:junit:4.13.2")
    // The real org.json, for unit tests (Android's copy is only a stub off the phone).
    testImplementation("org.json:json:20240303")
}
