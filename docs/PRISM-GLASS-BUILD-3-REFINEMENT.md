# Prism Glass v1.0.2 (3) — Build 3 Refinement

Source candidate, not a compiled or device-verified release. Baseline: latest delivered Build 3, reassembled directly from its three source parts. The working ZIP had different ZIP metadata but every uncompressed file was byte-identical. Application ID com.jared.prismglass; versionName 1.0.2; versionCode 3. No signing, workflow or launcher asset change. Developer: Jared Alasa-as. Repository: https://github.com/jared-dot/Prism-Glass.

## Implementation and remaining gaps

| Requirement | Changes and limits |
|---|---|
| 1. Unified material | Shared GlassSurface adaptive mode supplies Regular optics, existing blur/frost preferences, neutral color, shape/shadow and scoped foreground. Floating chrome, selection lens, mini-player, Search and X, expanded Search, collection header/secondary buttons, Featured Release Play and shared FloatingDisc use it. Existing main collection Play buttons stay solid. The old non-glass RoundAction branch and independent custom controls are not all migrated. Flat fallback sources in some controls cannot refract arbitrary content behind them; genuine backdrop coverage and slider behavior require device verification. Menu sliders remain separate. |
| 2. Neutral adaptive | Existing artwork and page palettes estimate background luminance; header uses artwork-top luminance where available. Hysteresis (dark below .27; light above .42; initial .35), neutral black/white inks, contrast-corrected selection accent and animated optical white point. This is page/hero-based, not live per-control pixel luminance sampling, so locally bright/dark areas and scrolling over different images can still choose an inappropriate tone. Foreground changes discretely; white-point transition is animated unless reduced motion. Menu color remains stable during drag. Haze 2.0.1's internal capture is not read back or accessed reflectively. |
| 3. Supporting cards | Common supportingCard modifier reuses Featured Release style: lightweight translucent ink overlay, restrained border, common default 22dp shape. FrostedPanel shares the treatment, including artist supporting statistics and info. Not every recommendation, chart and bespoke panel has been migrated; some legacy card shapes remain. |
| 4. Play colors | Featured Release uses neutral adaptive glass via CollectionGlassAction; main Artist/Album/Playlist Play buttons and three-control arrangement are retained. |
| 5. Contrast | Collection active row title and PlayingBars use contrast-checked page highlight even if old preference is off. Metadata, muted row icons and overflow use contrast-corrected secondary ink. Collection scheme and readableOn choose the higher-contrast endpoint. Artist and album header/status-bar tone uses artwork-top estimate. Not an exhaustive check of every hardcoded foreground, translucent card, or moving backdrop. |
| 6. Playback selection | Removed the video-specific automatic showPlayer event from PlayerConnection. Recognition result's regular Play no longer opens player; explicit Lyrics action does. Existing tap-song queue behavior and video playback paths preserved. Explicit Watch/deep-link/player actions retained. No physical-device browsing, streaming/download/local-video validation. |
| 7. Menu dismissal | Shared PrismSheet derives exposure from live sheet offset and measured height; drives native/fallback blur radius, dim scrim and tint. Cancelled hide no longer unconditionally finishes dismissal. Radius updates use existing native-window listener and reference-counted RenderEffect. Same-root and independent windows/dialogs still have limitations, and native dim/gesture cancellation/reopen behavior is unverified. The measured exposure is an approximation, not a proven synchronized Android animation. |
| 8. Rectangular patches | Adaptive optical layer isolated from interactive content/ripples; explicit clipped Haze source selection and ClearWhenUnavailable retention; the nav selection lens samples the underlying page rather than a second rendered glass layer. Avoids neighbor feedback and stale removed sources in these paths without disabling refraction or masking by raising opacity. This is a source-level correction for suspected causes; root cause of all rectangular artifacts, shader behavior, actual GPU invalidation and rapid-press rendering not established. Lens appearance may differ and must be tested. |
| 9. Preservation/performance | Reuses source capture and artwork palette infrastructure. No screenshot/pixel readbacks, no per-frame bitmap extraction, no new audio processing. Additional hero and flat source layers have a GPU cost not measured on device. Existing Now Playing visuals and Spotify authentication/Canvas files not edited. Per-song adjustment logic, immersive hero geometry, typography, artwork cache, accent branding and splash unchanged outside shared affected code. Existing Build 3 limitations still apply. |
| 10. Validation | Source tests and packaging verified; Android compilation, Gradle tests, APK assembly and real interaction/visual tests blocked/unexecuted. |

## Validation performed

- Standalone pure Kotlin tests compiled against current production sources: 11,870 new hysteresis and sheet-exposure assertions; 5,892 existing Build 3 adjustment/blur-ramp assertions; 1,031,828 existing chrome geometry/preference/scroll assertions; 4,046 existing lens/hero/appearance assertions. All passed. These are logic tests, not Compose rendering tests.
- Kotlin PSI parser: 1,437 Kotlin/KTS files, zero syntax errors. This does not verify type resolution, dependency APIs or Compose compiler behavior.
- Attempted `./gradlew :app:compileReleaseKotlin :app:testDebugUnitTest :app:assembleRelease --no-daemon --stacktrace`. Gradle wrapper failed downloading 9.8.0 (`java.net.UnknownHostException: services.gradle.org`). No Android compilation, Gradle unit tests or APK assembly ran. No emulator or physical device test performed.
- Reassembly, ZIP CRC, exact file comparison and size cap checked. Version and application ID unchanged. All entries outside the inventory preserved byte-for-byte.

## Device / CI acceptance checks

1. Run the existing manual release workflow, install over Build 3 and confirm data, settings and signature retained.
2. Change global blur and tint sliders, inspect each expanded/compact nav and mini-player state, lens, Search/X/field, back/share/overflow, collection secondary controls and Featured Release button. Verify independent menu settings. Try bright/dark/colorful artwork in both system themes and reduced motion.
3. Scroll across strongly contrasting artwork and content; check neutral tone selection, foreground, selected accent and flicker. Check cards, artist stats, song title, overflow, metadata and header/status icons. Confirm main Play colors remain artwork-adaptive.
4. Tap Play/Pause, Search and tabs rapidly; drag lens; reverse scroll; animate Search and player. Inspect neighboring glass for sharp rectangles, seams, stale frames and unexpected tint. Check actual GPU frame times and memory.
5. Drag shared menus slowly and quickly; cancel swipe; dismiss via Back/outside tap; reopen immediately. Verify blur, tint and dim move with the sheet and underlying content becomes sharp without residual blur. Check separately hosted dialogs/popups and cross-window blur disabled.
6. Tap ordinary songs, videos, local and downloaded items from search/collection/Library. Verify page and scroll retention, playback continuity, queue, explicit Watch/Open Player, Canvas, lyrics, Android Auto, speed/pitch and other preserved functions.

## Exact modified-file inventory

Modified existing files (17):

- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/PrismGlassChrome.kt`
- `app/src/main/java/com/prism/music/PrismaFloatingNav.kt`
- `app/src/main/java/com/prism/music/playback/PlayerConnection.kt`
- `app/src/main/java/com/prism/music/ui/components/Components.kt`
- `app/src/main/java/com/prism/music/ui/components/Design.kt`
- `app/src/main/java/com/prism/music/ui/components/Frosted.kt`
- `app/src/main/java/com/prism/music/ui/components/MenuMaterial.kt`
- `app/src/main/java/com/prism/music/ui/player/MiniPlayer.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionChrome.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/RecognizeScreens.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/prism/music/ui/theme/Backdrops.kt`
- `app/src/main/java/com/prism/music/ui/theme/Glass.kt`
- `app/src/main/java/com/prism/music/ui/theme/Spectrum.kt`

New files (4):

- `app/src/main/java/com/prism/music/ui/theme/AdaptiveGlass.kt`
- `app/src/main/java/com/prism/music/ui/theme/GlassMaterialPolicy.kt`
- `docs/PRISM-GLASS-BUILD-3-REFINEMENT.md`
- `tools/prism-glass/RefinementRegression.kt`

Removed files: 0. Unchanged existing file entries: 1974.
