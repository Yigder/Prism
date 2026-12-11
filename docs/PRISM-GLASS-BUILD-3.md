# Prism Glass v1.0.2 — Build 3 implementation report

**Status: source candidate; Android compilation and runtime are unverified.** Baseline is the exact Build 2 compile-fix ZIP supplied in the conversation, not upstream or an earlier revision. The previous Build 2 fix is retained. Version name 1.0.2, version code 3, application ID com.jared.prismglass. Developer: Jared Alasa-as. Repository: https://github.com/jared-dot/Prism-Glass. No workflow or signing changes.

## Scope and verification boundaries

The supplied screenshots show sharp rectangular chrome artifacts, inadequate menu blur, dark floating controls over dark artwork, too-short artist photography, pale washed-out collection backgrounds, and the square startup image on black. The supplied 4.905-second recording shows an uncached album's loading spinner followed by initially inset artwork that grows to fill the width. The changes below address identified source paths; no actual Android rendering or audio was observed after changes. Inherited Prism source in Build 2 was available; a separate unmodified upstream checkout and Meld Glass source were not supplied for this pass. Search uses a local gradient treatment rather than a verified direct Meld port.

## Requirement-by-requirement implementation

| # | Area | Source change and remaining limitations |
|---|---|---|
| 1 | Shared Glass | Outer shape clip before the Haze effect, retained inner clip and refraction. Audited capture/shape ordering and chrome usage. This is a targeted boundary fix, not proof of the cause of every rectangular patch; nested sampling, press effects, stale textures and actual GPU artifacts require device testing. |
| 2 | Menus | Shared PrismSheet keeps native cross-window live blur when available; tracks compositor changes without recreating listeners on radius changes, and uses reference-counted Activity-content RenderEffect fallback where a separate window exists on API 31+. Less dimming; user radius retained, tint respected with a fallback floor. Older Android, same-root sheets, independent dialogs and popups are not comprehensively migrated; gesture performance and live blur are unverified. |
| 3 | Tint | Collection floating header uses light translucent tint and black glyphs in light mode; dark tint/white glyphs in dark mode; shared page palettes set text contrast. No continuous local luminance sampling of every glass control; app-wide adaptive tint is partial. |
| 4 | Immersive artwork | Artist fixed hero ratio 1.08:1 height to width; album 1:1. Center crop within fixed bounds; square cover preserved. Restore inherited ArtistTypography genre/audience and saved signature selection; retain inherited title rendering. No new third-party signature asset service or animated logo implementation. Center crop is not subject detection. |
| 5 | Blending | Shared off-main cached crop/mirror bitmap pipeline, moderate blur from .68 and stronger blur from .82, opaque transition to page field by 1.30 hero heights. Decorative paint does not reserve layout space. Native loading fallback uses the same geometry but has a simpler fade, not a precomputed mirrored bitmap. |
| 6 | Adaptive full page | Dominant palette in Light, 34% black blend in Dark, contrast-based Material color scheme, primary and container colors, palette animation unless reduced motion. Artist, Album, Playlist and local details share scheme; some inherited hardcoded colors and alternate layouts may remain. Cannot guarantee every text/art contrast without testing. |
| 7 | Play | Collection primary color uses saved artist color or artwork vibrant fallback, contrasting glyph; Featured Release uses its palette. Three existing controls retained. |
| 8 | Loading | Navigator caches up to 32 tapped browse items; preview shows existing art and title before metadata, with stable ratio. Processed bitmap and direct thumbnail use same crop; ratio keyed cache. Direct routes without preview still use original loading state. High-res imagery can have a different crop/source; first-frame layout in wide/multi-pane and exact preview title alignment still unverified. |
| 9 | Search | Remove external bottom padding for shared chrome; use scroll content padding and a gradual 18dp top gradient. Existing two-stage search/voice/IME code retained. Full sticky-header fade parity with Meld, reachability and keyboard interaction not verified. |
| 10 | Accent | Separate root accent local, tonal decorative variants with contrast checks, mood cards, search moods, Replay/Story gradients, common placeholders, Home profile fallback and About mark. Not exhaustive: inherited heatmaps, charts, individual settings icon surfaces and every branding usage have not been migrated. |
| 11 | Splash | Native starting window default red/pink, monochrome approved note inset drawable and exit fade (reduced-motion aware). Approved launcher icon untouched. System first frame static; saved accent startup, animated entrance, accent-dependent launcher variants and guaranteed no black flash are incomplete. |
| 12 | Alignment | Fixed hero center, centered titles/metadata and inherited balanced controls; no new hardcoded horizontal offsets. Long text, emoji, tablet and actual measurement verification pending. |
| 13 | Per-song adjustments | Provider-prefixed IDs, independent speed/pitch, bounded decode, coalesced writes to shared preferences, reset, auto-save indication, restore on actual media transition and Backup & Restore library classification. Removed obsolete startup-global sliders (legacy stored values remain). No Room schema change. Cast/live/episodes excluded; supported local PCM path uses Media3 parameters. Crossfade/AutoMix/SkipFade are refused if either track has an override; normal tracks retain the existing engine. Adjustment edits blocked during an active blend. This is a conservative fallback, NOT independent overlapping-track processing. Local media IDs may not survive migration to another device; actual restart, backup, repeat/gapless timing, DJ mode, karaoke alignment and first-audible-frame restoration are not verified. |
| 14 | Color separation | Collection palette and user accent separated; root theme stays outside collection scope; neutral base elsewhere; header tint follows theme. Full audit incomplete. |
| 15 | Performance | Reuse existing Haze, bitmap processing/caching, bounded preview/adjustment cache, coalesced writes and no per-frame palette analysis. No Android profiler or HONOR device available; no claim of improved FPS. |
| 16 | Validation/delivery | Standalone regression tests, Kotlin syntax and XML parse, archive comparison, ZIP and split checks. Android compilation, unit/instrumented tests and APK assembly blocked before tasks by Gradle download DNS failure. Device verification required. |

## Audio behavior and safety

The existing engine uses shared speed/pitch state in its overlap paths. Rather than let an incoming or outgoing track inherit an unrelated adjustment, Build 3 denies overlap if either has a non-normal adjustment. Regular transitions remain available. Previously selected global defaults do not automatically become overrides on every song. Shared preferences use the existing backup category; existing DB/queue/download formats unchanged. Reset deletes the current override. A rapid process kill before the 350 ms debounce or explicit flush may lose a last drag. No guarantee about frame-accurate gapless transitions or vocal-removal timing until a real playback test.

## Validation actually performed

- Build 3 pure Kotlin: **5,892** assertions on codec, independent speed/pitch, provider identity, overlap gate and monotone blur ramps.
- Existing lens/appearance/hero pure regression: **4,046** assertions.
- Build 2 chrome/scroll pure regression: **1,031,828** assertions.
- Kotlin PSI parse: zero syntax errors (not dependency/type resolution or Compose compiler verification).
- XML parse: 140 files, zero XML syntax errors.
- Gradle attempted: `./gradlew :app:compileReleaseKotlin :app:testDebugUnitTest :app:assembleRelease --no-daemon --stacktrace`. Failed downloading Gradle 9.8.0 with `java.net.UnknownHostException: services.gradle.org`. No Android tasks executed.
- The prior PlaybackPage test was updated to match removal of the global startup adjustment controls and legacy group redirects; Robolectric tests were not run.
- No APK generated, installed or executed. All device and performance claims are unverified.

## Device / CI acceptance checklist

1. Run existing manual release workflow. Confirm all Kotlin, resource linking, signing and APK packaging pass. Test update over Build 2 with data retained.
2. On HONOR Magic 8 Pro in both themes: fast scroll/reverse, press Play/Pause rapidly, compact navigation, Search tap and keyboard, player opening/closing, menus at varied tint and blur, over dark/light artwork. Look for rectangles and stale backdrop; test reduced motion and low-end/fallback mode.
3. Open cached/uncached artists, albums and playlists from Home/Search/Library and direct routes; compare initial and final geometry, high-res replacement, seam, title contrast, featured controls, long/emoji titles, wide screen layout. Scroll to end: background should remain artwork-derived.
4. Change accent, check discovery, Replay, placeholders, About and settings; cold/warm start and custom accent startup. Verify approved icon and themed launcher.
5. Play A with 0.85x / -3; B with 1.25x / +4; C unchanged. Test independent controls, rapid skip, repeat, shuffle, reset, restart and library backup/restore; verify normal tracks crossfade, adjusted tracks ordinary transition. Test streaming/download/local, PCM and offload output, gapless, DJ, Karaoke and casting independently.
6. Confirm original Queue, Last.fm, Android Auto lyrics, Spotify Canvas, download and sync behavior. Measure frame timing and memory rather than relying on pure geometry checks.

## Exact modified-file inventory

Modified existing files (30):

- `app/build.gradle.kts`
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/data/Backup.kt`
- `app/src/main/java/com/prism/music/playback/PlaybackService.kt`
- `app/src/main/java/com/prism/music/playback/PlayerConnection.kt`
- `app/src/main/java/com/prism/music/ui/Nav.kt`
- `app/src/main/java/com/prism/music/ui/components/Components.kt`
- `app/src/main/java/com/prism/music/ui/components/Frosted.kt`
- `app/src/main/java/com/prism/music/ui/components/MenuMaterial.kt`
- `app/src/main/java/com/prism/music/ui/player/SpeedPitch.kt`
- `app/src/main/java/com/prism/music/ui/screens/AccountScreens.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistTransitionGeometry.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionChrome.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/LocalCollectionDetails.kt`
- `app/src/main/java/com/prism/music/ui/screens/PrismaArtistArtwork.kt`
- `app/src/main/java/com/prism/music/ui/screens/ReplayCards.kt`
- `app/src/main/java/com/prism/music/ui/screens/ReplayScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/ReplayStory.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchLanding.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/BackupAboutPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/PlaybackPage.kt`
- `app/src/main/java/com/prism/music/ui/theme/Glass.kt`
- `app/src/main/java/com/prism/music/ui/theme/Theme.kt`
- `app/src/main/res/values-v31/themes.xml`
- `app/src/main/res/values/themes.xml`
- `app/src/test/java/com/prism/music/PlaybackPageTest.kt`
- `tools/prism-glass/Regression.kt`

New files (6):

- `app/src/main/java/com/prism/music/playback/SongAdjustment.kt`
- `app/src/main/java/com/prism/music/playback/SongAdjustmentStore.kt`
- `app/src/main/java/com/prism/music/ui/theme/GlassDecor.kt`
- `app/src/main/res/drawable/prism_glass_splash_mark.xml`
- `docs/PRISM-GLASS-BUILD-3.md`
- `tools/prism-glass/Build3Regression.kt`

Removed files: **0**. Unchanged existing file entries: **1955**.

All existing entries not listed above are preserved byte-for-byte, including the manual Last.fm workflow, launcher icon assets, Spotify Canvas source, and other functional engines. This does not establish runtime regression-free behavior.
