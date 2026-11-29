// Platform-neutral player logic: controller, sources, plugins, library, storage.
// Plain Java consumed by the desktop JVM host and dexed into Android, so it carries
// no UI, rendering or Skia dependency. Ported to commonMain later.
plugins {
    `java-library`
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(21) }
}

tasks.withType<JavaCompile>().configureEach {
    // Android dexes this module.
    options.release = 17
    options.encoding = "UTF-8"
}

dependencies {
    // The plugin runtime is a public subsystem of the core.
    api(libs.rhino)
    // Android picks okhttp's Android variant from its Gradle module metadata.
    api(libs.okhttp)
    implementation(libs.gson)
    // Pure-Java QR encoding for the netease login dialog.
    implementation(libs.zxing.core)
    // The bundled PingFang SC faces ship XZ-compressed.
    implementation(libs.xz)
    // Shared strict line and extended-grapheme rules for both lyric hosts.
    api(libs.icu4j)
    testImplementation(libs.junit)
}
