# Prism Glass 1.0.6 (7) — large-screen refinement candidate

Baseline: Build 7 Native Windows & Inset Separators, exact concatenated SHA-256 `3ac5718307f559a46169e2372347043025880af4728b6f4a808468b08c84ed48`. This is a partial implementation, NOT the completed Windows port requested. No compiled APK/Windows package delivered. Independent Gradle roots retained. Android modifications limited to six authorized UI/geometry files. All other Android files, engines, settings, database, signing and APK workflow byte-identical. Desktop-only source and Windows workflow changes are isolated.

## Large-screen feature / animation manifest

| Requirement | Implementation and validation status | Files |
|---|---|---|
| Leading full-height sidebar | Edge-aligned structural Haze glass. Expanded width policy 240–300 dp; compact rail retained. Sidebar/pin progress controls reserved width. Tablet search affordance opens existing Search route (not an inline editable field); desktop editable search submits to online Search. Scrollable Library/playlist sections, settings/account entry on Android, settings on Windows. Existing available destinations only. Not rendered. | MainActivity.kt, desktop Main.kt, independent LargePanePolicy.kt |
| Supporting panes | Width animates with reserved main content space. Dock fraction approaches 1 when a 580 dp central pane fits, approaches 0 below 480 dp; overlay is used when insufficient width. Android reuses existing Queue/Lyrics and retains existing predictive dismiss handler. Desktop existing Now Playing/Queue/Lyrics and width controls retained. Tablet panel visibility requires >=840 dp; desktop >=620 dp. Not device tested. | MainActivity.kt, desktop Main.kt, LargePanePolicy.kt |
| Content viewport | Collection viewport measured inside rail and panel reservation. Compact phone retains original layout path. Mini-player/playback bar respects main-pane reservation. | WindowLayout.kt, MainActivity.kt, desktop Main.kt |
| Artist proportions | Wide hero bounded by 55% viewport target (180 dp minimum cap, 460 dp maximum cap); wide crop geometry adapts, scroll-driven blur and mirrored blending retained. Spotlight and Top Songs side by side where content >=720 dp. Existing cropping retained; not new subject detection. | ArtistScreen.kt, PrismaArtistArtwork.kt, LargePanePolicy.kt |
| Album loading and destination | Same measured pane width policy for loaded and loading tablet album layout. Side layout when landscape and pane >=700 dp. Desktop loading preview uses same heading component as loaded collection. Existing shared-element and Back paths retained; actual direct motion, rotation/retarget and palette timing unverified. | CollectionScreen.kt, PrismaArtistArtwork.kt, CatalogPage.kt |
| Coordinated animation | Existing rail/pin and panel progress drive layout reservation; section visibility transitions; desktop basic directional page transitions. Full shared artwork, Cover Flight, Search morph, selection and all menu/popup animations on Windows remain incomplete. Intermediate mobile geometry and cancellation behavior not verified on device. | MainActivity.kt, Main.kt, CatalogPage.kt |
| Artwork optical parity | Existing Android glass/hero rendering retained, desktop structural sidebar uses non-refractive Haze blur rather than giant lens; existing playback-bar optics unchanged. Desktop adaptive palettes, full immersive artwork and shared transitions remain incomplete. | Main.kt, existing optical sources |
| Preferences and inset separators | No modifications to existing settings, marker/default/reset or separator sources. Defaults 50/20/50/40/60 percent, menu 70%/15 dp and Standard contrast preserved. | Existing source |

## Windows PCM integration

| Requirement | Source status | Implementation |
|---|---|---|
| Two independently decoded streams | Added bounded asynchronous next-track predecoder; separate per-track decoder, DSP and Sonic state; cancellation/generation checks; ownership transfer | TrackPcm.kt, DesktopPlayerConnection.kt |
| Single native output clock | Existing miniaudio/WASAPI output; one ring retained across ready boundaries. Track changes scheduled by consumed output frames; source position incorporates playback rate and overlap. Does not yet account for all device latency/underruns/codec delay. | DesktopPlayerConnection.kt, PcmTransitions.kt |
| Gapless | Contiguous PCM enqueue when ready and crossfade off; ordinary drain/reopen fallback when preload unavailable. NOT guaranteed sample-accurate gapless for all codecs. | DesktopPlayerConnection.kt |
| Crossfade | Optional persistent desktop 0–10 seconds setting, bounded stereo tail and equal-power overlap with predecoded prefix, chunk-continuous gains. No advanced AutoMix claim. Setting changes apply as each stream is prepared. | Main.kt, PcmTransitions.kt, TrackPcm.kt, DesktopPlayerConnection.kt |
| DSP and independent pitch/speed | Existing normalization, EQ, spatial and Sonic path retained; independent DSP instance per stream. Previously ported but unconnected processors still not fully integrated. | existing PrismDspChain.kt, TrackPcm.kt |
| AutoMix, DJ, skip-blend, custom transitions | Incomplete: transition planning and sample-level alignment not wired into dual-stream output. | Existing portable algorithms |
| Silence trimming, meters, output taps, device recovery | Incomplete; no new implementation. | Existing backend |
| Neural Karaoke | Incomplete; no new model inference integration or stem alignment in playback. | Existing portable neural code |

## Remaining Windows parity gaps

- Room JVM / DataStore JVM migration, full transactional backup and schema parity remain incomplete. Existing desktop data retained.
- Authenticated InnerTube, personalized account library, sandboxed GraalJS, secure DPAPI session wiring, Spotify/authorized Canvas/video remain incomplete or missing. No bypasses added.
- Full lyrics providers and styles, translation, editors, smart library, local album/artist metadata, Replay/Rewind, recognition, Last.fm, Cast, Listen Together, Handoff, remote controls and persistent jobs remain incomplete. Existing public catalogue and basic online/local playback paths retained.
- Complete desktop screen/settings/player parity, mesh gradients, vinyl/cassette/video, adaptive artwork and motion parity not achieved.
- Windows SMTC, hardware keys, output-device selection, sleep/resume, tray/background controls and native integration incomplete. Prior native dependencies retained, no new native binaries bundled by this revision; CI builds the existing bridge.
- These are unfinished implementation requirements, not Windows OS limitations. No claim of 120 Hz or runtime performance.

## Actual validation

- Four Kotlin test methods executed directly against production `PcmTransitions.kt` and desktop `LargePanePolicy.kt`: stereo tail order across wrap/overflow, equal-power overlap endpoints/chunk continuity, consumed-frame clock, pane geometry. Passed. Same tests added to desktop Gradle test source.
- `DesktopPlayerConnection.kt`, `TrackPcm.kt` and `PcmTransitions.kt` type-checked with Kotlin 1.9 and coroutine library against temporary test-only I/O signature stubs. Passed after explicit `java.util.ArrayDeque` fix. Not actual native or app compilation; no stub is bundled.
- Kotlin PSI parsed 1,536 Kotlin/KTS files, zero syntax errors. Not Compose type checking.
- Windows workflow YAML parsed; new tests run in a separate CI gate before packaging. Actual CI not invoked here.
- Both Gradle commands failed before compilation downloading Gradle 9.8.0 (`UnknownHostException: services.gradle.org`). No full Android/Windows compilation, integration tests, native runtime playback, installer, visual, resize, Back gesture, backup or performance tests performed.
- Archive CRC, exact source comparison, numbered reassembly and protected file equality verified during packaging.

## Build instructions

Replace all numbered parts together. Android: existing manual APK workflow/signing unchanged. Windows: replace `.github/workflows/build-windows.yml` with supplied version. It builds the x64 native bridge, tests, compiles and tests desktop, then packages MSI/EXE/portable only on success. Existing Gradle/JDK and native dependency pins retained. No finished Windows binaries. See `desktop/BUILD.md` for native build setup.

## Exact file inventory

9 modified, 6 added (including report), 0 removed, 2109 unchanged.

Modified:
- `.github/workflows/build-windows.yml`
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/PrismaArtistArtwork.kt`
- `app/src/main/java/com/prism/music/ui/theme/WindowLayout.kt`
- `desktop/src/main/kotlin/com/prism/desktop/CatalogPage.kt`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopPlayerConnection.kt`
- `desktop/src/main/kotlin/com/prism/desktop/Main.kt`

Added:
- `app/src/main/java/com/prism/music/ui/theme/LargePanePolicy.kt`
- `desktop/src/main/kotlin/com/prism/desktop/LargePanePolicy.kt`
- `desktop/src/main/kotlin/com/prism/desktop/audio/PcmTransitions.kt`
- `desktop/src/main/kotlin/com/prism/desktop/audio/TrackPcm.kt`
- `desktop/src/test/kotlin/com/prism/desktop/LargeScreenPcmTest.kt`
- `PRISM-GLASS-BUILD-7-LARGE-SCREEN.md`
