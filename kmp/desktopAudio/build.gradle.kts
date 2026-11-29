// Build desktop-only JNI libraries for miniaudio output and local FFmpeg decoding.
// Each desktop artifact carries the native libraries for its host OS.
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
    inputs.files(
        nativeSource.file("CMakeLists.txt"),
        nativeSource.file("FFmpeg.cmake"),
        nativeSource.file("FFmpeg-NOTICE.txt"),
    )
    inputs.property("msys2Root", providers.environmentVariable("QPLAYER_MSYS2_ROOT").orElse(""))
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
    inputs.files(nativeBuild.map { directory ->
        directory.asFileTree.matching {
            include(
                "**/libqplayeraudio.so", "**/libqplayeraudio.dylib", "**/qplayeraudio.dll",
                "**/libqplayerffmpeg.so", "**/libqplayerffmpeg.dylib", "**/qplayerffmpeg.dll",
                "ffmpeg/install/lib/*.so.*", "ffmpeg/install/lib/*.*.dylib", "ffmpeg/install/bin/*.dll",
                "ffmpeg/ffmpeg-libraries.txt", "ffmpeg/FFmpeg-build-args.txt", "ffmpeg/source/COPYING.LGPLv2.1",
            )
        }
    })
    inputs.file(nativeSource.file("FFmpeg-NOTICE.txt"))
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
