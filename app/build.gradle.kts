plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.custom.icam"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.custom.icam"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "5.0-iPhone15"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    val cx = "1.4.1"
    implementation("androidx.camera:camera-core:$cx")
    implementation("androidx.camera:camera-camera2:$cx")
    implementation("androidx.camera:camera-lifecycle:$cx")
    implementation("androidx.camera:camera-view:$cx")
    implementation("jp.co.cyberagent.android:gpuimage:2.1.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
}
