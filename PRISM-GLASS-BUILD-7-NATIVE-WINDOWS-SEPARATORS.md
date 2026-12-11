# Prism Glass v1.0.6 (7) — Native Windows playback and universal inset separators

**Development source revision, NOT complete Windows parity or a verified release.** Based on the latest platform-separated Build 7 source (SHA-256 `33e94a32d3ed0c1ce3fe03326c14ded8866e6152ba63287edc9ae0027c8729cb`). Version and Android application ID retained. Android changes are limited to the explicitly authorized inset separator UI. The Android Gradle files, signing, workflow, database, provider/authentication and playback/DSP code are byte-identical. The independent Windows workflow must be replaced to build the new C++ native library. No live dependency on Android source in the desktop build.

## Android and Windows inset separators

Both platform trees have independent reusable `InsetSeparator.kt` and `InsetSeparatorPolicy.kt` implementations. The draw modifier paints inside existing row bounds, not a new layout child. The 0.5 dp nominal rule rounds to whole physical pixels with at least one pixel. Contrast uses neutral black at 10% on backgrounds above .35 linear luminance, neutral white at 12% otherwise. Collection song rows use the collection background palette; ordinary rows use their page/surface color, player queue uses its dark player surface assumption. This is semantic background contrast, not sampled final GPU pixels. Start/end are pixel-rounded and RTL-aware. Fixed layout-specific insets follow the existing track-number, artwork, selection and drag-handle geometry. Settings groups reuse existing measured row boundary/inset data and draw with the same rule. Section owners explicitly suppress final lines; existing line branches are centralized to avoid duplicates. Existing alternating-row preferences are retained. Artwork grids and horizontal shelves/carousels are not modified.

| Area | Implementation / caveat |
|---|---|
| Android song rows, album/single, playlists, mixes | Common SongRow/SongRowLayout + collection sections and reordered rows; existing title-only albums and artist-bearing mixed lists preserved. |
| Android artist tracks, Explore, library, folders, search, downloads, local music, uploads | Explicit section boundary flags in existing vertical rows and lists; existing metadata/actions intact. |
| Android podcasts, history, Replay, saved songs, duplicate groups | Shared rule at relevant row bounds. |
| Android queue | Explicit final-row handling including reordered displayed slots, line follows row modifier; selection and swipe paths retained. |
| Android grouped settings | Existing measured group layout and icon inset, same shared draw routine. |
| Windows | Existing catalogue search, collection, song, local library, history/favorites/downloads, playlists, queue and glass-setting sliders use independent modifier; no newly added missing screen solely for a separator. |
| Coverage limits | No exhaustive visual audit of bespoke rows, rare panels or all accessibility text sizes. Some custom variable-width rank labels (Replay) use the normal intended inset, so very wide labels may need a measured inset. Desktop custom UI and missing desktop features cannot be called universally covered. No physical-device checks of rendered pixels, row touch targets, swipe/reorder behavior or contrast transitions. |

No intentional row-height increase, reduced touch target or metadata change. Desktop glass slider grouping preserves its internal layout but grouping may alter spacing inherited from the outer Column; actual visuals unverified. The last divider is suppressed in explicit section-owned lists; standalone/legacy preview behavior retained for compatibility.

## Windows native implementation

- Removed JavaFX `LocalPlayback.kt` and JavaFX dependencies. `DesktopPlayerConnection.kt` is the current state owner. It resolves existing public streams/local files and drives a single FFmpeg decoder, DSP and native output worker. Generation checks prevent stale results publishing or unpausing the previous sink. Existing queue/session persistence retained and per-song pitch settings added, including portable preference values. Speed/pitch adjustments reload from the current position; seamless adjustment under playback is not proven.
- `audio/FfmpegDecoder.kt`: JavaCV wrapper over JavaCPP FFmpeg, packed float stereo at 48 kHz, timestamps, seek and reusable caller PCM array. Real Windows decode/resampling/seek compatibility remains uncompiled and untested; encoder padding, hardware-latency compensated clock, video decoding, cancellation of blocked native I/O, format changes, media-device recovery and exact stream boundary behavior are incomplete.
- `native/bridge.cpp`, `PcmRing.hpp`, `audio/NativeAudio.java`, `audio/PcmOutput.kt`: miniaudio WASAPI output with bounded 16,384-frame ring, native consumer-only callback, zero-fill on underrun, atomic gain/pause/counters; producer JNI copies PCM. Sonic C performs independent speed/pitch in source. DPAPI current-user encryption/decryption primitive present, not yet connected to provider sign-in. Output currently opens the default endpoint; no device enumeration/selection or automatic recovery. Output clock is consumed frames scaled by tempo, not measured device latency. One decoder/stream at a time; no gapless/dual mixer.
- `audio/PrismDspChain.kt` and frozen/adapted `com/prism/music/playback`: original normalization, parametric/headphone EQ and spatial processing connected before Sonic, worker-side settings and PCM processor lifecycle. Manual gain and EQ controls do not equal full Android loudness analysis, effects, preset library or UI. Shift/sample alignment, transition decisions, energy/key/shape/downmix, skip rules, FFT and Spleeter sources copied/adapted, but transition mixer and neural pipeline NOT connected. ONNX Runtime dependency is present; no verified model retrieval, inference, CUDA/WinML, stem processing or Karaoke. No fake or disabled feature controls masquerading as complete implementations.
- Frozen desktop snapshot checksums updated; independent Windows Gradle root. JavaCV 1.5.12, JavaCPP 1.5.12, FFmpeg 7.1.1-1.5.12, miniaudio 0.11.26, Sonic release-0.2.0 and ONNX Runtime 1.22.0 pinned. Native dependency and license review preliminary (`desktop/NATIVE-DEPENDENCIES.md`); no redistributed binary or model included. Exact dependency/ABI compatibility and notices need validation.

## Feature manifest and acceptance status

| Feature | Source implementation / missing | Relevant file or test |
|---|---|---|
| Local/public streaming | Decoder/source resolution connected; uncompiled and runtime unverified | DesktopCatalog.kt, FfmpegDecoder.kt, DesktopPlayerConnection.kt; NativePcmTest.decodeAndSeekWave |
| PCM output | Native ring compiled on Linux; Windows WASAPI JNI not compiled or heard | native/PcmRing.hpp, bridge.cpp, ring_test.cpp |
| Independent speed and pitch | Sonic JNI and saved settings connected; Windows frequency/duration tests added but not run | PcmOutput.kt, NativePcmTest.sonicPitchAndSpeedHaveIndependentDurationAndFrequency |
| Normalization, EQ, spatial | Portable processing chain connected; JVM fixtures for normalization/EQ/FFT passed; actual audio output and spatial response unverified | PrismDspChain.kt, DesktopPcmProcessor.kt, NativeDspRegression.kt |
| Accurate seek, buffering and recovery | Basic decode seek, prebuffer, generation checks; no complete cancellation/device recovery/latency clock | DesktopPlayerConnection.kt, NativePcmTest |
| Queue, repeat, shuffle, saved state | Existing basic queue and session path adapted; advanced queue rules, undo, autoplay, DJ, sleep timer incomplete | DesktopSession.kt, DesktopPlayerConnection.kt, Main.kt |
| Gapless/crossfade/AutoMix/DJ | Missing integrated dual-stream playback; copied planning and transition processors are not functional parity | MixMoves.kt, TransitionFx.kt, DesktopMixPolicy.kt, ShiftProcessor.kt |
| Neural Karaoke | Portable FFT/Spleeter/StemStore sources and dependency only; model/inference/processing integration missing | playback/sing; FFT fixture only |
| Database/preferences | Existing desktop SQLite/JSON retained; no Room JVM, DataStore or complete transactional migration | DesktopStore.kt, DesktopLibrary.kt |
| Backup | Existing limited portable library merge, added pitch values; no full transactional cross-platform round trip | DesktopBackup.kt |
| YouTube public catalogue, search, discovery, basic Artist/Album/Playlist/Podcasts | Existing desktop portions retained, limited and unverified | DesktopCatalog.kt, CatalogPage.kt, frozen innertube files |
| Authenticated YouTube, GraalJS, stream retry/cache parity | Missing, no bypass or credentials bundled | Existing catalogue/public resolver only |
| Spotify, authorized Canvas, video | Missing | No desktop provider/video port |
| Lyrics | Existing plain/line-synced limited support; other providers/styles/translation/editor missing | existing desktop lyrics files |
| Downloads/local metadata/history/playlists | Existing basic functionality; full local album/artist metadata, smart/folder playlists, offline/download management incomplete | DesktopCatalog.kt, DesktopLibrary.kt, Main.kt |
| Other original engines | Replay, Rewind, recommendations/mixes parity, recognition, Last.fm, Discord, Cast/UPnP/remote/listen-together/handoff, RSS and persistent job scheduling incomplete/missing | Not completed |
| Windows system integration | DPAPI primitive only added; SMTC, hardware keys, device selection, sleep/resume, native media/tray controls and associations incomplete | bridge.cpp; DPAPI test added not run |
| Full desktop screen/settings parity | Missing; existing limited desktop UI retained, added audio controls and separators | Main.kt, CatalogPage.kt |
| Glass/artwork | Existing Haze and official defaults unchanged; full adaptive artwork/scroll effects and verified optical parity incomplete | Existing desktop Glass renderer |
| Native installers | Workflow configured to CMake build/test/install then Gradle test/MSI/EXE/portable; no packages generated here | .github/workflows/build-windows.yml |

## Animation coverage

Existing desktop sidebar/pinning/reflow, panel transitions, basic catalogue transitions and direct resize are retained in source; not reverified. Shared artwork transitions, Cover Flight, Search morph, mini-player geometry, complete adaptive artwork, popup/menu and reversible motion parity are missing/incomplete. New separators are row-local draw operations, not competing animations. Android motion and predictive Back code unchanged except row drawing and section flags. No 120 Hz claim.

## Validation actually performed

- Native C++ ring compiled on Linux; CTest passed wrap/full/empty/zero-fill and 200,000 concurrent stereo frames. Not a Windows audio test.
- Portable JVM DSP source compilation succeeded; actual PCM normalization/EQ/bypass/per-song gain fixtures (48,000 frames each), FFT round trip passed. Does not test FFmpeg, Sonic, ONNX or WASAPI.
- Independent separator policy comparison: 13,525 assertions covering density, luminance and section boundaries. Not actual UI rendering or per-row geometry validation.
- Java JNI declarations compiled with javac. C++ Windows bridge and Java/Kotlin interop not compiled here.
- Kotlin PSI syntax: 1,531 KT/KTS files, zero syntax errors; not type checking.
- Windows-specific generated WAV decode/seek, Sonic duration/frequency and DPAPI tests added, NOT executed. No actual Windows workflow run, package smoke test, online account/stream tests, UI rendering, restore roundtrip or performance measurements.
- Both Gradle invocations blocked at distribution download (`UnknownHostException: services.gradle.org`). Android/Windows compilation and Gradle unit/instrumentation tests not completed. No APK, MSI, EXE or portable binary built.
- Baseline archive integrity, protected Android comparison, exact modified-file inventory, archive CRC and numbered reassembly checked.

## Install/build

Replace all three numbered source parts together (or every part if count changes). Keep Android workflow and signing secrets. Replace `.github/workflows/build-windows.yml` with the separately supplied revision: it builds the x64 native bridge, tests, installs it into the desktop resources, then invokes Gradle tests and packaging. It must actually pass on Windows before installing/distributing. The desktop project remains independent and uses its installed Gradle; root Android wrapper remains alone. See `desktop/BUILD.md`. This source is a meaningful native audio migration, not the completed Windows application requested. Missing ordinary features are implementation gaps, not OS limitations.

## Exact file inventory

26 modified, 38 added (including this report), 1 removed, 2054 byte-identical baseline entries.

### Modified
- `.github/workflows/build-windows.yml`
- `app/src/main/java/com/prism/music/ui/components/Components.kt`
- `app/src/main/java/com/prism/music/ui/player/PlayerQueue.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/DuplicatesSheet.kt`
- `app/src/main/java/com/prism/music/ui/screens/ExploreScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/LibraryFolders.kt`
- `app/src/main/java/com/prism/music/ui/screens/LibraryScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/LibrarySearchScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/LocalMusicScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/PodcastsScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/ReplayScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/SavedWhilePlayingScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/UploadsScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/SettingsGroup.kt`
- `desktop/BUILD.md`
- `desktop/PORTABLE-SNAPSHOT.md`
- `desktop/PORTABLE-SNAPSHOT.sha256`
- `desktop/build.gradle.kts`
- `desktop/src/main/kotlin/com/prism/desktop/CatalogPage.kt`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopBackup.kt`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopCatalog.kt`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopSession.kt`
- `desktop/src/main/kotlin/com/prism/desktop/Main.kt`

### Added
- `app/src/main/java/com/prism/music/ui/components/InsetSeparator.kt`
- `app/src/main/java/com/prism/music/ui/components/InsetSeparatorPolicy.kt`
- `desktop/NATIVE-DEPENDENCIES.md`
- `desktop/native/CMakeLists.txt`
- `desktop/native/PcmRing.hpp`
- `desktop/native/bridge.cpp`
- `desktop/native/ring_test.cpp`
- `desktop/src/main/java/com/prism/desktop/audio/NativeAudio.java`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopPlayerConnection.kt`
- `desktop/src/main/kotlin/com/prism/desktop/InsetSeparator.kt`
- `desktop/src/main/kotlin/com/prism/desktop/InsetSeparatorPolicy.kt`
- `desktop/src/main/kotlin/com/prism/desktop/audio/FfmpegDecoder.kt`
- `desktop/src/main/kotlin/com/prism/desktop/audio/PcmOutput.kt`
- `desktop/src/main/kotlin/com/prism/desktop/audio/PrismDspChain.kt`
- `desktop/src/main/kotlin/com/prism/music/data/prefs/CrossfadeCurve.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/DesktopMixPolicy.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/DesktopPcmProcessor.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/Downmix.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/Energy.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/MixMoves.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/MusicKey.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/NormalizerProcessor.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/ParametricEq.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/ParametricEqProcessor.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/PlayedOut.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/ShiftProcessor.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/SkipFadeRules.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/SongShape.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/SpatialAudioProcessor.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/TransitionFx.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/sing/Fft.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/sing/SingPace.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/sing/Spleeter.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/sing/StemStore.kt`
- `desktop/src/test/kotlin/com/prism/desktop/NativePcmTest.kt`
- `desktop/tools/InsetSeparatorRegression.kt`
- `desktop/tools/NativeDspRegression.kt`
- `PRISM-GLASS-BUILD-7-NATIVE-WINDOWS-SEPARATORS.md`

### Removed
- `desktop/src/main/kotlin/com/prism/desktop/LocalPlayback.kt`
