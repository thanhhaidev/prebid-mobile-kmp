// The demo app: Prebid's demo examples (GAM original API, GAM, In-App, AdMob, MAX) against Prebid's public test
// server, plus DemoActivity, the rendering demo against the local mock server (scripts/mock_pbs.py 18765, reached
// through `adb reverse`).
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "org.prebid.kmp.demo"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        applicationId = "org.prebid.kmp.demo"
        minSdk = 24 // play-services-ads
        targetSdk = libs.versions.android.compileSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":prebid-mobile-kmp"))
    implementation(project(":prebid-mobile-kmp-gam-event-handlers"))
    implementation(project(":prebid-mobile-kmp-admob-adapters"))
    implementation(project(":prebid-mobile-kmp-max-adapters"))
    implementation(libs.applovin.sdk)
    implementation(libs.google.play.services.ads)
}
