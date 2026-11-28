import dev.nucleusframework.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.nucleus)
}

val appVersion = "3.0.0-dev"

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.nucleus.application)
    implementation(libs.nucleus.decorated.window.tao)
    implementation(libs.composenativetray)

    implementation(project(":desktopAudio"))
    // The Skia lyric page: renderer, fluid backdrop, Tempera.
    implementation(project(":lyrics"))
    // DesktopMetadataReader and the OS credential stores (Secret Service, Keychain, DPAPI).
    implementation(libs.jaudiotagger)
    implementation(libs.jna.platform)
}

// Build-only generator for the GraalVM metadata of our own dynamic interop (Gson
// models, JNA, jaudiotagger, Rhino); its output joins the main resources.
val nativeMetadata: SourceSet = sourceSets.create("nativeMetadata")
dependencies {
    "nativeMetadataImplementation"(libs.gson)
    "nativeMetadataImplementation"(libs.asm)
}
val generatedNativeMetadata = layout.buildDirectory.dir("generated/nativeMetadata")
val generateNativeMetadata by tasks.registering(JavaExec::class) {
    val appClasses = sourceSets.main.get().output.classesDirs
    val appRuntime = configurations.runtimeClasspath.get()
    inputs.files(appClasses, appRuntime)
    outputs.dir(generatedNativeMetadata)
    classpath = nativeMetadata.runtimeClasspath + appClasses + appRuntime
    mainClass = "dev.t1m3.qplayer.desktop.build.NativeMetadata"
    args("--output", generatedNativeMetadata.get().asFile.absolutePath)
}
sourceSets.main {
    resources.srcDir(files(generatedNativeMetadata).builtBy(generateNativeMetadata))
}

nucleus.application {
    mainClass = "dev.t1m3.qplayer.desktop.kmp.MainKt"
    jvmArgs += listOf("-Dqplayer.app.version=$appVersion")
    // `-Pqplayer.dataDir=<dir>` runs against an isolated profile instead of ~/.qplayer.
    providers.gradleProperty("qplayer.dataDir").orNull?.let { jvmArgs += "-Dqplayer.data.dir=$it" }

    nativeDistributions {
        targetFormats(TargetFormat.Deb, TargetFormat.Dmg, TargetFormat.Nsis)
        packageName = "QPlayer"
        packageVersion = "3.0.0"
        homepage = "https://github.com/TIMER-err/qplayer"
        linux {
            debMaintainer = "TIMER-err <timer@t1m3.dev>"
        }
    }

    graalvm {
        isEnabled = true
        imageName = "qplayer"
        // GBK and other legacy lyric encodings are decoded at run time.
        allCharsets = true
        maxHeapSize = "768m"
        buildArgs.addAll(
            "-Dqplayer.app.version=$appVersion",
            // Classes that touch natives or start threads must not run at build time.
            "--initialize-at-run-time=com.sun.jna,org.mozilla.javascript,dev.t1m3.qplayer",
        )
        // Nonstandard toolchains (e.g. Nix zlib): -Pqplayer.nativeLibraryPath=<libdir>
        providers.gradleProperty("qplayer.nativeLibraryPath").orNull?.let {
            buildArgs.add("-H:CLibraryPath=$it")
        }
    }
}

// Main.kt runs AWT headless, which loads only libawt, libawt_headless, libjava and
// libjvm. Nucleus copies the full AWT GUI set for Linux native images; drop the X11
// toolkit, JAWT, splash screen, sound, image codec and font manager libraries.
tasks.matching { it.name == "copyGraalvmAwtSoLibs" }.configureEach {
    (this as Copy).exclude(
        "libawt_xawt.so", "libjawt.so", "libsplashscreen.so", "libjsound.so",
        "libjavajpeg.so", "liblcms.so", "libmlib_image.so", "libfontmanager.so", "libfreetype.so",
        // Replaced by the native-image shim below.
        "libjava.so",
    )
}
// JAWT exists only for Skiko's AWT canvas; Tao renders without it.
tasks.matching { it.name == "copyGraalvmJawtToLib" }.configureEach { enabled = false }
// native-image writes 9 KB libjvm/libjava shims next to the image that satisfy
// libawt's links. Nucleus ships GraalVM's full HotSpot libjvm (28 MB) instead.
val nativeImageShims = layout.buildDirectory.dir("compose/tmp/main/graalvm/nativeCompile")
tasks.matching { it.name == "copyGraalvmJvmSo" }.configureEach {
    (this as Copy).apply {
        eachFile { if (file.parentFile.name == "server") exclude() }
        from(nativeImageShims) { include("libjvm.so", "libjava.so") }
    }
}
