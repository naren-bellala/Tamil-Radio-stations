import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The Play Store upload key is private: play.properties (not in git) says where it is.
// storeFile, storePassword, keyAlias, keyPassword.
val playKey = Properties().apply {
    val f = rootProject.file("play.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.example.mirchiradio"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        targetSdk = 36
        versionCode = 28
        versionName = "3.5"
    }
    buildFeatures { buildConfig = true }
    // Two apps from the same code. Their IDs and keys can never change once people have them.
    flavorDimensions += "store"
    productFlavors {
        // The APK on GitHub: "Tamil Radio".
        create("github") {
            dimension = "store"
            applicationId = "com.example.mirchiradio"
        }
        // The Google Play app: "Vaanoli". Google delivers its updates.
        create("play") {
            dimension = "store"
            applicationId = "com.chennaivanoli.radio"
        }
    }
    // The key every released GitHub APK has been signed with. Keep using it: an APK signed
    // with a different key won't install over the app already on the phone.
    signingConfigs {
        create("app") {
            storeFile = rootProject.file("signing/app.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (playKey.isNotEmpty()) create("play") {
            storeFile = file(playKey.getProperty("storeFile"))
            storePassword = playKey.getProperty("storePassword")
            keyAlias = playKey.getProperty("keyAlias")
            keyPassword = playKey.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Set per flavor, so the Play app is never signed with the public GitHub key.
            productFlavors.getByName("github").signingConfig = signingConfigs.getByName("app")
            productFlavors.getByName("play").signingConfig = signingConfigs.findByName("play")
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
