plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.xgif"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.xgif"
        minSdk = 26
        targetSdk = 35
        versionCode = 17
        versionName = "1.9.3"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
    buildTypes.getByName("debug") {
        applicationIdSuffix = ".tools193r5"
        versionNameSuffix = "-R5"
    }
    val signingPath = System.getenv("XGIF_SIGNING_FILE")
    if (!signingPath.isNullOrBlank()) {
        val production = signingConfigs.create("production") {
            storeFile = file(signingPath)
            storeType = "PKCS12"
            storePassword = System.getenv("XGIF_PASSWORD")
            keyAlias = "xgif"
            keyPassword = System.getenv("XGIF_PASSWORD")
        }
        buildTypes.getByName("release").signingConfig = production
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs { useLegacyPackaging = true } }
}
dependencies {
    implementation("pl.droidsonroids.gif:android-gif-drawable:1.2.29")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    testImplementation("junit:junit:4.13.2")
}
