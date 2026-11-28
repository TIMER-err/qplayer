// Desktop audio: Java decoders feeding a miniaudio device through a small JNI
// library built from src/main/native for the host OS. Release builds run per OS,
// so each platform's artifact carries its own native library.
plugins {
    `java-library`
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(21) }
}

dependencies {
    api(project(":core"))
    implementation(libs.jlayer)
    implementation(libs.jaad)
    implementation(libs.jflac)
    testImplementation(libs.junit)
}

val nativeSource = layout.projectDirectory.dir("src/main/native")
val nativeBuild = layout.buildDirectory.dir("native-audio/cmake")
val nativeResources = layout.buildDirectory.dir("native-audio/resources")
// CMake's FindJNI reads JAVA_HOME; point it at the toolchain JDK, not the shell's.
val jdkHome = javaToolchains.launcherFor(java.toolchain).map { it.metadata.installationPath.asFile.absolutePath }

val configureNativeAudio by tasks.registering(Exec::class) {
    inputs.file(nativeSource.file("CMakeLists.txt"))
    outputs.file(nativeBuild.map { it.file("CMakeCache.txt") })
    environment("JAVA_HOME", jdkHome.get())
    commandLine(
        "cmake", "-S", nativeSource.asFile.absolutePath, "-B", nativeBuild.get().asFile.absolutePath,
        "-DCMAKE_BUILD_TYPE=Release",
        "-DCMAKE_INSTALL_PREFIX=" + nativeResources.get().dir("native-audio").asFile.absolutePath,
    )
}

// CMake tracks its own sources, so these always run and finish fast when nothing changed.
val buildNativeAudio by tasks.registering(Exec::class) {
    dependsOn(configureNativeAudio)
    commandLine("cmake", "--build", nativeBuild.get().asFile.absolutePath, "--config", "Release", "--parallel", "2")
}

val installNativeAudio by tasks.registering(Exec::class) {
    dependsOn(buildNativeAudio)
    outputs.dir(nativeResources)
    commandLine("cmake", "--install", nativeBuild.get().asFile.absolutePath, "--config", "Release")
}

sourceSets.main {
    resources.srcDir(files(nativeResources).builtBy(installNativeAudio))
}

tasks.test {
    // Opt-in decoder smoke tests on real 8-second tracks:
    // -Pqplayer.test.ogg=/path/track.ogg -Pqplayer.test.mp3=/path/track.mp3
    for (fixture in listOf("qplayer.test.ogg", "qplayer.test.mp3")) {
        providers.gradleProperty(fixture).orNull?.let { systemProperty(fixture, it) }
    }
}
