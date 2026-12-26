plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.df4tech.frameai"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.df4tech.frameai"
        minSdk = 26
        targetSdk = 34
        versionCode = 31
        versionName = "1.5.17"
        // v1.5.17 APK universal: arm32 + arm64 dalam satu APK.
        // Semua dependensi native (CameraX, DataStore, graphics-path,
        // OpenCV, ML Kit, ONNX Runtime) menyediakan kedua ABI ini.
        // Profil performa TIDAK dipaksa Ringan oleh ABI — klasifikasi
        // tetap adaptif dari RAM/core/SoC (PerformanceLogic.detect).
        // Model AI berat tidak dibundel: hanya terpasang bila pengguna
        // memilih mengunduhnya dari Pengaturan > Model AI.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }
    // Pinned debug keystore in the project: the default one lives in the
    // builder's home (~/.android) and changes between machines/VMs, which
    // breaks install-over updates with a signature mismatch.
    signingConfigs {
        getByName("debug") {
            storeFile = file("../debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release { isMinifyEnabled = false; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }
        debug { isMinifyEnabled = false }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    val camerax = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("com.google.mlkit:object-detection:17.0.2")
    implementation("org.opencv:opencv:4.10.0")
    // ONNX Runtime Android 1.20.0, official Maven Central AAR vendored
    // locally for the offline build (SHA-1 3da954a75c5ef76db740648067831b1c4cdb29b9
    // verified against Maven metadata 2026-12-22). AAR ini memuat
    // jni/armeabi-v7a dan jni/arm64-v8a; abiFilters universal di atas
    // mengambil keduanya.
    implementation(files("libs/onnxruntime-android-1.20.0.aar"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
tasks.withType<Test>().configureEach { jvmArgs("-Djava.net.preferIPv4Stack=true") }
