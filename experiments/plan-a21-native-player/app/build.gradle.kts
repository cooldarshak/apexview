plugins { id("com.android.application") }
android {
    namespace = "app.grandvisor.playerpilot"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.grandvisor.playerpilot"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
        ndk { abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") }
    }
    sourceSets.getByName("main").assets.srcDir("../../../app/src/androidTest/assets")
    sourceSets.getByName("main").jniLibs.srcDir("../native/out")
}
dependencies { implementation("androidx.media3:media3-exoplayer:1.11.1") }
// Align with the existing GrandVisor platform-resolved AndroidX annotation versions.
dependencies {
    implementation("androidx.annotation:annotation:1.10.0")
    implementation("androidx.annotation:annotation-experimental:1.4.1")
}
dependencies { implementation("androidx.exifinterface:exifinterface:1.3.7") }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
