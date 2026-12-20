import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
}

apply(from = rootProject.file("gradle/publishing.gradle.kts"))

val generatedVersionDir = layout.buildDirectory.dir("generated/prebidVersion/commonMain/kotlin")
val generateVersion by tasks.registering {
    val sdkVersion = project.property("VERSION_NAME") as String
    val prebidMobileVersion = project.property("PREBID_MOBILE_VERSION") as String
    val outDir = generatedVersionDir
    inputs.property("sdkVersion", sdkVersion)
    inputs.property("prebidMobileVersion", prebidMobileVersion)
    outputs.dir(outDir)
    doLast {
        val file = outDir.get().file("org/prebid/mobile/BuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package org.prebid.mobile
            |
            |internal object BuildInfo {
            |    const val SDK_VERSION: String = "$sdkVersion"
            |    const val PREBID_MOBILE_VERSION: String = "$prebidMobileVersion"
            |}
            |""".trimMargin()
        )
    }
}

// The OM SDK JS service, compiled into Kotlin so both platforms inject the same script into HTML creatives.
// Plain string literals (a raw string would expand `$`), in chunks under the JVM's 64 KB constant limit.
val omsdkJs = rootProject.file("third_party/omsdk/omsdk-1.4.1.js")
val generatedOmsdkDir = layout.buildDirectory.dir("generated/omsdkJs/commonMain/kotlin")
val generateOmsdkJs by tasks.registering {
    val source = omsdkJs
    val outDir = generatedOmsdkDir
    inputs.file(source)
    outputs.dir(outDir)
    doLast {
        fun escape(text: String) = buildString {
            for (c in text) when {
                c == '\\' -> append("\\\\")
                c == '"' -> append("\\\"")
                c == '$' -> append("\\$")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c.code < 0x20 || c.code > 0x7e -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        val chunks = source.readText().chunked(8_000).map { "\"${escape(it)}\"" }
        val file = outDir.get().file("org/prebid/mobile/internal/measurement/OmsdkJs.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            buildString {
                appendLine("package org.prebid.mobile.internal.measurement")
                appendLine()
                appendLine("/** Generated from third_party/omsdk/omsdk-1.4.1.js: the OM SDK JS service. */")
                appendLine("internal object OmsdkJs {")
                appendLine("    val script: String by lazy {")
                appendLine("        buildString {")
                chunks.forEach { appendLine("            append($it)") }
                appendLine("        }")
                appendLine("    }")
                appendLine("}")
            },
        )
    }
}

// OMSDK_Prebidorg.xcframework slice for each iOS target.
val omsdkXcframework = rootProject.file("third_party/omsdk/ios/OMSDK_Prebidorg.xcframework")
fun omsdkSlice(device: Boolean) = omsdkXcframework.resolve(if (device) "ios-arm64" else "ios-arm64_x86_64-simulator")

kotlin {
    explicitApi()

    androidTarget {
        publishLibraryVariants("release")
        @OptIn(ExperimentalKotlinGradlePluginApi::class)
        compilerOptions { jvmTarget.set(JvmTarget.JVM_1_8) }
    }

    val xcf = XCFramework("PrebidMobileKMP")
    listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach { target ->
        val slice = omsdkSlice(device = target.name == "iosArm64")
        target.compilations.getByName("main").cinterops.create("omsdk") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/omsdk.def"))
            compilerOpts("-F${slice.absolutePath}")
        }
        // Test executables link the dynamic framework and find it where it is (the simulator sees the Mac's files).
        target.binaries.all {
            linkerOpts("-F${slice.absolutePath}", "-framework", "OMSDK_Prebidorg", "-rpath", slice.absolutePath)
        }
        target.binaries.framework {
            baseName = "PrebidMobileKMP"
            isStatic = true
            xcf.add(this)
        }
    }

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain {
            kotlin.srcDir(generateVersion)
            kotlin.srcDir(generateOmsdkJs)
            dependencies {
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        androidMain.dependencies {
            implementation(libs.kotlinx.coroutines.android)
            implementation(files(rootProject.file("third_party/omsdk/android/omsdk-android-1.4.1.jar")))
        }
    }

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        // @ObjCName gives public types the native iOS SDK's Objective-C names (`Prebid`, `BannerAdUnit`).
        optIn.add("kotlin.experimental.ExperimentalObjCName")
    }
}

// The simulator iOS tests run on: `-PiosSimulator="iPhone 16"` (CI picks one its Xcode has), else Kotlin's default.
providers.gradleProperty("iosSimulator").orNull?.let { simulator ->
    tasks.withType<KotlinNativeSimulatorTest>().configureEach { device.set(simulator) }
}

android {
    namespace = "org.prebid.mobile.kmp"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    testOptions.unitTests.isReturnDefaultValues = true
    // Java tests (the SDK called the way Java apps written for prebid-mobile-android call it).
    sourceSets["test"].java.srcDir("src/androidUnitTest/java")
}
