// Compiles the Kotlin and Java examples of the docs (website/docs/*.mdx and README.md) against the SDK, its adapters
// and Google's and AppLovin's SDKs, so that an example can't drift from the API. scripts/check_doc_snippets.py writes
// the examples into build/generated/snippets and compiles this module; on its own it holds only the app-side stubs.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.prebid.kmp.docsnippets"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].java.srcDir(layout.buildDirectory.dir("generated/snippets"))
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":prebid-mobile-kmp"))
    implementation(project(":prebid-mobile-kmp-compose"))
    implementation(project(":prebid-mobile-kmp-gam-event-handlers"))
    implementation(project(":prebid-mobile-kmp-next-gen-event-handlers"))
    implementation(project(":prebid-mobile-kmp-admob-adapters"))
    implementation(project(":prebid-mobile-kmp-max-adapters"))
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.google.play.services.ads)
    // Not the GMA Next-Gen SDK: it repeats classes of play-services-ads. The Next-Gen examples use only the
    // handlers' constructors, which take Android and Prebid types.
    implementation(libs.applovin.sdk)
}
