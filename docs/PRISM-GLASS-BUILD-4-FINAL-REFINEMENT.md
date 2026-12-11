# Prism Glass v1.0.3 (4) — Final Release Refinement candidate

Baseline: the three source parts uploaded with the latest refinement request. Reassembled ZIP SHA-256 `3fee2e476183358a9861dc757000528c600815036c4ef79c6226684e3028da85`. Confirmed applicationId com.jared.prismglass, versionName 1.0.3, versionCode 4, all three Haze dependencies 2.2.0 and prior compile corrections. User reports rectangular artifacts resolved in that baseline. This candidate is not device-tested or a verified stable release. No YAML replacement.

## Changes and outstanding acceptance gates

1. Optical calibration: Haze 2.2.0 documents a 0.7dp exterior outline and a 1dp interior rim band in its presets. Explicitly disabled those decorative strokes in the shared optical style (`edgeOutline(Color.Transparent, 0.dp)`, `rimHighlight(0f, 0.dp, 0f)`); retained optical shape, page-only source selection, foreground/optical separation and source-retention policy. Directional TopStart light, 1.5dp edge softness, lower edge shadow/specular and softer 0.4dp fading fallback gradient. No opacity workaround. Lens specular .18 (was .25). Existing Haze presets still supply properties not explicitly overridden. Build 3 archive itself unavailable; comparison is to the user's supplied pre-upgrade values and Haze baseline documentation, not a rendered comparison.

| Material | Prior specular / edge shadow / ambient / contrast / white point | Calibrated |
|---|---|---|
| Regular light | .48 / .14 / .15 / 0 / .55 | .40 / .06 / .15 / 0 / .55 |
| Regular dark | .38 / .32 / .08 / .08 / -.22 | .32 / .12 / .08 / .08 / -.22 |
| Clear light | .55 / .10 / .42 / .08 / .17 | .44 / .05 / .30 / .08 / .17 |
| Clear dark | .42 / .25 / .22 / .12 / -.18 | .34 / .10 / .18 / .12 / -.18 |

Regular explicit strength .7, height .15, displacement 48dp, detail 0, edge profile 20dp; Clear .85, .35, 56dp, .76, 28dp; depth 1. Existing adaptive floating surfaces still use Regular (inherited Build 4 policy). Haze 2.2.0 docs: https://chrisbanes.github.io/haze/2.2.0/effects/glass/ . Exact optical match, edge luminance/reflection spread, GPU paths and no recurrence of rectangular artifacts not verified.

2. Blur: range 0..1, default .3; regular radius responsive 20/24/25dp at full scale, Clear 8dp, frosted 8/28dp. All use linear scale and return exactly zero radius at zero. Refraction and other optical properties are retained. Remembered style reads current look state; no new capture. Slider displays numeric percentage without a 100% detent for blur; menu blur independent. On-device Haze zero-blur implementation and appearance remain untested. Prior >100% saved values clamp to 100%; raw stored value is not rewritten.

3. Glass foreground: pure black/white primary, secondary #3C3C43 or #EBEBF5 at 60% alpha, light selected accent and dark contrast-adjusted accent. Existing root tone shared by adaptive chrome and in-page controls. Main tabs use full primary foreground instead of dim unselected animation. Some nonadaptive/legacy controls may retain inherited inks; actual composited contrast not measured.

4. Standard pages: final standard Material color scheme sets light #FFFFFF / #F2F2F7 / #FFFFFF, dark #000000 / #1C1C1E / #2C2C2E, black/white ink, transparent surface tint. Standard ScreenBackdrop draws neutral page or grouped Settings; inherited ambient frost and noise removed there. This intentionally supersedes old frosted page/tonal/custom backdrop preferences for ordinary pages. Existing collection/Now Playing artwork-specific renderers remain. Not every screen-specific explicit fill audited.

5. Artwork protection: retained original hero/mirror generation, crop, cached thumbnails, content sizing, title typography, adaptive play and height-aware terminal guard. Moved upper gradient into the artwork sharedBounds container so it can travel with artwork rather than disappearing before it. Extension stays separate with matching fade. A measured header is used; provisional first frame may differ. Actual reverse transition effects, corner radius, mirrored extension and metadata synchronization remain partial. Playlist cover stays inset. Existing player palette producer is unchanged, and collection callers use destination-keyed palette lookup.

6. Foreground stability: separated per-entry collection background/ink from animated global chrome. Destination cached palette is used immediately; unknown art gets compatible dark neutral provisional (#555555 / #202020), then background and ink change together across contrast families, animate within a family. Registry publishes destination target rather than animated source color. Source and destination content use their own theme. Root chrome still uses the existing 360ms root transition, not a universal seekable page-appearance controller. Actual flicker, unknown-art flashes and gesture-progress synchronization not confirmed. Reviewed the supplied regression recording and screenshots; not a comparison of revised APK.

7. Search: removed the stationary 18dp gradient strip under Search heading; neutral standard background removes inherited ambient grain. Search's header is a separate layout row with no content rendered underneath, so the unnecessary scrim was removed. A new progressive scroll-under header was not implemented. Layout, search/filter results and floating controls otherwise retained.

8. Predictive Back: retained native Navigation Compose pop ownership and callbacks, changed ordinary page reverse reveal to 15% parallax. No competing global handler. First-stage Search owns an enabled-only PredictiveBackHandler, direct gesture seeking with cancellation/commit; active Search route exposes its native transition exit to chrome so the field can contract with the pop. Artwork overlay now includes its upper fade. Main Now Playing has a predictive handler: seek CoverFlight progress or vertical dismiss translation directly, animate on cancellation/commit, suppress duplicate flight after completed gesture, use existing measured metadata flight and snap ink endpoints. Native internal Back handlers for Lyrics, Queue, fullscreen, stats, Mixing and other sheets/dialogs/popups remain; universal predictive Back, complete overlay coordinator/ownership, velocity-aware settling, all effects and status bars, navigation appearance progress, alternative player layouts, RTL and both-edge behavior are not completed/verified. No guarantee of zero premature layer disappearance or continuous reversal in all routes. CoverFlight and Search changes require device testing. Existing open/close engine retained.

9. Defaults: 191 typed entries in PrismGlassAppearance (including dynamic Home template) mapped from the supplied settings-only archive and explicit overrides; verified 191 key/type pairs. Only whitelisted settings values in source, no original ZIP/cache/stems/credentials/listening data. Text contrast STANDARD, glass .8/.3, menu .7/15dp, existing Monochrome Light launcher default. Virtual defaults are read for missing stored values, no migration overwrites explicit stored preferences; reset pages and global Reset to Prism Glass defaults remove applicable keys to use the same baseline. Legacy/incompatible forced geometry, standard theme backgrounds, performance mode and other existing normalization still take precedence. Year template changes to current year when resolved, not a baked year. Reset does not clear music/account DB. Actual fresh install/reset/update behavior and semantic compatibility of every enum still need Android tests. Explicit customization values outside new blur range are displayed clamped.

10. Backup: centralized PrismBackupPolicy uses exact package ID, format, version code and appearance schema; known historical same-package v1–4 format-2 accepted as native with schema absent. Unknown/foreign/unsupported appearance schema cannot restore visual prefs. Legacy settings merge allowlisted nonvisual fields; native restores supported known fields. Type-tag validation rejects wrong types and nonfinite floats; separate account selection retained. Raw legacy DataStore and arbitrary settings paths never copied, old Looks/settings file blocked; library ordering protected on legacy restores; recognized library/history/download/song-adjustment stores retain existing part handling. Native current manifests identify appearance schema 1 and launcher choice. Legacy format-1 raw-only settings cannot currently import their nonvisual fields, but recognized music parts are still restored. Legacy unknown functional fields outside allowlist also remain untouched. Independent files for removed customizations are intentionally not restored. Full file restore behavior, library schema compatibility, account handling and native/legacy round-trip unverified on Android; no blanket assertion of all backup formats working. Origin metadata is compatibility classification, not a cryptographic authentication guarantee.

11. Performance: retained Haze capture ownership, no new GPU readback, no bitmap generation per animation frame. Remembered style reads state; existing palette caching retained. No comprehensive rendered-screen audit, memory/refresh-rate profiling or 120Hz measurement. Protected original playback, Spotify/Canvas, workflows and build files are byte-identical. Some earlier Build 4 incomplete items remain.

## Actual validation

- Gradle command `bash gradlew :app:compileReleaseKotlin :app:testReleaseUnitTest :app:assembleRelease --no-daemon --stacktrace` failed before compilation: `UnknownHostException: services.gradle.org` while downloading Gradle 9.8.0. Android compile, full Gradle suite and APK assembly not executed successfully. API-level type resolution remains unverified.
- Standalone production-policy/geometry regression: 360 final-refinement assertions including 191 typed official defaults, legacy/native classification, zero-to-full blur, progress reversal; 160,532 artwork geometry/reference-opacity assertions; 1,031,828 chrome geometry/scroll/direction assertions. Passed. Counts are loop assertions, not device test cases. Kotlin PSI parsed 1,447 Kotlin/KTS files with zero syntax errors; XML parser passed 146 files. Existing Android blur tests revised; not executed. Other pre-existing upstream settings snapshots/tests may require updates for intentional policy changes.
- No emulator, physical phone, actual rendered revised frames or full backup restore tests. Existing screenshots/video document baseline only. Full predictive motion and release acceptance gates remain open.

## Required release verification

Build via the unchanged GitHub workflow. Install over the working Build 4, confirm signing and data. Inspect matched light/dark/artwork scenes at blur 0/25/30/50/75/100%; compare edge thickness/highlights with reference and confirm rapid Play/Pause/Search still artifact-free. Test cold/cached Artist/Album/Playlist, header blend, white-first contrast, Search neutral header, exact background colors. Test Back at 1/10/25/50/75/95%, hold/reverse/cancel/commit, both edges, RTL, keyboard and reduced motion. Specifically verify Search field/chrome, CoverFlight on/off, artwork overlay and every internal overlay before claiming universal gesture support. Test fresh install, Reset, existing upgrade, legacy original Prism restore and native round-trip using disposable test accounts/data. Profile on HONOR Magic 8 Pro. Do not label stable until these pass.

## Exact modified-file inventory

36 modified, 3 added (including report), 1978 byte-identical existing files, 0 removed.

### Modified
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/PrismGlassChrome.kt`
- `app/src/main/java/com/prism/music/data/Backup.kt`
- `app/src/main/java/com/prism/music/data/prefs/PrismGlassAppearance.kt`
- `app/src/main/java/com/prism/music/data/prefs/Settings.kt`
- `app/src/main/java/com/prism/music/ui/CollectionNavigation.kt`
- `app/src/main/java/com/prism/music/ui/components/Frosted.kt`
- `app/src/main/java/com/prism/music/ui/player/CoverFlight.kt`
- `app/src/main/java/com/prism/music/ui/player/NowPlaying.kt`
- `app/src/main/java/com/prism/music/ui/screens/BlendScreens.kt`
- `app/src/main/java/com/prism/music/ui/screens/CatalogueScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/PrismaArtistArtwork.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/AccountsSharingPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/BackupAboutPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/CarPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/DownloadsDataPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/GesturesButtonsPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/HomeLibraryPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/LyricsSingPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/PlaybackPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/PlayerParts.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/RecommendationsHistoryPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/SoundQualityPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/SpeakersTvsBrowserPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/TabsMiniPlayerPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/TextIconsPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/ThemeColorsPage.kt`
- `app/src/main/java/com/prism/music/ui/theme/AdaptiveGlass.kt`
- `app/src/main/java/com/prism/music/ui/theme/Backdrops.kt`
- `app/src/main/java/com/prism/music/ui/theme/Glass.kt`
- `app/src/main/java/com/prism/music/ui/theme/GlassMaterialPolicy.kt`
- `app/src/main/java/com/prism/music/ui/theme/Theme.kt`
- `app/src/test/java/com/prism/music/Glass429Test.kt`
- `app/src/test/java/com/prism/music/GlassLookTest.kt`
- `tools/prism-glass/Regression.kt`

### Added
- `app/src/main/java/com/prism/music/data/prefs/PrismBackupPolicy.kt`
- `tools/prism-glass/FinalRefinementRegression.kt`
- `docs/PRISM-GLASS-BUILD-4-FINAL-REFINEMENT.md`
