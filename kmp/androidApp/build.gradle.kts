plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.t1m3.qplayer.android.kmp"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "dev.t1m3.qplayer"
        minSdk = 26
        targetSdk = 37
        // v2.3.1 shipped with versionCode 120. CI adds the release workflow run number.
        versionCode = 120 + providers.gradleProperty("qplayer.androidBuildNumber").map(String::toInt).orElse(1).get()
        versionName = providers.gradleProperty("qplayer.version").filter { it.isNotEmpty() }.orElse("3.1.0-dev").get()
    }
    buildTypes {
        debug {
            // Keep local KMP builds installable alongside the signed release.
            applicationIdSuffix = ".kmp"
        }
    }
    buildFeatures {
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets.getByName("main").assets.srcDir("../lyrics/src/main/resources/tempera/fonts")
    packaging {
        resources.excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/*.kotlin_module")
        jniLibs.useLegacyPackaging = true
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":tempera"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.media3.exoplayer)
    // Android-only host services, pinned here rather than in the shared catalog.
    // FileProvider (update APK), NotificationCompat, WindowInsetsControllerCompat.
    implementation("androidx.core:core:1.19.0")
    // MediaSessionCompat, the MediaStyle notification and MediaButtonReceiver behind
    // PlaybackService's lock-screen / notification / Bluetooth controls.
    implementation("androidx.media:media:1.7.0")
    // Native Lyricon (词幕) provider: syllable lyrics and play state for the status bar.
    implementation("io.github.proify.lyricon:provider:0.1.70")
    // The overlay and miuix 0.9.4 share this ABI. Version 6 removes DynamicScheme.Platform.
    implementation("com.materialkolor:material-color-utilities") {
        version { strictly("5.0.1") }
    }
}
