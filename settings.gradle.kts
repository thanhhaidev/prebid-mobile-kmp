pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "prebid-mobile-kmp"

// The SDK. Gradle project names are the Maven artifact names (group io.github.thanhhaidev, see gradle.properties):
// the native artifacts' names with `kmp` for `sdk`.
include(":prebid-mobile-kmp")
project(":prebid-mobile-kmp").projectDir = file("core")
include(":samples:android-demo")
// Compiles the docs' Kotlin and Java examples (scripts/check_doc_snippets.py).
include(":samples:doc-snippets")

// Compose Multiplatform: composables over the Rendering API, and a demo whose screen is shared by Android and iOS.
include(":prebid-mobile-kmp-compose")
project(":prebid-mobile-kmp-compose").projectDir = file("compose")
include(":samples:compose-demo")

// Android adapters for primary ad servers and mediation SDKs: thin layers over the SDK's shared logic.
include(":prebid-mobile-kmp-gam-event-handlers", ":prebid-mobile-kmp-next-gen-event-handlers", ":prebid-mobile-kmp-admob-adapters", ":prebid-mobile-kmp-max-adapters")
project(":prebid-mobile-kmp-gam-event-handlers").projectDir = file("adapters/android/gam")
project(":prebid-mobile-kmp-next-gen-event-handlers").projectDir = file("adapters/android/nextgen")
project(":prebid-mobile-kmp-admob-adapters").projectDir = file("adapters/android/admob")
project(":prebid-mobile-kmp-max-adapters").projectDir = file("adapters/android/max")
