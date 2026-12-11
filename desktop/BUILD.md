# Standalone Windows build

Use JDK 21 and Gradle 9.7.0 (the independent Windows CI installs both). From this directory, run `gradle test packageMsi packageExe createDistributable`. The desktop directory contains its own settings, build configuration and license. Keep it within the full Prism Glass checkout: the allowlisted canonical Kotlin sources are read from the adjacent app source tree. No Android SDK or Android Gradle plugin is needed. The existing Android workflow discovers a single `gradlew`, so no second wrapper script is added to the repository; the Windows workflow uses installed Gradle. The produced installers bundle the JVM when packaging succeeds.

## Native Windows playback revision

The JavaFX backend is removed. On Windows x64 with Visual Studio C++ build tools, CMake, Git, JDK 21 and Gradle 9.7.0, run from `desktop` (PowerShell):

```powershell
cmake -S native -B native-build -A x64
cmake --build native-build --config Release --parallel
ctest --test-dir native-build -C Release --output-on-failure
cmake --install native-build --config Release --prefix "$PWD/build/generated/prismNative"
gradle test packageMsi packageExe createDistributable --no-daemon --stacktrace
```

The revised workflow does these steps; replace the repository's Windows YAML only. The Android workflow is unchanged. Keep the generated DLL and native source notices on the classpath; the Windows x64 JavaCPP/FFmpeg runtime is resolved by Gradle. Windows builds require internet for dependency retrieval. Do not distribute the output until the actual Windows build, decoder/Sonic/DPAPI tests, playback/device tests and license audit pass. The current single-stream implementation is not a full replacement for Android's dual-stream mixing, neural, video and provider engines. Playlists and portable listening events use a versioned SQLite database with transactional legacy migration; desktop settings and ordered library collections use a separate versioned SQLite preferences database. Legacy desktop.properties is retained unchanged. Full Room Multiplatform parity is not yet implemented. `tools/NativeDspRegression.kt` runs the adapted portable processors; `tools/InsetSeparatorRegression.kt` compares the two independent visual policies as a test only, not a runtime or Gradle dependency.
