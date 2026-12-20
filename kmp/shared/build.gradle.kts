plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

compose.resources {
    packageOfResClass = "dev.t1m3.qplayer.app.resources"
    publicResClass = false
}

kotlin {
    jvmToolchain(21)

    android {
        namespace = "dev.t1m3.qplayer.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 26
        // Compose resources in this KMP library must be merged into the Android app's assets.
        androidResources.enable = true
    }

    jvm("desktop")

    // Declared so commonMain stays free of JVM APIs. Kotlin/Native iOS
    // compilation needs a macOS host; other hosts skip these targets.
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.ui)
            api(libs.miuix.ui)
            api(libs.miuix.icons)
            api(libs.miuix.blur)
            api(libs.kotlinx.coroutines.core)
            // ByteArray.decodeToImageBitmap for covers the core hands over as bytes.
            implementation(libs.compose.components.resources)
            // CoverImage: Coil 3 loads local paths and URLs. Each platform adds a network fetcher.
            implementation(libs.coil.compose)
            // Today's local date for the home daily hero.
            implementation(libs.kotlinx.datetime)
        }

        // Android and desktop share the JVM player core until it is ported to
        // commonMain. Only this source set may touch PlayerController.
        val jvmShared = create("jvmShared") {
            dependsOn(commonMain.get())
            dependencies {
                api(project(":core"))
                api(project(":tempera"))
                implementation(libs.gson)
                implementation(libs.miuix.shader)
                // Preserve provider CDN queries. Ktor rewrites the compound query
                // used by NetEase scene covers, which the CDN rejects with HTTP 400.
                implementation(libs.coil.network.okhttp)
            }
        }
        androidMain {
            dependsOn(jvmShared)
        }
        getByName("desktopMain") {
            dependsOn(jvmShared)
        }
        getByName("desktopTest").dependencies {
            implementation(libs.junit)
            // Skiko natives so render tests can shape text and draw offscreen.
            implementation(compose.desktop.currentOs)
        }
        val iosMain = create("iosMain") {
            dependsOn(commonMain.get())
            dependencies {
                implementation(libs.coil.network.ktor3)
                implementation(libs.ktor.client.darwin)
            }
        }
        iosArm64Main { dependsOn(iosMain) }
        iosSimulatorArm64Main { dependsOn(iosMain) }
    }
}
