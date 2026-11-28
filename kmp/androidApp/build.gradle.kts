plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    // A separate id installs beside the released QPlayer during the migration.
    namespace = "dev.t1m3.qplayer.android.kmp"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "dev.t1m3.qplayer.kmp"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "3.0.0-dev"
    }
    buildFeatures {
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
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
    // The overlay lyric window's Monet roles; the version miuix resolves for the app theme.
    implementation("com.materialkolor:material-color-utilities:6.0.0")
}
