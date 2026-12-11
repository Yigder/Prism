# Prism Glass 1.0.6 (7) — Build 7 development candidate

Baseline: reassembled Build 6, version 1.0.5 (6). ZIP checked. Application ID com.jared.prismglass, Haze 2.2.0, persistent Android signing and manual Android workflow preserved. No claim of feature or animation parity or successful compilation. This delivery is a partial multiplatform implementation, not a final release.

## Phone
- Album/single track rows use the existing albumTrack flag, remove artwork and its spacer, retain track numbers, title/status indicators, playback animation and overflow, and have a 52dp minimum height. Remote albums/singles and local numbered album lists use this route. Other lists unchanged. Underlying metadata and playback engines unchanged.
- Independent glass shadow slider (0–100%, 40% default), neutral black, 10dp blur radius, 2dp vertical offset, zero spread. Alpha = slider × (0.30 − 0.15 × adaptive dark tone). Light/dark at 40% = .12/.06. Compose dropShadow replaces previous elevation modifier and is separate from the Haze style. Selection lens, flat/refract=false and explicit zero-elevation surfaces excluded; exhaustive nested-control audit/device shadow verification not complete. No extra capture. Default/reset/native backup type added; legacy restore rejects it. Existing user settings retained.
- Build 6 optical values unchanged: Regular Light specular .48, rim .70, side .05, edge shadow .14, ambient .15, outline .32, end .42; Regular Dark .48/.45/.10/.22/.12/.28/.10; Clear Light .55/1/.05/.10/.30/.32/0; Clear Dark .52/.55/.10/.18/.22/.26/0. Rim 1dp, softness 1.2dp, outline .55dp, bias (-.25,-.65); lens outline off, rim .45×, specular .52×. Adaptive Regular blur max 24dp; Clear max 8dp. Full zero-blur range and independent edge/hero blur retained. No physical recalibration performed. Shared optics function extracted without changing formula.

## Android tablet
- Same APK. Extend existing window width classes/rail preference; expanded rail at >=840dp except short landscape, 76–224dp spring width, pin/unpin reflows page, unpinned rail overlays and collapses on select. Labels follow width, selected indicator animated. Dedicated local SharedPreferences for tablet state (not included in backup settings). Compact phone path unchanged in source except shared shadow and album row updates.
- Queue/Lyrics supporting pane at >=1060dp, uses original native player components; animates width and content reflow, crossfades content, local predictive Back tracks progress and restores on cancellation. Existing layout classes, grids and wide player retained. Not a universal list/detail redesign, no dedicated tablet drag-to-resize implementation; actual resize/rotation/split-screen/state retention and overlapping controls unverified. No new competing global Back handler.
- Bottom scroll-edge treatment follows tablet inset. Tablet sidebar and pane use original page-only Haze capture. Existing full player/phone gesture paths preserved; actual visual parity unverified.

## Windows development port
Independent Compose Desktop/JVM Gradle project (Kotlin 2.4.21, Compose 1.12.2, Haze 2.2.0, JavaFX 21.0.8 Windows native media libraries, JDK 21). No Android runtime or web wrapper. Canonical Android pure policy/optics sources are included by Gradle Sync. Android modules and wrapper are unchanged. Chose JavaFX MediaPlayer as a limited local playback adapter rather than attempting to copy Media3/DSP engines or presenting fake streaming features. JavaFX codec support is OS-dependent. Haze uses its desktop backend; exact optical parity is not established.
- Source implements local files/folders, local search, favorites/history, queue/Play next/shuffle/repeat, real JavaFX playback, seek, volume, per-file speed (not independent pitch), embedded metadata/art, error states, local persistent preferences and library. Window has native titlebar, fullscreen toggle, playback hotkeys, saved floating size/position, sidebar/panels sizes, animated sidebar/pinning/resizing and Now/Queue panels; narrow windows use a destination menu. Background playback intended while minimized. No device/OS test.
- Appearance: shared optical seeds, tint/blur/wash/highlights/shadow and theme; native Android appearance import only for supported subset, recognized manifest, legacy protected. Desktop uses a separate local data store; no full shared Room database or bidirectional backup implementation. Desktop does not implement the complete adaptive artwork hero, album/artist pages, Lyrics, menu blur/tint, or Cover Flight. No online authentication or credentials stored. Native Windows system media integration, hardware media keys, output-device selection, sleep/resume, drag-and-drop, right-click/tooltip parity and full Back/forward animation remain incomplete. Local app data in LOCALAPPDATA/PrismGlass (home fallback). No cloud sync.
- Windows CI targets x64 runner, JDK21/Gradle 9.7.0; jpackage MSI/EXE and portable distribution configured to bundle runtime. No Windows installer generated, signed or tested. Windows build toolchain resolution and Haze API compatibility require real CI. The Android build job still runs independently. Add separate supplied build-windows.yml to repository .github/workflows once, since workflows inside source parts are not auto-discovered. Existing Android workflow need not be replaced.

## Feature parity matrix
| Feature | Android phone | Android tablet | Windows |
|---|---|---|---|
| Album rows and shadow | Source updated | Shared components | Shadow source; no album browsing |
| Local music | Existing engine | Existing engine | Local JavaFX adapter source |
| YouTube Music / Search / recommendations / downloads | Existing engine preserved | Existing engine | Not ported (local search only) |
| Spotify auth/Canvas | Preserved | Preserved | Not ported |
| Favorites/history | Preserved | Preserved | Local-only data source |
| Queue/shuffle/repeat/seek/volume | Preserved | Existing components | Implemented in source |
| Lyrics | Preserved | Native supporting pane source | Not ported |
| Per-song speed/pitch | Preserved | Preserved | Local speed only |
| Gapless/crossfade/AutoMix/Karaoke/DJ | Preserved | Preserved | Not ported |
| Last.fm / Android Auto | Preserved | Preserved | Not ported |
| Native backups | Existing plus shadow | Layout prefs isolated | Supported native appearance import only |
| Windows integration | Not applicable | Not applicable | Native window + app hotkeys only; OS media integration outstanding |

## Animation coverage
| Interaction | Source status | Runtime verification |
|---|---|---|
| Phone page navigation, shared artwork, Search, Cover Flight, Queue/Lyrics/sheets | Existing Build 6 paths retained | Not run; previous known partial predictive coverage remains |
| Tablet sidebar open/close and pin/unpin | Spring width and content inset; label fade | Not run |
| Tablet navigation selection | Animated selected indicator | Not run |
| Tablet pane open/close/switch | Spring width; content crossfade | Not run |
| Tablet pane Back | Gesture progress and cancellation | Not run |
| Windows sidebar/pin/panels | Animated progress and inset; direct drag widths | Not run |
| Windows page navigation, shared artwork, full Search expansion, Now Playing flight, menus | Incomplete; local pages use simple navigation | Not run |
| Reduced motion | New animations use snap option | Not run |

Full animation parity is not met. No physical 120Hz performance measurement, rendering or real audio validation. No release-ready claim.

## Validation
- Standalone Build 7 policy assertions: 6,032 passed. Build 6 regression: 1,099,204 passed. Counts are looped assertions, not individual UI tests. Checks cover shadow mapping/clamping, defaults/backup types, width interpolation, zero blur, prior chrome geometry and scroll curve.
- Kotlin PSI syntax: 1,459 KT/KTS, zero errors (not a type check). XML: 146 parsed. Android workflow and named playback/Spotify/Canvas/database files byte-identical. No removed files.
- Android Gradle and desktop Gradle attempts both failed before compilation: UnknownHostException services.gradle.org, Gradle wrapper distribution unavailable. No Android compile/test/assemble or Windows build/test/package succeeded. Logs supplied. Desktop independent CI uses Gradle 9.7.0 rather than wrapper 9.8.0. No CI job run on behalf of user.
- Actual fresh-install, restore, shadow pixels, nested effects, tablet UI, desktop codec behavior, gesture and responsiveness tests are outstanding.

## Technical references reviewed
- https://github.com/JetBrains/compose-multiplatform
- https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html
- https://developer.android.com/develop/adaptive-apps/guides/build-adaptive-navigation
- https://developer.android.com/develop/adaptive-apps/guides/list-detail
- https://chrisbanes.github.io/haze/2.2.0/effects/glass/
- https://chrisbanes.github.io/haze/2.2.0/blur/platforms/
- https://developer.apple.com/videos/play/wwdc2026/102/
- https://developer.apple.com/videos/play/wwdc2024/10151/
- https://developer.apple.com/design/human-interface-guidelines/materials
- https://developer.apple.com/design/human-interface-guidelines/scroll-views

## Exact modified-file inventory

9 modified, 10 added (including report), 2014 unchanged, 0 removed.

### Modified
- `app/build.gradle.kts`
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/data/prefs/PrismBackupPolicy.kt`
- `app/src/main/java/com/prism/music/data/prefs/PrismGlassAppearance.kt`
- `app/src/main/java/com/prism/music/data/prefs/Settings.kt`
- `app/src/main/java/com/prism/music/ui/components/Components.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/ThemeColorsPage.kt`
- `app/src/main/java/com/prism/music/ui/theme/Glass.kt`
- `app/src/main/java/com/prism/music/ui/theme/GlassMaterialPolicy.kt`

### Added
- `.github/workflows/build-windows.yml`
- `app/src/main/java/com/prism/music/ui/theme/PrismMotionPolicy.kt`
- `app/src/main/java/com/prism/music/ui/theme/PrismOptics.kt`
- `desktop/build.gradle.kts`
- `desktop/settings.gradle.kts`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopStore.kt`
- `desktop/src/main/kotlin/com/prism/desktop/LocalPlayback.kt`
- `desktop/src/main/kotlin/com/prism/desktop/Main.kt`
- `tools/prism-glass/Build7Regression.kt`
- `PRISM-GLASS-BUILD-7.md`

## Build instructions
Upload all source parts together to repository root. Run existing manual APK workflow for Android. Add separate build-windows.yml at .github/workflows/build-windows.yml and run Build Prism Glass Windows. On a Windows x64 machine with JDK21, Gradle 9.7.0 and compatible WiX packaging tooling, `gradle -p desktop test packageMsi packageExe createDistributable` is the configured build command. Installer/portable output is expected under desktop/build/compose/binaries/main if packaging succeeds. Do not treat this as a verified installer or stable full desktop port.
