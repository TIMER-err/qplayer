import dev.nucleusframework.desktop.application.dsl.TargetFormat
import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.nucleus)
}

val appVersion = providers.gradleProperty("qplayer.version").filter { it.isNotEmpty() }.orElse("3.1.1-dev").get()
val macOs = System.getProperty("os.name").startsWith("Mac")

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.coil.compose)
    implementation(compose.desktop.currentOs)
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.nucleus.application)
    implementation(libs.nucleus.decorated.window.tao)
    implementation(libs.composenativetray)
    // Native Image provides these APIs itself; the desktop JVM never calls them.
    compileOnly(libs.graalvm.nativeimage)

    implementation(project(":desktopAudio"))
    // The Skia lyric page: renderer, fluid backdrop, Tempera.
    implementation(project(":lyrics"))
    // DesktopMetadataReader and the OS credential stores (Secret Service, Keychain, DPAPI).
    implementation(libs.jaudiotagger)
    implementation(libs.jna.platform)
    // The standalone WebView bridge parses its JavaScript envelopes.
    implementation(libs.gson)
    testImplementation(libs.junit)
}

val motionDecoder = configurations.create("motionDecoder")
val windowsHost = System.getProperty("os.name").startsWith("Windows")
val armHost = System.getProperty("os.arch") in setOf("aarch64", "arm64")
val decoderPlatform = when {
    windowsHost -> if (armHost) "win-arm64" else "win64"
    macOs -> if (armHost) "osxm1" else "osx64"
    else -> if (armHost) "linux-arm64" else "linux64"
}
dependencies.add(motionDecoder.name, "ws.schild:jave-nativebin-$decoderPlatform:4.2.0@jar")
tasks.processResources {
    from({ zipTree(motionDecoder.singleFile) }) {
        include("**/ffmpeg-*")
        eachFile { path = "motion-decoder/" + if (windowsHost) "ffmpeg.exe" else "ffmpeg" }
        includeEmptyDirs = false
    }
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
    mainClass = "dev.t1m3.qplayer.desktop.nativeimage.NativeMetadata"
    args("--output", generatedNativeMetadata.get().asFile.absolutePath)
}
sourceSets.main {
    resources.srcDir(files(generatedNativeMetadata).builtBy(generateNativeMetadata))
}

/**
 * Configures, builds and installs a CMake library (`cmake -S/-B`, `--build`, `--install`)
 * into [installDirectory]; only JDK headers are taken from [javaHome].
 */
abstract class CmakeLibrary @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputDirectory
    abstract val source: DirectoryProperty

    @get:Internal
    abstract val buildDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val installDirectory: DirectoryProperty

    @get:Input
    abstract val javaHome: Property<String>

    /** Windows: the unpacked Microsoft.Web.WebView2 SDK (else `WEBVIEW2_SDK` from the environment). */
    @get:Input
    @get:Optional
    abstract val webview2Sdk: Property<String>

    @TaskAction
    fun build() {
        val build = buildDirectory.get().asFile.absolutePath
        val install = installDirectory.get().asFile
        install.deleteRecursively()
        exec.exec {
            environment("JAVA_HOME", javaHome.get())
            webview2Sdk.orNull?.let { environment("WEBVIEW2_SDK", it) }
            commandLine(
                "cmake", "-S", source.get().asFile.absolutePath, "-B", build,
                "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_INSTALL_PREFIX=${install.absolutePath}",
            )
        }
        exec.exec { commandLine("cmake", "--build", build, "--config", "Release", "--parallel", "2") }
        exec.exec { commandLine("cmake", "--install", build, "--config", "Release") }
    }
}

// The Swing-free system WebView (WebKitGTK, WKWebView, WebView2) behind web login and
// plugin web scripts; DesktopNativeBrowser loads it from `native-webview/` in resources.
val nativeWebview = layout.buildDirectory.dir("generated/nativeWebview")
val buildNativeWebview by tasks.registering(CmakeLibrary::class) {
    source = layout.projectDirectory.dir("native/webview")
    buildDirectory = layout.buildDirectory.dir("webview-native")
    installDirectory = nativeWebview
    javaHome = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }
        .map { it.metadata.installationPath.asFile.absolutePath }
    providers.gradleProperty("qplayer.webview2Sdk").orNull?.let { webview2Sdk = it }
}
sourceSets.main {
    resources.srcDir(files(nativeWebview).builtBy(buildNativeWebview))
}

// The app version as a resource: a native image does not keep build-time `-D` system
// properties, so the running app reads its version from here (as the old host did).
val generatedVersion = layout.buildDirectory.dir("generated/version")
val generateVersionProperties by tasks.registering {
    val version = appVersion
    val output = generatedVersion
    inputs.property("version", version)
    outputs.dir(output)
    doLast {
        val file = output.get().file("version.properties").asFile
        file.parentFile.mkdirs()
        file.writeText("version=$version\n")
    }
}
sourceSets.main {
    resources.srcDir(files(generatedVersion).builtBy(generateVersionProperties))
}

nucleus.application {
    mainClass = "dev.t1m3.qplayer.desktop.kmp.MainKt"
    // `-Pqplayer.dataDir=<dir>` runs against an isolated profile instead of ~/.qplayer.
    providers.gradleProperty("qplayer.dataDir").orNull?.let { jvmArgs += "-Dqplayer.data.dir=$it" }

    nativeDistributions {
        targetFormats(TargetFormat.Deb, TargetFormat.AppImage, TargetFormat.Dmg)
        packageName = "QPlayer"
        packageVersion = appVersion.substringBefore('-')
        homepage = "https://github.com/TIMER-err/qplayer"
        linux {
            packageName = "qplayer"
            debMaintainer = "TIMER-err <timer@t1m3.dev>"
            iconFile.set(rootProject.layout.projectDirectory.file("../docs/icon.png"))
        }
    }

    graalvm {
        isEnabled = true
        imageName = "qplayer"
        // GBK and other legacy lyric encodings are decoded at run time.
        allCharsets = true
        maxHeapSize = "768m"
        buildArgs.addAll(
            // Classes that touch natives or start threads must not run at build time.
            "--initialize-at-run-time=com.sun.jna,org.mozilla.javascript,dev.t1m3.qplayer",
        )
        if (macOs) {
            // Write the runpath and omit local symbols when linking. Rewriting
            // __LINKEDIT in the packaged binary can fail after the SDK patch.
            buildArgs.addAll(listOf(
                "-H:NativeLinkerOption=-Wl,-rpath,@executable_path/.",
                "-H:NativeLinkerOption=-Wl,-x",
            ))
        }
        // Nonstandard toolchains (e.g. Nix zlib): -Pqplayer.nativeLibraryPath=<libdir>
        providers.gradleProperty("qplayer.nativeLibraryPath").orNull?.let {
            buildArgs.add("-H:CLibraryPath=$it")
        }
    }
}

// The native linker does both operations before Nucleus patches the SDK
// version and signs the bundle. Keep those packaging tasks enabled.
if (macOs) {
    tasks.matching { it.name == "fixGraalvmRpath" || it.name == "stripGraalvmBinary" }.configureEach {
        enabled = false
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

// These two empty JNI link shims have no dependencies or debug symbols to process.
// Rewriting them can produce a misaligned ELF segment rejected by the Linux loader.
tasks.matching { it.name == "fixGraalvmSoRpath" || it.name == "stripGraalvmSoLibs" }.configureEach {
    val tool = if (name == "fixGraalvmSoRpath") {
        listOf("patchelf", "--set-rpath", "\$ORIGIN")
    } else {
        listOf("strip", "--strip-debug")
    }
    val libraryDirectory = tasks.named<Copy>("copyGraalvmJvmSo").map { it.destinationDir }
    val command = listOf("bash", "-ec", """
        for library in ./*.so; do
            case "${'$'}library" in ./libjava.so|./libjvm.so) continue ;; esac
            "${'$'}@" "${'$'}library"
        done
    """.trimIndent(), name) + tool
    // Nucleus sets Exec's default command when it realizes the task.
    doFirst {
        (this as Exec).apply {
            workingDir(libraryDirectory)
            commandLine(command)
        }
    }
}
