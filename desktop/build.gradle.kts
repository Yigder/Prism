import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("multiplatform") version "2.4.21" apply false
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
    id("org.jetbrains.compose") version "1.12.2"
}
kotlin { jvmToolchain(21) }
// Canonical portable Kotlin sources are compiled from the same tracked files as Android.
// A generated build-directory view preserves existing package/internal visibility and keeps the
// desktop Gradle build independent of the Android Gradle plugin, SDK and resources.
val portableSourcePaths = file("PORTABLE-SOURCES.txt").readLines().filter { it.isNotBlank() }
val canonicalRoot = rootProject.layout.projectDirectory.dir("../app/src/main/java/com/prism/music")
val portableKotlinDir = layout.buildDirectory.dir("generated/prismPortable/kotlin")
val syncPrismPortableSources by tasks.registering(Sync::class) {
    from(canonicalRoot) {
        portableSourcePaths.forEach { include(it) }
        into("com/prism/music")
    }
    into(portableKotlinDir)
    doFirst {
        portableSourcePaths.forEach { path ->
            check(canonicalRoot.file(path).asFile.isFile) { "Missing canonical Prism source: $path" }
            check(!file("src/main/kotlin/com/prism/music/$path").exists()) { "Duplicate portable source: $path" }
        }
    }
}
kotlin {
    sourceSets.named("main") { kotlin.srcDir(portableKotlinDir) }
}
tasks.named("compileKotlin") { dependsOn(syncPrismPortableSources) }
dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.animation)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.0")
    implementation("org.xerial:sqlite-jdbc:3.51.3.0")
    implementation("org.jsoup:jsoup:1.23.2")
    implementation("net.java.dev.jna:jna-platform:5.17.0") // Windows DPAPI; no portable credentials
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
    from("../app/src/main/res/drawable-nodpi/prism_glass_icon_dark_legacy.png") { into("tray") }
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
