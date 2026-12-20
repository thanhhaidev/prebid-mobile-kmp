// AppLovin MAX mediation adapter (Android `PrebidMobile-maxAdapters`). MAX instantiates it by class name.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

apply(from = rootProject.file("gradle/publishing.gradle.kts"))

android {
    // Its own namespace (R class), not the native module's; the Kotlin package stays org.prebid.mobile.max.
    namespace = "org.prebid.mobile.kmp.max"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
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
    implementation(libs.applovin.sdk)
}
