plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.speedcam.gps"
    compileSdk = 35
    defaultConfig { applicationId = "com.speedcam.gps.stabilizertest"; minSdk = 29; targetSdk = 35; versionCode = 31; versionName = "10.22-settings-hud-encoder" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    val cameraX = "1.4.1"
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.camera:camera-core:$cameraX")
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-video:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")
    implementation("com.google.android.gms:play-services-location:21.3.0")
}
