// Maven Central publishing, shared by the SDK and the Android adapters (`apply(from = ...)` in each build file).
//
// `./gradlew publishAllPublicationsToStagingRepository` writes every publication, with its POM, sources, an empty
// javadoc jar and checksums, to build/staging-deploy at the root. With SIGNING_KEY (an ASCII-armored private key) and
// SIGNING_PASSWORD in the environment it also signs them, as Maven Central requires.
// scripts/publish_maven_central.sh uploads that folder to the Central Portal (.github/workflows/release.yml).

import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.plugins.signing.SigningExtension

apply(plugin = "maven-publish")
apply(plugin = "signing")

group = property("GROUP") as String
version = property("VERSION_NAME") as String

val repoUrl = "https://github.com/thanhhaidev/prebid-mobile-kmp"
val descriptions = mapOf(
    "prebid-mobile-kmp" to "Prebid Mobile SDK for Android and iOS, written once in Kotlin Multiplatform: " +
        "header bidding with Prebid Server, the Original and Rendering APIs, under the native SDKs' names.",
    "prebid-mobile-kmp-gam-event-handlers" to "Google Ad Manager event handlers for Prebid Mobile KMP's rendering API (Android).",
    "prebid-mobile-kmp-next-gen-event-handlers" to "GMA Next-Gen SDK event handlers for Prebid Mobile KMP's rendering API (Android).",
    "prebid-mobile-kmp-admob-adapters" to "AdMob mediation adapters for Prebid Mobile KMP (Android).",
    "prebid-mobile-kmp-max-adapters" to "AppLovin MAX mediation adapter for Prebid Mobile KMP (Android).",
    "prebid-mobile-kmp-compose" to "Compose Multiplatform composables for Prebid Mobile KMP: banners, native ads, interstitials and rewarded ads (Android and iOS).",
)

// LICENSE and NOTICE (the Prebid.org attribution) go into META-INF of every published archive: the AARs, the
// sources and javadoc jars and the Kotlin metadata jar.
val legalFiles = listOf(rootProject.file("LICENSE"), rootProject.file("NOTICE"))
// org.gradle.jvm.tasks.Jar: Kotlin's sources jars are of that type, and the other jars extend it.
tasks.withType<org.gradle.jvm.tasks.Jar>().configureEach { metaInf { from(legalFiles) } }
tasks.withType<Zip>().matching { it !is org.gradle.jvm.tasks.Jar && it.name.startsWith("bundle") && it.name.endsWith("Aar") }.configureEach {
    from(legalFiles) { into("META-INF") }
}

afterEvaluate {
    val publishing = the<PublishingExtension>()
    val multiplatform = plugins.hasPlugin("org.jetbrains.kotlin.multiplatform")
    if (!multiplatform) {
        // An Android library: its release variant (see `publishing { singleVariant("release") }` in its build file).
        publishing.publications.register<MavenPublication>("release") {
            from(components["release"])
            artifactId = project.name
        }
    }

    publishing.publications.withType<MavenPublication>().configureEach {
        // Maven Central wants a javadoc jar next to every artifact. Kotlin code has none, so each publication gets an
        // empty one of its own (a shared one would make the signing tasks write the same file).
        val pub = name
        artifact(tasks.register<Jar>("${pub}JavadocJar") {
            archiveClassifier.set("javadoc")
            archiveBaseName.set("${project.name}-$pub")
        })
        pom {
            name.set(artifactId)
            description.set(descriptions.getValue(project.name))
            url.set(repoUrl)
            licenses {
                license {
                    name.set("The Apache License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                }
            }
            developers {
                developer {
                    id.set("thanhhaidev")
                    name.set("thanhhaidev")
                    url.set("https://github.com/thanhhaidev")
                }
            }
            scm {
                url.set(repoUrl)
                connection.set("scm:git:$repoUrl.git")
                developerConnection.set("scm:git:ssh://git@github.com/thanhhaidev/prebid-mobile-kmp.git")
            }
        }
    }

    publishing.repositories {
        maven {
            name = "staging"
            url = uri(rootProject.layout.buildDirectory.dir("staging-deploy"))
        }
    }

    val key = providers.environmentVariable("SIGNING_KEY").orNull
    if (!key.isNullOrBlank()) {
        the<SigningExtension>().apply {
            useInMemoryPgpKeys(key, providers.environmentVariable("SIGNING_PASSWORD").orNull ?: "")
            sign(publishing.publications)
        }
    }
}
