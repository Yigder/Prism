# Prism Glass 1.0.6 (7) — platform separation, glass defaults and album dividers

**Incomplete Windows parity; not a complete Windows release.** This revision implements independent source/build boundaries, requested appearance changes and desktop queue restoration. It does not fulfill the mandatory entire-port acceptance gate. No replacement audio engine was shipped or tested. The existing public-stream/local JavaFX adapter is still used. Android playback/authentication/Canvas sources are protected.

Baseline: verified revised Build 7 source SHA-256 `b9c8f357c5ba1a2976cc9f4c2b47105a54abefc69985c3ce2afba0ea939fc84f`. Application ID `com.jared.prismglass`, versionName `1.0.6`, versionCode `7`, Haze 2.2.0. Persistent signing, workflow, Android database and existing backup handling unchanged. Windows packaging version remains 1.0.6; separate future versioning is possible in its own build.gradle.kts. No additional uploads were needed.

## Implemented source changes

### Independent platform boundaries
- Desktop Gradle root no longer generates Kotlin files by reading `../app/src/main/java`, `../app/src/main/res`, or any other live Android files. The previous generated catalogue, models, lyric structures, tempo structure, downloader and portable policy inputs are frozen under `desktop/src/main/kotlin/com/prism/music/` with the prior JVM boundary substitutions. `desktop/PORTABLE-SNAPSHOT.md` documents provenance, and `desktop/PORTABLE-SNAPSHOT.sha256` records all snapshot file hashes. The desktop source can be extracted separately and built with installed JDK 21 and Gradle 9.7.0 using `desktop/BUILD.md`. This is a versioned source snapshot, not a shared mutable dependency or a complete new KMP project.
- Independent Android and desktop Gradle settings, databases, dependency graphs and workflows are retained. No desktop dependencies enter Android. A second gradlew file was deliberately not added because the unchanged Android workflow searches for exactly one Gradle wrapper under the extracted source root. The existing Windows workflow already installs Gradle and builds `-p desktop`. Both workflows are byte-identical to baseline.
- Root source license (GPLv3 text) is copied into desktop. No new native DSP library binaries or dependencies were added. Source snapshots must be explicitly reviewed and copied for future parity changes, rather than silently following Android edits.

### New official glass defaults and markers

| Preference | Previous | New | Range | Fixed marker position |
|---|---:|---:|---:|---:|
| Tint | 80% | 50% | 0–200% | 25% |
| Blur | 30% | 20% | 0–100% | 20% |
| Color wash | 55% | 50% | 0–100% | 50% |
| Highlights | 65% | 40% | 0–100% | 40% |
| Shadow | 40% | 60% | 0–100% | 60% |

`PrismGlassDefaults` defines the five values and normalized marker formula. The typed preference registry, Android GlassLook, finite-value renderer fallback, desktop initialization and both reset paths use the new values. Existing explicit stored values take precedence; no migration forcibly writes new defaults over saved values. Previously absent keys adopt new official defaults. Android reset removes only the five glass keys in one DataStore edit. Desktop reset writes only the five values; existing general appearance reset also uses the updated registry. Native backup policy continues accepting supported glass values and rejecting legacy visual preferences. Range guards reject non-finite tint/blur inputs. Calibration coefficients remain unchanged, including the reference .65 highlight calibration denominator: changing this denominator would improperly rescale every existing saved highlight setting. At 60% shadow, light material alpha is .18 and dark .09. True 0% material blur stays zero. Menu defaults remain 70%, 15dp, Standard text contrast (desktop registry retains them, but desktop menu rendering/contrast controls are still incomplete).

Each glass slider uses the existing Compose Slider interaction semantics. A fixed contrasting notch extends below its track, so it remains distinct even when the thumb coincides; a separate default-percentage label is shown below and current percentage at the top. The marker uses the actual range (tint .5/2=.25), including mirrored RTL coordinate handling. Other Android sliders retain previous behavior. Touch, mouse, keyboard and physical appearance have not been runtime-verified. No change to Haze source ownership, refraction, edges, standard colors, artwork blending, scroll effects or independent menu engine.

### Album tracklists
- Android remote Album/Single rows and local album rows use a per-row drawing modifier: 0.5dp line between tracks, 54dp start (16dp padding + 38dp number column), 16dp trailing inset, RTL mirrored, black .10 alpha above luminance .35, white .12 otherwise. Uses local collection background or theme fallback. Last visible track has no line; no additional height or touch-target changes. Generic list-row style is bypassed only for album rows to avoid duplicate dividers. Other lists unchanged. Existing title-only, status, numbering, playing indicator, selection and overflow preserved. Actual artwork-background contrast and pixels unverified.
- Windows online Album/Single rows receive the corresponding 0.5dp inset line from 46dp (8+28+10) to 8dp trailing inset, no line after last track. Uses actual current theme background (desktop full adaptive artwork palette is still missing). Desktop local-album browsing itself is not implemented, therefore Windows local-album divider acceptance is NOT met. No new fake local album screen.

### Windows playback restoration
- Device-local `DesktopSession` stores the stable queue, current index and position as one serialized property. Validates size, index, finite time, stable online keys; rejects URL-like queue items. Persisted at most every five seconds when playback is ready and on normal close. Restore re-resolves online stream URLs or local files through the existing adapter, restores the queue/position and leaves the player paused until intentional playback. Existing generation checks reject obsolete stream results. This does not make JavaFX a full DSP pipeline; seeking/restoration and recovery need runtime tests. Device-local paths/session are not exported in portable backups. No auth credentials are persisted.

## Windows engine audit and dependency assessment (not implemented as replacement)

Android `Mix.kt` uses main and tail ExoPlayer streams with tempo/harmonic matching, transition policies, per-song adjustment and `ShiftProcessor`; `MixMoves.kt`, `MixTempo.kt`, `MusicKey.kt`, `SongShape.kt`, `TransitionFx.kt` implement richer decisions than simple volume crossfade. `playback/sing/VocalStemProcessor.kt` aligns cached separated vocal PCM against decoded audio with sample-level correlation and subtracts the aligned stems, with fallback processing where stems are unavailable. Android-specific Media3 AudioProcessor, MediaCodec/decoder, native inference and session lifecycles are not desktop-compatible unchanged. The current JavaFX player has one MediaPlayer, disposes it at track changes, and only changes rate/volume/seek. It cannot expose the needed two synchronized PCM pipelines and sample-aligned inference/mixing through the existing adapter.

- libmpv: broad codec, network and filter support; candidate as decoding/video transport, but a full sample-accurate custom dual-stream pipeline and Android mixing policies still need native integration. GPLv2+ by default, optional LGPL configuration; actual binary build flags/dependencies determine obligations.
- FFmpeg: suitable decoding/resampling/filtering building block for independent PCM streams, not a complete Prism audio engine. LGPLv2.1+ by default with optional GPL or nonredistributable configurations; pinned builds, corresponding source, notices and third-party dependencies must be reviewed before bundling.
- Rubber Band: independent tempo and pitch algorithm, GPLv2+ or commercial terms. Requires realtime integration, latency compensation and exact license compliance.
- ONNX Runtime: MIT runtime, Windows CPU and supported acceleration providers; model licensing, model operator support, device availability and output agreement must be separately checked. Execution-provider overview URL was inaccessible during review; Windows getting-started source was available. No new runtime/model binary shipped.
- Windows SMTC: native Windows API, requires desktop app integration, media metadata/state/button callbacks and lifecycle handling. Not provided by JavaFX itself in this project.

A dedicated dual-decoder PCM mixer with FFmpeg or equivalent decoder, independent time/pitch processor and ONNX separation is the most suitable architecture for this app's advanced processing requirements; this is an engineering conclusion, not an implemented backend. No untested native engine replacement, dependency or fake controls were shipped. Licensing review is preliminary, not a final redistribution approval. Apple and Haze references inform existing optical/motion implementation, but no new desktop optics or full animation parity is established by reading docs.

References reviewed: https://mpv.io/manual/stable/ ; https://github.com/mpv-player/mpv/blob/master/Copyright ; https://ffmpeg.org/ffmpeg-filters.html ; https://ffmpeg.org/legal.html ; https://breakfastquay.com/rubberband/ ; https://breakfastquay.com/rubberband/license.html ; https://onnxruntime.ai/docs/get-started/with-windows.html ; https://github.com/microsoft/onnxruntime/blob/main/LICENSE ; https://learn.microsoft.com/en-us/windows/apps/develop/media-playback/system-media-transport-controls ; https://github.com/JetBrains/compose-multiplatform ; https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html ; https://chrisbanes.github.io/haze/2.2.0/effects/glass/ ; https://chrisbanes.github.io/haze/2.2.0/blur/platforms/ ; https://developer.apple.com/videos/play/wwdc2026/102/ ; https://developer.apple.com/videos/play/wwdc2024/10151/ ; Apple HIG materials landing page (requires JS; full content not inspected this pass).

## Updated Windows feature-parity matrix

All entries below are source status only. Android and Windows compilation and runtime tests were blocked; no installer exists from this execution. Previous functional source was preserved, not freshly proven working.

| Android feature / subsystem | Windows source status |
|---|---|
| Independent build and frozen portable source | Implemented in source, static dependency audit passed |
| Local files, browsing, playback, volume, seek, shuffle/repeat/queue | Prior implementation retained |
| Queue and playback restoration | Added paused local session restoration |
| YouTube Music Home / Search / filters / suggestions | Prior public catalogue integration retained |
| Artist / Album / Single / Playlist / Mix / Podcast | Existing basic online pages; new online album dividers; full paging/appearance not ported |
| Local album detail / local artist grouping | Not ported |
| YouTube Music authenticated account, uploads, personalized recommendations | Not ported |
| Spotify authentication, integration, Canvas, video | Not ported |
| Last.fm and other providers | Not ported |
| Download, caching, offline | Existing limited progressive public download path; smart downloads, videos, complete offline library missing |
| Plain and line-synced lyrics | Prior implementation retained; provider stack, word-synced styles, translation, romanization, local embedded lyrics missing |
| Favorites, playlists, history | Existing local/online support; full folders, smart rules, tags, liked merges, duplicate handling missing |
| Per-song speed / pitch | Rate retained; independent pitch not implemented, portable pitch value retained |
| Gapless, crossfade, AutoMix, DJ, skip-blend, custom transitions | Not ported |
| Neural Karaoke / vocal stems / model cache | Not ported |
| Normalization, EQ, headphone correction, spatial processing, silence skip, visualizer | Not ported |
| Network buffering, retry, device recovery | Basic adapter/error state retained; equivalent policies missing |
| Native SMTC, global hardware keys, output device selection, sleep/resume, secure credentials, drag-and-drop | Not ported |
| Local file/folder picker, native window, app keyboard shortcuts, layout restoration | Prior source retained |
| Regular/Clear Haze source, tint/blur/wash/highlight/shadow | Prior source retained, defaults + markers + reset added |
| Adaptive glass, scroll-edge fade, menu optical blur, text contrast | Incomplete |
| Adaptive artwork, hero scrolling, mirrored extensions, artist typography | Not ported fully |
| All Now Playing layouts, mesh/video/vinyl/cassette | Not ported |
| Portable data backup | Prior partial bidirectional merge retained; audio prefs, complete metadata, folders/rules/download restoration incomplete |
| Android Auto, Android widgets, Android notification/service integration | Genuine Android-specific API exception; Windows counterparts for media controls still missing |

Additional source inventory: `ui/screens` contains Replay/Rewind, music recognition/voice, imports, history settings, artwork editor, background chooser, Moods, Finish Lyric, seasonal mixes, Blend, Together, account screens, transition editor, lyrics editor, headphone correction, uploads and custom player pages; `data/` also includes taste/recommendation, smart playlists, milestones, track tags/versions, podcast progress, network/offline services, model store, sync and more. `connect/`, `widget/`, `TvActivity.kt`, `playback/together/` add casting/remote/TV/widget/listen-together functions. Most of these lack a desktop equivalent; they are implementation gaps, not universal Windows limitations. This inventory is grouped, not an exhaustive feature-by-feature runtime audit.

## Animation coverage

| Motion | Windows status |
|---|---|
| Sidebar open/close/pin and panel width/reflow | Prior source retained |
| Direct window/panel resizing | Prior source retained |
| Catalogue enter/exit | Existing AnimatedContent crossfade, not full directional/seekable navigation |
| Back / cached collection scroll | Existing Back action and retained page state |
| Shared artwork zoom, Cover Flight, Now Playing transition | Missing |
| Search field morph, mini-player expansion/collapse, optical selection lens | Missing/incomplete |
| Queue/Lyrics supporting pane | Prior width animation; synced lyrics scroll retained |
| Menus/dialogs/popups, coordinated hover/press/focus, responsive grids | Partial; no full motion parity |
| Adaptive palette/loading, scroll-driven artwork and fade | Missing/incomplete |
| Cancellation/reversal/reduced motion | Partial; existing reduced-motion switches retained |

Android phone/tablet transitions, predictive Back, artwork, Search and renderer source are unchanged except requested slider/default/fallback and album-row modifications. Actual device behavior and 120Hz performance are unverified.

## Verification and release blockers
- Both independent Gradle attempts failed before dependency resolution: `java.net.UnknownHostException: services.gradle.org` (Gradle 9.8.0 wrapper). Windows CI uses its previously configured 9.7.0 installer; this invocation uses available root wrapper with `-p desktop` only, not the Windows CI environment. No Android Kotlin compile, Gradle unit test, APK assembly, Windows compile, Windows packaging, authentication, streaming, playback, backup roundtrip or device render was completed.
- Standalone Kotlin: 10,045 new default/marker/shadow/backup assertions passed against Android policy files, and independently 10,045 against desktop snapshot files; Build 5 14,047; Build 6 1,099,204; Build 7 6,032; portable 3,219. Repeated arithmetic/policy assertions, not individual end-to-end tests. The prior default-specific assertions were updated to the requested new values. Existing calibration reference assertions retained.
- Kotlin PSI syntax: 1,501 files, zero errors; XML: 146 parsed. Syntax is not a type/dependency check. New Android DataStore reset test and desktop session serialization test added but not run. No actual slider/album pixels verified.
- Byte comparison confirms no Android playback, data/db, data/stream, data/innertube or Spotify engine file modified, no workflow or version/signing changes. Existing backup code unchanged. One wrapper discovery path retained. No desktop Gradle `../app` reference. Static dependency check passed, not proof independent compilation.
- Complete parity not achieved: do not classify Windows as stable or publish as complete. Remaining native audio, authentication, providers, UI, artwork, advanced animations, system integration and backup compatibility are genuine development work. No new fake functionality claims.

## Build instructions
Android: replace all source parts together, run the existing manual APK workflow; no YAML change or secret change. Windows: retain the already installed revised Build 7 `build-windows.yml`; it runs independent desktop `test packageMsi packageExe createDistributable` and requires MSI/EXE/portable/JVM artifacts. If absent, copy the byte-identical workflow from the supplied companion file into `.github/workflows/build-windows.yml`. Packaging configuration retained, not generated installers. Build version stays 1.0.6 (7).

## Exact file inventory

19 modified, 37 added (including this report), 2025 unchanged, 0 removed. Compared against the exact prior revision archive.

### Modified
- `app/src/main/java/com/prism/music/data/prefs/PrismGlassAppearance.kt`
- `app/src/main/java/com/prism/music/data/prefs/Settings.kt`
- `app/src/main/java/com/prism/music/ui/components/Components.kt`
- `app/src/main/java/com/prism/music/ui/components/Controls.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/LocalMusicScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/SettingsRows.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/ThemeColorsPage.kt`
- `app/src/main/java/com/prism/music/ui/theme/Glass.kt`
- `app/src/main/java/com/prism/music/ui/theme/GlassMaterialPolicy.kt`
- `app/src/test/java/com/prism/music/GlassLookTest.kt`
- `desktop/build.gradle.kts`
- `desktop/src/main/kotlin/com/prism/desktop/CatalogPage.kt`
- `desktop/src/main/kotlin/com/prism/desktop/LocalPlayback.kt`
- `desktop/src/main/kotlin/com/prism/desktop/Main.kt`
- `tools/prism-glass/Build5Regression.kt`
- `tools/prism-glass/Build6Regression.kt`
- `tools/prism-glass/Build7Regression.kt`
- `tools/prism-glass/FinalRefinementRegression.kt`

### Added
- `app/src/main/java/com/prism/music/data/prefs/PrismGlassDefaults.kt`
- `app/src/test/java/com/prism/music/Build7GlassDefaultsTest.kt`
- `desktop/BUILD.md`
- `desktop/LICENSE`
- `desktop/PORTABLE-SNAPSHOT.md`
- `desktop/PORTABLE-SNAPSHOT.sha256`
- `desktop/src/main/kotlin/com/prism/desktop/DesktopSession.kt`
- `desktop/src/main/kotlin/com/prism/music/data/BestPart.kt`
- `desktop/src/main/kotlin/com/prism/music/data/MoodsCache.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/AccountSeen.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/Explore.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/InnerTube.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/Json.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/LiveStreams.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/MusicVideoMatch.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/Parser.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/PlaylistEdits.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/SearchAccount.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/SearchRank.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/SongFacts.kt`
- `desktop/src/main/kotlin/com/prism/music/data/innertube/YouTubeMusic.kt`
- `desktop/src/main/kotlin/com/prism/music/data/lyrics/SharedLyricModels.kt`
- `desktop/src/main/kotlin/com/prism/music/data/model/Models.kt`
- `desktop/src/main/kotlin/com/prism/music/data/prefs/PrismBackupPolicy.kt`
- `desktop/src/main/kotlin/com/prism/music/data/prefs/PrismGlassAppearance.kt`
- `desktop/src/main/kotlin/com/prism/music/data/prefs/PrismGlassDefaults.kt`
- `desktop/src/main/kotlin/com/prism/music/data/prefs/PrismPortablePolicy.kt`
- `desktop/src/main/kotlin/com/prism/music/data/stream/NewPipeDownloader.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/SharedTempo.kt`
- `desktop/src/main/kotlin/com/prism/music/playback/SongAdjustment.kt`
- `desktop/src/main/kotlin/com/prism/music/ui/theme/GlassMaterialPolicy.kt`
- `desktop/src/main/kotlin/com/prism/music/ui/theme/PrismMotionPolicy.kt`
- `desktop/src/main/kotlin/com/prism/music/ui/theme/PrismOptics.kt`
- `desktop/src/main/kotlin/com/prism/music/ui/theme/ScrollOpticsPolicy.kt`
- `desktop/src/test/kotlin/com/prism/desktop/DesktopSessionTest.kt`
- `tools/prism-glass/Build7IsolationRegression.kt`
- `PRISM-GLASS-BUILD-7-PLATFORM-SEPARATION.md`
