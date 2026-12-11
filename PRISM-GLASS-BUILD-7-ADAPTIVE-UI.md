# Prism Glass 1.0.6 (7) — Adaptive tablet / Windows UI revision

Baseline: Windows Compile Fix, SHA-256 050e94e4f2397e5696a8467dadfbe16c9a85d7b6f0d581719460a550cfda6ed2. The two DesktopLog fixes are retained. Android and Windows remain independent. No version, application ID, dependencies, signing, playback engine, database, authentication, Spotify Canvas implementation or workflow changes.

## Implementation and acceptance status

| Area | Source implementation | Remaining verification / work |
|---|---|---|
| Phone | Existing compact navigation/player path retained | Physical phone regression testing not executed. |
| Tablet layout | Dedicated presentation at flat window width >=760 dp and height >=480 dp; responsive docked player ~33% width, 276–440 dp; account pane ~26%, 220–300 dp. Narrow/short/folded windows retain applicable legacy presentation. | Physical orientation, hinge, split-screen and resize tests. |
| Tablet navigation | Floating top navigation with hamburger, text destinations and integrated Search route; optical sliding selection lens; existing Search page. Top mini-player and navigation share measured layout; stacked on narrow remaining widths. | Optical capture, accessibility, keyboard and interaction tests. |
| Tablet account | Account/settings routes in temporary left glass pane; coordinated player collapse and main pane reflow; previous player preference retained. | Predictive account dismissal not implemented; transitions unverified on device. |
| Tablet player | Existing NowPlayingScreen reused in docked and immersive layouts, minimized top MiniPlayer, saveable state holder. Lyrics/Queue use existing player internals. Immersive Back seeks layout progress. | Composition can restart on minimize or layout changes; uninterrupted Canvas is not established. Large-pane Cover Flight intentionally not used because its existing target geometry is not coordinated with these panes. Phone Cover Flight retained. |
| Windows layout | Permanent collapsible sidebar and docked right player, responsive center, top minimized mini-player, full-window immersive mode, animated internal Queue/Lyrics transitions. Same audio connection for all modes. | Narrow-window overlay fallback, tooltip coverage, full TV-style immersive layout, complete motion and state restoration unverified/incomplete. |
| Collection headers | Tablet Album/Playlist/Mix use left square art and right metadata at sufficient measured pane width. Loading and loaded header share bounds and crop configuration. Windows similar responsive header; wide mixed artist column. | Android wide artist column not implemented. Exact shared-element flight during resize/predictive Back and all local variants not verified. |
| Artist | Android cinematic 2.4:1 height constrained by 55% viewport and 460 dp; paired Latest Release/Top Songs and three-track columns where width permits, existing blend and palette retained. Desktop cinematic hero and scroll blur plus provisional/cached palette. | Desktop mirror extensions, signature, first-section pairing, complete artist controls and full artwork parity incomplete. No physical crop/blur testing. |
| Motion | One platform-local updateTransition coordinates principal layout widths and visibility. 300ms normal/reduced-motion snap; existing phone motions retained. Internal desktop panels crossfade. Tablet top edge treatment shares existing Haze capture. | No actual intermediate frames inspected; pane Cover Flight, exact shared artwork retargeting, full interruption/cancellation/selection/menus parity remain incomplete. |
| Appearance | Existing Haze 2.2.0, settings, default markers and separator policies unchanged. Top fade added for tablet; desktop standard neutral backgrounds and collection palette. | Optical artifacts, contrast and 120Hz performance unverified. |
| Windows parity | Existing FFmpeg/JavaCPP, Sonic, WASAPI and ONNX source untouched; no claim to complete the earlier missing engines/services. | Prior AutoMix, Neural Karaoke, authentication, video/Canvas, full UI parity and native integration gaps remain. |

Design decisions: tablet defaults to expanded player only when the dedicated layout is eligible; no new playback state/engine. Narrow panes fall back rather than forcing cramped headers. Desktop unpin removed from permanent sidebar model, collapse/resizing retained. The account pane links to existing settings routes rather than copying account screens. No new preferences or dependencies. Apple-inspired design is based on the supplied schematic references and available public adaptive navigation/shared-element/Haze guidance; actual visual equivalence is not asserted. The direct split-views and WWDC2026 references could not be fully retrieved.

## Validation

- Compiled and ran standalone pure Kotlin geometry regression: 296,806 assertions passed. These are sampled layout/hero/toolbar arithmetic checks, not rendered UI tests.
- Kotlin PSI parsed 1,538 Kotlin/KTS files without syntax errors. Not Android/Compose API type checking.
- Android Gradle wrapper attempted assembleRelease/testDebugUnitTest offline; blocked by UnknownHostException services.gradle.org fetching 9.8.0 before compilation.
- Independent desktop CI Gradle 9.7.0 not installed; distribution retrieval probe failed DNS. No desktop Gradle task could run. No Windows hardware/installer tests.
- Previous user CI log had successful Windows native DLL compilation and ring test, followed by two unresolved Log references. Baseline fixed those; no new CI result available.
- Exact archive comparison: 9 existing files changed, 2 new source/test files, 2,115 original entries byte-identical; no deletions. This report is an additional documentation file.
- Both workflows and all non-authorized baseline files preserved byte-for-byte. Archive CRC and split reassembly verification performed during packaging.

## Modified files

- app/src/main/java/com/prism/music/MainActivity.kt
- app/src/main/java/com/prism/music/ui/player/NowPlaying.kt
- app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt
- app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt
- app/src/main/java/com/prism/music/ui/screens/PrismaArtistArtwork.kt
- app/src/main/java/com/prism/music/ui/theme/ChromeScrollEdge.kt
- desktop/src/main/kotlin/com/prism/desktop/CatalogPage.kt
- desktop/src/main/kotlin/com/prism/desktop/LargePanePolicy.kt
- desktop/src/main/kotlin/com/prism/desktop/Main.kt

Added:
- app/src/main/java/com/prism/music/ui/theme/AdaptivePlayerPolicy.kt
- tools/prism-glass/Build7AdaptiveUiRegression.kt
- PRISM-GLASS-BUILD-7-ADAPTIVE-UI.md

## Build instructions

Replace all numbered source parts in the repository root. Keep the current Android and Windows YAML workflows and signing secrets. Run each existing manual workflow separately. This is a source development revision, not a compiled APK/MSI/EXE or verified release. Report actual compiler/test errors before making additional feature changes.
