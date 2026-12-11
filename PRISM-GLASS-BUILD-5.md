# Prism Glass v1.0.4 (Build 5) — root headers and optical refinement

Baseline: exact reassembly of supplied Build 4 parts, SHA-256 `252a58e9a973ef42e807dfa4a0bf7ab3b45a14c150db721fb81ace8c97cce2aa`. Baseline version 1.0.3 (4), Haze 2.2.0. Build 5 version 1.0.4 (5), application ID `com.jared.prismglass`, Haze / Haze Blur / Haze Glass 2.2.0. No workflow replacement. Signing, database schema, playback and Canvas/authentication code retained. Development candidate, not compiled or device verified.

## Changes

- Home: new `TITLE_ONLY` header mode, labeled Home only. Settings > Home & Library > Home header, also Customize Home > Top of Home > Style. Uses same ScreenHeader as Library, Search and Podcasts: minimum 48 dp content row, common horizontal and vertical insets, page title typography and centered 42 dp actions. Existing greeting/date, just-buttons, picture and now-playing options preserved. Previous saved header selection and official greeting default retained (new mode is opt-in). Continue/Rewind is hidden only in the new mode; the corresponding content/features are not deleted. Root headers can grow with accessibility font sizes. Existing Home scrolling vs fixed other root header behavior retained.
- Podcasts root: no Back button or duplicate title / reserved subpage title bar. Fixed shared root header and lazy content list retain bottom insets, wide-window gutter, search, feeds, episodes, empty/error states, navigation and playback. Nested podcast show pages retain Back.
- Liquid Glass: add neutral wash to adaptive Haze material, using #F2F2F7 for light and #525254 for dark. Default color wash 55%, main veil alpha .363, neutral dark selection lens #101012 and light #C6C6CA, lens alpha .384. Lens retains a minimal .12 alpha selection cue even at zero wash. At 55%, white-point strength is multiplied by .7525 and chroma by .901; dark neutral surfaces are intended to be more visible on black. Softness 1.5 -> 2 dp; specular intensity is previous base * highlights * 2.2, clamped 0..1. Default highlights 65% gives 1.43x previous specular (Regular light .572, dark .4576; lens .3575 using base .25). No separate outline or interior rim band. No new page capture, change to optical bounds or Haze dependency. Blur remains 0–100% and independent of wash; existing tint 80% and blur 30% defaults preserved. Existing artwork palette and contrast systems untouched. Frosted adaptive fallback uses the same dark wash color blend; non-liquid paths cannot render genuine directional refraction/highlights. These are visual tuning choices based on supplied screenshots, not a verified 1:1 reproduction of Apple's proprietary shader. Actual shader order, composited color, perceived edge and lens definition require device A/B comparison.
- Settings > Appearance > Theme & colors > Glass: Glass color wash and Glass highlights, each 0–100%; saved by existing SliderRow when drag completes. New preferences are typed, clamped, included in official defaults and native backup allowlist / look registry; legacy restores cannot set them. Existing users retain old preference values; missing new keys use defaults. Both global and Theme & colors reset paths include them. Existing independent menu settings preserved.
- Predictive Back: supplied 10328.mp4 contact frames show album title/artist and header glyphs disappearing before the actual page transition completes. Compose sharedBounds draws artwork in an overlay over ordinary foregrounds. New helper elevates overlapping title/metadata and header glyphs into shared transition overlay, above artwork, with alpha tied to Navigation Compose's visibility transition and late exit easing. Linked album predictive pop uses a late fade; Artist signature/subscriber text follows the same helper. Existing native predictive-pop ownership, shared artwork bounds and reduced motion remain. No extra handler, no optical parent alpha layer. Because the optical header backgrounds remain in their existing layers, exact synchronization of their own fade during held gestures is not guaranteed. This is a targeted refinement, not an exhaustive rewrite of Back transitions. Held/reversed/cancelled gestures and scroll clipping are physically unverified. API reference: https://developer.android.com/reference/kotlin/androidx/compose/animation/SharedTransitionScope .

## Validation

- 14,047 new pure Kotlin material/default/backup assertions passed; 362 prior final refinement assertions passed (193 typed defaults); 160,532 artwork geometry assertions passed; 1,031,828 navigation/scroll geometry assertions passed. These are repeated numeric/policy assertions, not Android UI cases.
- Kotlin/KTS PSI parse: 1,448 files, zero syntax errors; not type resolution or Android compilation.
- Attempted `./gradlew :app:compileReleaseKotlin :app:testReleaseUnitTest :app:assembleRelease --no-daemon --stacktrace`. Blocked at Gradle 9.8.0 download: `java.net.UnknownHostException: services.gradle.org`. No Gradle unit tests, Android compile or APK assembly completed. New Compose overlay code and shader adjustments require actual build and runtime validation.
- Existing CustomizeHomePageTest updated for the title-only option; not run.
- Archive CRC, reassembly, size cap and exact baseline diff checked; protected workflow / playback / database / Spotify/Canvas-named source / launcher files unchanged (295 entries). No personal files added.

## Device acceptance

Switch Home header to Home only, compare all four root header baselines, check Podcasts root and nested shows, switch to old Home modes, test both new sliders at 0/25/50/75/100 and reset/backup, inspect dark glass over pure black and colored artwork and selected lens at rest and on press, verify light mode, blur zero and separate Search, test Play/Pause and rapid Search for rectangular artifacts, hold/reverse/cancel album Back at small and intermediate progress, confirm artwork/text/glyphs stay visible and original scroll returns. Check regular and reduced motion, performance and existing playback/Canvas. No claim of pixel-perfect matching or release readiness before these tests.

## Exact inventory

Modified: 21. Added: 2. Removed: 0. Unchanged: 1996.

### Modified files
- `app/build.gradle.kts`
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/PrismaFloatingNav.kt`
- `app/src/main/java/com/prism/music/data/prefs/PrismBackupPolicy.kt`
- `app/src/main/java/com/prism/music/data/prefs/PrismGlassAppearance.kt`
- `app/src/main/java/com/prism/music/data/prefs/Settings.kt`
- `app/src/main/java/com/prism/music/ui/CollectionNavigation.kt`
- `app/src/main/java/com/prism/music/ui/components/Design.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/CatalogueScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionChrome.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/HomeScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/PodcastsScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/HomeLibraryPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/ThemeColorsPage.kt`
- `app/src/main/java/com/prism/music/ui/theme/AdaptiveGlass.kt`
- `app/src/main/java/com/prism/music/ui/theme/Glass.kt`
- `app/src/main/java/com/prism/music/ui/theme/GlassMaterialPolicy.kt`
- `app/src/test/java/com/prism/music/CustomizeHomePageTest.kt`

### Added files
- `tools/prism-glass/Build5Regression.kt`
- `PRISM-GLASS-BUILD-5.md`
