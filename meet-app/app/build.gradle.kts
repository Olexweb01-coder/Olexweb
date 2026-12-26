plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.olexweb.meet.app"
    compileSdk = 35
    defaultConfig {
        // the website the app talks to: meet.olexweb.com, or the local copy for checks on the emulator (-Psite=http://10.0.2.2:3100)
        val site = (project.findProperty("site") as String?) ?: "https://meet.olexweb.com"
        buildConfigField("String", "SITE", "\"$site\"")
        manifestPlaceholders["cleartext"] = if (site.startsWith("http://")) "true" else "false"
        // a test name while the person tries it: installs beside the current app; takes over com.olexweb.meet at the switch
        applicationId = "com.olexweb.meet.next"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "2.0.0-preview4"
        ndk { abiFilters += (project.findProperty("abis") as String?)?.split(",") ?: listOf("arm64-v8a", "armeabi-v7a") }   // phones (x86_64 for the emulator checks)
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests { isIncludeAndroidResources = true; all { t -> (project.findProperty("nativeLibs") as String?)?.let { t.systemProperty("java.library.path", it) } } } }
    ndkVersion = "27.2.12479018"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    // the test version for the phone: a full-speed build, signed with the build machine's test key (the real key comes at the switch)
    buildTypes { getByName("release") { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.ui:ui-text-google-fonts")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation(bom)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.39.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.39.0")
    testImplementation("androidx.work:work-testing:2.10.0")
}

// Screen pictures for the side-by-side check: always written; settings passed on with -P (e.g. -Ptok=/path)
tasks.withType<Test>().configureEach {
    systemProperty("roborazzi.test.record", "true")
    listOf("tok", "site", "homefx", "minefx", "theme", "animoff").forEach { k -> project.findProperty(k)?.let { systemProperty(k, it.toString()) } }
    if (project.findProperty("xint") != null) jvmArgs("-Xint")   // the speed test as a phone that hasn't warmed up yet
    outputs.upToDateWhen { false }
}
