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
        // where updates come from: meet.olexweb.com (another address only for the update checks on the emulator: -Pupd=...)
        buildConfigField("String", "UPD", "\"${(project.findProperty("upd") as String?) ?: "https://meet.olexweb.com"}\"")
        manifestPlaceholders["cleartext"] = if (site.startsWith("http://")) "true" else "false"
        // the Olexweb Meet app itself: installs over the app people have, keeping their sign-in. The version comes from the
        // GitHub build (its run number), so every new build installs over the last one, as before.
        applicationId = "com.olexweb.meet"
        minSdk = 24
        targetSdk = 35
        val code = (System.getenv("APP_VERSION_CODE") ?: "1").toInt()
        versionCode = code
        versionName = "1.0.$code"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"   // the checks that run on a phone (src/androidTest)
        ndk { abiFilters += (project.findProperty("abis") as String?)?.split(",") ?: listOf("arm64-v8a", "armeabi-v7a") }   // phones (x86_64 for the emulator checks)
    }
    buildFeatures { compose = true; buildConfig = true }
    // java.time on Android 7 too (built in from Android 8)
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17; isCoreLibraryDesugaringEnabled = true }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests { isIncludeAndroidResources = true; all { t -> (project.findProperty("nativeLibs") as String?)?.let { t.systemProperty("java.library.path", it) } } } }
    ndkVersion = "27.2.12479018"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    // signed with the app's own key on GitHub (secrets ANDROID_KEYSTORE + _PASSWORD), as before; without it, the build
    // machine's test key (checks only: phones won't install that over the real app)
    signingConfigs { create("app") { System.getenv("APP_KEYSTORE_FILE")?.let { ks ->
        storeFile = file(ks); storeType = "pkcs12"; storePassword = System.getenv("APP_KEYSTORE_PASSWORD")
        keyAlias = System.getenv("APP_KEY_ALIAS") ?: "olexweb-meet"; keyPassword = System.getenv("APP_KEYSTORE_PASSWORD") } } }
    buildTypes { getByName("release") { isMinifyEnabled = false
        signingConfig = if (System.getenv("APP_KEYSTORE_FILE") != null) signingConfigs.getByName("app") else signingConfigs.getByName("debug") } }
    // direct: the app from meet.olexweb.com/app.apk, which can update itself. store: for app stores (Google Play,
    // Uptodown), which update apps themselves, so it has no updater and doesn't ask to install apps.
    flavorDimensions += "dist"
    productFlavors {
        create("direct") { dimension = "dist"; buildConfigField("boolean", "UPDATER", "true") }
        create("store") { dimension = "dist"; buildConfigField("boolean", "UPDATER", "false") }
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.3")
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
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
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
