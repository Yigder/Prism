# Prism Glass 1.0.6 (7) — Windows integration revision (INCOMPLETE)

This is **not full Windows parity or a release-ready build**. The previous local-only target has been extended with actual catalogue calls, public stream resolution, local/online playlists, an offline file path, synchronized lyrics, and a portable backup path. Android and Windows compilation were blocked before dependency resolution; no online playback or authentication has been verified. The requested final acceptance gate is not met.

Baseline: exact Build 7 reassembled SHA-256 `49c3b2f7e2611205e49bd31e3ea587f521cc25750b98fc8ba153adbad6bfee22`. Archive integrity passed. Version 1.0.6, code 7, app ID `com.jared.prismglass`, Haze 2.2.0. Existing Android workflow, signing, playback, Canvas, authentication, tablet and phone rendering sources retained. Android changes are restricted to portable backup restore/merge and an allowlisted preference policy. No new database schema migration.

## Implemented in source

- Desktop build generates JVM-compatible versions of the canonical Android InnerTube client, all its catalogue parsers/ranking code, the Song models, the original moods cache and heatmap/tempo support, plus the original NewPipe downloader. The generation step adapts the settings, diagnostics, and English resource boundaries; it does not duplicate the Android HTTP/parsing algorithms. This is shared JVM source generation, not a completed commonMain KMP migration. Android engine source remains unchanged. Added serialization plugin, OkHttp, NewPipeExtractor (same coordinates as Android) and SQLite JDBC dependencies; desktop only. No desktop account credentials or browser-cookie import are collected. Signed-in requests are not enabled in the UI.
- Home/Podcasts use canonical catalogue calls, Search uses shared top-result ranking, filters and debounced suggestions, collection screens call the existing Artist/Album/Playlist/Podcast/mix/mood endpoints. Browse items open actual catalogue routes or play songs. Album tracks show title/number/status rather than repeated thumbnails. Search/collections have real loading, error, empty and retry states. Bounded HTTP artwork fetches with an HTTP cache; no per-frame network fetch. Session-local route cache and scroll restoration for collection back. No full adaptive artwork hero, no shared-element zoom or full desktop forward history; first pages/limited playlist results only, no universal paging. English UI strings.
- JavaFX remains the playback adapter for this revision. Public progressive AAC/MP4 or HLS URLs are resolved through NewPipe on a background executor. Stable `ytm:<videoId>` identities, not temporary stream URLs; old resolver completions are rejected by a generation counter. Same queue and transport for local and remote audio. Playback reports unsupported media and resolution failures. No attempt to bypass authentication, DRM, or an unavailable stream. Desktop download path attempts an explicitly selected accessible progressive AAC/MP4 source; rejects unsupported responses, bounds bytes, checks known length and removes partial files. Completed files are reused for offline playback and removable from Downloads. HTTP response is not independently decoded/validated before marking downloaded; actual stream and file support unverified. JavaFX is not the complete Android decoder/DSP pipeline. Actual online delivery can fail due to codec, server, authorization or request behavior; no guarantee of public-stream coverage.
- Plain and line-synced lyrics from the original YouTube Music lyric endpoints. Parsed LRC lines follow player time and support seek-to-line; unavailable lyrics produce a message. No word timing, provider stack, translation, romanization, local embedded lyrics or full appearance styles. Lyrics pane is available on wide windows. Local and online playlists can be created, populated from row actions/current playback and removed; playlist metadata and online favorites/history stored locally. Listening events use elapsed playing intervals; close, buffering and seek accounting need runtime validation. Per-song playback rate applies to online as well as local IDs; independent pitch is not implemented. Imported pitch values are retained for portable export, not applied to sound.
- New DesktopBackup reads recognized Prism ZIP metadata, portable Bring data or ordinary Android backed-up SQLite database (read-only isolated temp copy), library JSON, and per-song adjustments XML; only online IDs are portable. Uses bounded entries and hardened XML parser; no raw settings replacement, no platform paths/caches/accounts. Reads known current DB schema; old schema, WAL consistency and actual native backup round-trips untested. Saved album bookmarks, folders, smart rules, download data and non-visual audio preferences are not fully transferred. Export writes versioned portable manifest, Bring history/library, allowlisted typed settings and adjustments. Android new restore branch detects native ID/schema, uses existing BringOver.merge, merges only supported appearance keys without clearing missing settings and adds missing adjustment keys, then restarts. Existing Android restore path remains for other backups. Native desktop backup round trips require this revised Android build; legacy visual preferences rejected. Some carried appearance values (menu tint/blur/contrast) are not implemented by desktop rendering. No claim of full portable data parity.
- Desktop Windows CI retains independent jpackage tasks and bundled runtime configuration; now requires both MSI and EXE plus portable distribution and jvm.dll before artifact upload. No binaries generated here. Existing Android workflow unchanged. New desktop dependencies not added to Android Gradle.

## Updated feature parity matrix

| Feature | Windows source status | Runtime-tested? |
|---|---|---|
| Local audio, queue, shuffle, repeat, seek, volume | Existing JavaFX adapter retained | No |
| YouTube Music Home, public Search/filter/suggestions, podcasts | Original shared catalog code wired | No |
| Artist, Album, Playlist, Mix, Podcast detail | Actual API routes with simplified desktop content | No |
| Public online audio | NewPipe + JavaFX AAC/HLS path; not full Android resolver | No |
| Downloads/offline | Progressive public audio path only; no Android download-engine parity | No |
| Favorites, playlists, history | Local desktop store for online and local tracks | No |
| Lyrics | YouTube Music plain/line-synced only | No |
| Secure YouTube Music sign-in, account library, uploads | Not implemented | No |
| Spotify auth/integration/Canvas and other providers | Not ported | No |
| Last.fm | Not ported | No |
| Per-song speed | Implemented using existing rate adapter | No |
| Independent pitch | Not implemented; portable value retained | No |
| Gapless, crossfade, AutoMix, DJ, neural Karaoke, DSP | Not ported; JavaFX insufficient for current Android pipeline | No |
| Playback restoration, buffering recovery, device recovery | Incomplete | No |
| Full adaptive artwork, mesh/video and player customization | Not ported | No |
| Regular/Clear Haze, tint/blur/wash/highlight/shadow | Prior Build 7 source retained | No |
| Adaptive glass, scroll-edge fades, menu tint/blur and full optical parity | Incomplete | No |
| Windows SMTC, hardware keys, output selection, sleep/resume, secure credential storage, file drag/drop | Not ported | No |
| Native window, local picker, app shortcuts, window/panel preferences | Prior implementation retained | No |
| Portable backup | Partial bidirectional merge source; ordinary Android DB import; typed allowlist | No |
| Android Auto | Android-only OS integration; genuine platform exception | No |

## Animation coverage

| Interaction | Source status |
|---|---|
| Existing phone and tablet transitions | Byte-identical UI/renderer files; preserved source behavior |
| Windows sidebar, pin, panel widths, direct resizing | Prior Build 7 implementation retained |
| Desktop catalogue route navigation | Animated content crossfade with reduced-motion handling; no equivalent full directional shared transition |
| Desktop collection back | Back action + page cache and saveable scroll state; no gesture seeking |
| Desktop Lyrics panel | Uses existing panel width animation; active-line auto-scroll |
| Cover Flight, shared artwork bounds, Search field morph, lens, full menus, full player transitions | Missing or incomplete |
| Universal parity, interruption/cancellation, 120 Hz | Not established |

## Optical settings

Build 7/6 renderer retained, no new optical calibration. Defaults retained: tint 80%, blur 30% with zero endpoint, wash 55%, highlights 65%, shadow 40%, menu tint 70%, menu blur 15dp, Standard text contrast. Shadow alpha .30 light/.15 dark at max, .12/.06 at default; radius 10dp, offset 2dp. Desktop material uses existing Haze 2.2.0 shared seeds and Skia support. Actual refraction, adaptive luminance, menu and scroll-edge effects not verified; not equivalent to Android.

## Validation

- New standalone Kotlin portable preference, adjustment and lyric parsing assertions: 3,219 passed. Existing Build 7 shadow/motion checks: 6,032 passed. Existing Build 6 checks: 1,099,204 passed. These are repeated policy/geometry assertions, not Android/Windows UI tests.
- Kotlin PSI parsed 1,469 source files without syntax errors before packaging; this is not a compiler/type check. Desktop Gradle test sources added but not run.
- Both actual Gradle commands attempted: Android `:app:compileReleaseKotlin :app:testReleaseUnitTest :app:assembleRelease` and desktop `-p desktop test packageMsi packageExe createDistributable`. Both blocked at Gradle 9.8.0 distribution download with `UnknownHostException: services.gradle.org`. No dependency resolution, APK, MSI, EXE or actual portable binary produced. No live online, authentication, playback, DSP, backup, native media or rendering tests. No physical Windows or Android device available.
- Compose Multiplatform packaging, Haze Glass/desktop platform docs and JavaFX MediaPlayer API consulted. JavaFX supports basic playback/rate/seek but this source has no equivalent Media3-native DSP/crossfade/neural pipeline. Further source work and real Windows integration/validation necessary; not an OS exception for ordinary missing features.

## Source inventory

8 modified, 11 added (including this report), 2025 unchanged, 0 removed.

### Modified
- `.github/workflows/build-windows.yml`
- `app/src/main/java/com/prism/music/data/Backup.kt`
- `app/src/main/java/com/prism/music/data/prefs/Settings.kt`
- `desktop/build.gradle.kts`
- `desktop/settings.gradle.kts`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopStore.kt`
- `desktop/src/main/kotlin/com/prism/desktop/LocalPlayback.kt`
- `desktop/src/main/kotlin/com/prism/desktop/Main.kt`

### Added
- `app/src/main/java/com/prism/music/data/prefs/PrismPortablePolicy.kt`
- `desktop/src/main/kotlin/com/prism/desktop/CatalogPage.kt`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopBackup.kt`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopCatalog.kt`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopLibrary.kt`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopLyrics.kt`
- `desktop/src/main/kotlin/com/prism/desktop/platform/CatalogSettings.kt`
- `desktop/src/main/kotlin/com/prism/music/DesktopStrings.kt`
- `desktop/src/test/kotlin/com/prism/desktop/PortablePolicyTest.kt`
- `tools/prism-glass/Build7PortableRegression.kt`
- `PRISM-GLASS-BUILD-7-WINDOWS-REVISION.md`

## Build instructions

Replace all source parts together. Existing Android manual workflow/signing remains. Replace the separately installed `build-windows.yml` with the supplied revision to enforce all three Windows distribution artifacts. Run Android and Windows CI independently. Do not release as full Windows parity.

References: https://github.com/JetBrains/compose-multiplatform ; https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html ; https://chrisbanes.github.io/haze/2.2.0/effects/glass/ ; https://chrisbanes.github.io/haze/2.2.0/blur/platforms/ ; https://openjfx.io/javadoc/21/javafx.media/javafx/scene/media/MediaPlayer.html .
