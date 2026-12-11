import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
    id("org.jetbrains.compose") version "1.12.2"
}
kotlin { jvmToolchain(21) }
// All portable sources are frozen in this independent desktop source root.
// No Android source or resource paths are consulted during a desktop build.
dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.animation)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.0")
    implementation("org.xerial:sqlite-jdbc:3.51.3.0")
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.5")
    implementation("dev.chrisbanes.haze:haze:2.2.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.2.0")
    implementation("dev.chrisbanes.haze:haze-glass:2.2.0")
    // Native media: pin the JavaCV wrapper and only the FFmpeg / JavaCPP Windows x64 binaries.
    implementation("org.bytedeco:javacv:1.5.12") { isTransitive = false }
    implementation("org.bytedeco:javacpp:1.5.12")
    runtimeOnly("org.bytedeco:javacpp:1.5.12:windows-x86_64")
    implementation("org.bytedeco:ffmpeg:7.1.1-1.5.12")
    runtimeOnly("org.bytedeco:ffmpeg:7.1.1-1.5.12:windows-x86_64")
    implementation("com.microsoft.onnxruntime:onnxruntime:1.22.0")
    testImplementation(kotlin("test"))
}
// CI installs the CMake-produced DLL and source notices into this independent resource directory.
sourceSets { named("main") { resources.srcDir(project.layout.buildDirectory.dir("generated/prismNative")) } }
tasks.processResources {
    doFirst {
        if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
            check(layout.buildDirectory.file("generated/prismNative/native/prism_audio.dll").get().asFile.isFile) {
                "Build the x64 native audio bridge before packaging (see desktop/BUILD.md)."
            }
        }
    }
}
compose.desktop {
    application {
        mainClass = "com.prism.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Prism Glass"
            packageVersion = "1.0.6"
            vendor = "Jared Alasa-as"
            description = "Prism Glass desktop music player (development port)"
            includeAllModules = true
            windows { menuGroup = "Prism Glass"; shortcut = true; dirChooser = true; upgradeUuid = "30b9ed46-50ba-4de4-9a19-bd3772d47ac7" }
        }
    }
}
