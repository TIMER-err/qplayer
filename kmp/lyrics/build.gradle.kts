// Lyric page renderers (row renderer, fluid backdrop, liquid glass, Tempera) drawing
// with Skiko's org.jetbrains.skia, the Skia binding Compose Desktop already ships.
// Desktop JVM only; Android and iOS draw lyrics with their own Compose canvas later.
//
// The renderers are Java. Kotlin compiles only SkiaInterop.kt: Skiko's matrix types
// are Kotlin value classes, so every API taking one is name-mangled and unreachable
// from Java.
plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(21) }
}

kotlin {
    jvmToolchain(21)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

// Skiko's runtime jar carries the native library for one OS/arch.
val hostOs = System.getProperty("os.name").lowercase()
val hostArm = System.getProperty("os.arch").let { it == "aarch64" || it == "arm64" }
val skikoRuntime = when {
    hostOs.contains("win") -> "windows-x64"
    hostOs.contains("mac") -> if (hostArm) "macos-arm64" else "macos-x64"
    else -> if (hostArm) "linux-arm64" else "linux-x64"
}

dependencies {
    api(project(":core"))
    api(libs.skiko.awt)
    implementation(libs.icu4j)
    // The bundled PingFang SC faces are stored XZ-compressed.
    implementation(libs.xz)
    testImplementation(libs.junit)
    testRuntimeOnly("org.jetbrains.skiko:skiko-awt-runtime-$skikoRuntime:${libs.versions.skiko.get()}")
}
