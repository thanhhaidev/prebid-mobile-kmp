// GMA Next-Gen SDK event handlers for the rendering API (Android `PrebidMobile-nextGenEventHandlers`).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

apply(from = rootProject.file("gradle/publishing.gradle.kts"))

android {
    // Its own namespace (R class); the Kotlin package stays the native module's, org.prebid.mobile.eventhandlers.nextgen.
    namespace = "org.prebid.mobile.kmp.nextgen"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        // The GMA Next-Gen SDK needs API 24; prebid-mobile-kmp itself stays on 23.
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }
    publishing {
        singleVariant("release") { withSourcesJar() }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
    explicitApi()
}

dependencies {
    api(project(":prebid-mobile-kmp"))
    implementation(libs.google.ads.mobile.sdk)
}
