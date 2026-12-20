// GAM event handlers for the rendering API (Android `PrebidMobile-gamEventHandlers`).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

apply(from = rootProject.file("gradle/publishing.gradle.kts"))

android {
    // Its own namespace (R class), not the native module's; the Kotlin package stays org.prebid.mobile.eventhandlers.
    namespace = "org.prebid.mobile.kmp.gam"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        // play-services-ads 25 needs API 24; prebid-mobile-kmp itself stays on 23.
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
    implementation(libs.google.play.services.ads)
}
