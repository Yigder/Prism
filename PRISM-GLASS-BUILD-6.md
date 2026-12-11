# Prism Glass — Build 6 Final Refinement

Version 1.0.5 (6), application ID com.jared.prismglass. Exact baseline: Build 5 archive SHA-256 `7274f276499c53f2c308a671364a13c1762de0b0f6b254be22977281d8fb78a7`. Haze/Haze Blur/Haze Glass 2.2.0. Persistent signing, existing workflow, database and preferences unchanged. Development candidate, not a compiled or device-verified release.

## 1. Technical references reviewed

- Apple WWDC 2026 session 102: content diffusion, darkened edges, brighter highlights and user appearance adjustments; used as a qualitative target. https://developer.apple.com/videos/play/wwdc2026/102/
- Apple WWDC 2025 session 219: material and motion relationships. https://developer.apple.com/videos/play/wwdc2025/219/
- Apple HIG Materials: separate functional glass from content, preserve legibility. https://developer.apple.com/design/human-interface-guidelines/materials
- Haze 2.2 Glass: rimHighlight, edgeOutline, lightPosition, edgeSoftness and optical presets. https://chrisbanes.github.io/haze/2.2.0/effects/glass/
- Apple HIG Scroll Views: scroll-edge effects and content hierarchy. https://developer.apple.com/design/human-interface-guidelines/scroll-views
- Apple WWDC 2024 session 10151: geometry-driven scroll effects. https://developer.apple.com/videos/play/wwdc2024/10151/
- Haze 2.2 Blur: progressive effects, masks and state-driven style. https://chrisbanes.github.io/haze/2.2.0/blur/usage/
- 9to5Mac June 19, 2026: reported artwork-driven Artist presentation and related Apple Music design changes; not a complete specification of Album motion. https://9to5mac.com/2026/06/19/apple-music-in-ios-27-introduces-new-design-changes-in-two-key-areas/
- Reddit SwiftUI discussion: anecdotal scroll-edge timing discussion; not normative API documentation. https://www.reddit.com/r/SwiftUI/comments/1ufttq4/delaying_top_scrolledgeeffect/

These references do not provide proprietary Apple numerical shader parameters; values below are our calibration, not a measured 1:1 reproduction.

## 2. Optical calibration

The stable Build 4/5 shared source and interaction/shape masks are retained. Shared remembered styles read live state, adaptive controls honor Regular/Clear, and both compact and expanded geometry use stable adaptive Regular radius (24 dp maximum) or Clear (8 dp maximum). Nonadaptive responsive radius behavior retained. The existing blur preference scales to exactly 0 dp at 0%; independent scroll/hero effects may still blur their respective content. No extra optical sliders.

| Material | Specular | Rim | Side | Edge shadow alpha | Ambient | Outline black alpha | Outline end strength |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Regular Light | .48 | .70 | .05 | .14 | .15 | .32 | .42 |
| Regular Dark | .48 | .45 | .10 | .22 | .12 | .28 | .10 |
| Clear Light | .55 | 1.00 | .05 | .10 | .30 | .32 | 0 |
| Clear Dark | .52 | .55 | .10 | .18 | .22 | .26 | 0 |

Rim width 1 dp, edge softness 1.2 dp, light bias (-.25,-.65), native outline width .55 dp. Outline alpha deliberately reduced from proposed .58/.60 and width reduced from .7 dp to avoid the previous heavy stroke. The lens has no outer outline, a softer rim (.45 times visibility), lower specular (.52 times) and lower shadow (.40 times); retained non-liquid fallback gradient border, not layered over native optical surfaces. Highlight control normalized to default .65; color wash default .55 and charcoal veil #525254 with .363 alpha yields nominal #1E1E1F over black by simple sRGB source-over; real Haze composite depends on shader and backdrop. Refraction and masking retained. No actual calibrated screenshots or measured Apple/device match available.

## 3. Adaptive scroll-edge

New bottom edge height derives from the animated chrome geometry, bottom inset and session strip. Starts nominally 52 dp above highest bottom control (60 dp includes bottom gap). Opacity stops 0/.12/.45/.80 at 0/.30/.65/1. Palette follows the existing root background; standard black/white and collection adaptive colors remain separate. Existing source includes the tint gradient. A sibling Haze blur reads the same source (20 dp max, progressive and masked), drawn behind glass without adding another capture or recursive sampling. Important limitation: the glass samples the tinted page source, not the sibling's already-blurred output; this deliberately avoids capture recursion. Visual composite is layered but strict pre-blurred glass-input equivalence is not established. Existing shadows retained; supplementary offsets/blur not separately recalibrated. Blur disabled on old SDK, disabled glass/performance paths and hidden-player conditions as appropriate. Gradient remains independent of glass blur. Insets/keyboard/Search and geometry wired to existing state; physical continuity and performance unverified.

## 4. Dynamic hero blur

Album, Artist and local collection artwork feed actual hero-height normalized LazyList scroll progress to a shared blur curve: 0, 3, 10, 20, 28 dp at 0, .25, .5, .75, 1. Piecewise interpolation, no independent timed animation, no new bitmap decode/readback. A remembered Haze Content blur affects only the visible hero image group, not text, signatures, controls or metadata. Offscreen and zero-progress effects are disabled; pull/stretch remains sharp. Existing processed mirror, static progressive blur, geometry and shared artwork container are preserved. Top fade uses a late smoothstep (.62–1) as artwork leaves. Existing shared bounds and native predictive navigation retained; full held/cancelled gesture and mirror seam behavior still require device tests. Runtime extra blur requires supported GPU API and nonperformance mode. No new collapsing layout. Hero-only blur may differ from the already-blurred mirror at intermediate scroll positions; physical seam validation needed.

## 5. Compact navigation and Search

Removed material fallback swapping during optical lens morph and unified adaptive blur max across compact/expanded geometry. Lens visibility, selection treatment and content fade follow geometry; lens clamped to available capsule bounds to avoid protruding. Root adaptive material unchanged. Search width now grows directly from original compact state without expanding tabs first. Expanded-origin Search retains expanded origin; compact with mini-player uses separate clearance/lift phase to prevent overlapping bounds, while absent mini-player needs no lift phase. Reversal preserves prior compact/expanded origin. First-stage state remains set during route handoff until active Search takes ownership; existing keyboard, route and predictive handlers retained. Regression geometry checks exercise reversals, narrow/wide widths, no-mini and partial mini visibility, collision constraints. No real-frame proof of absence of gray flashes, stretched tails, or interruption artifacts.

## 6. Collection UI

Album/Single numbered rows use title-only presentation, retaining artwork, track number, explicit/like/download/video badges, playing indicator, overflow and accessible row dimensions. Underlying artist/album data unchanged. Mixed-artist lists retain the subtitle. Artist New Release card circular Play and reserved space removed; entire card still opens release, artwork/metadata/tint and primary collection Play retained. Existing layout retained otherwise.

## 7. Preservation and validation

- Existing official preference registry (193 entries), legacy restore filtering, glass tint 80%, blur 30% (0–100%), menu tint 70%, menu blur 15 dp and Standard contrast unchanged. Build 5 wash/highlights controls retained; no additional slider. No database, playback, authentication, Spotify Canvas, launcher or workflow changes. 432 protected file entries byte-identical. Build script changes only version fields.
- Standalone Kotlin: Build 6 1,099,204 assertions; chrome 1,027,903; Build 5 14,047; final refinement 362 (193 typed defaults); Build 4 geometry 160,532; Build 3 5,892; sheet policy 11,870; lens/artwork/preferences 4,128; historical sampling policy 18,112. All passed. These are repeated pure geometry/logic assertions, not physical-device tests. Existing Android unit geometry test adjusted to new contract; not executed by Gradle.
- Kotlin PSI syntax: 1,451 files, no syntax errors. XML parse: 146 files passed. No Kotlin type-resolution guarantee.
- Attempted `./gradlew :app:compileReleaseKotlin :app:testReleaseUnitTest :app:assembleRelease --no-daemon --stacktrace`. Blocked before compilation by Gradle 9.8.0 distribution download: `java.net.UnknownHostException: services.gradle.org`. Android compile, Gradle suite, APK assembly and actual Haze API linkage unverified.
- No Android device/GPU available. No measured 120 Hz performance, no actual intermediate frame comparison, no full predictive Back verification. Previously reported partial predictive coverage is not completed by this refinement. No additional sources or uploads required. Do not label stable until CI and device acceptance complete.
- Device acceptance: both styles/themes, pure white/black and artwork; blur at 0/25/30/50/75/100; wash/highlight default and extremes; edge tint/blur above each chrome state; hero scroll and stretch, reversal, held Back/cancel, cache miss; rapid morph/play/pause, two-stage Search with/without mini, keyboard/Back, no gray flash/tails/rectangles; title-only album rows vs mixed rows; featured card opens release; user settings/update/restore and playback/Canvas continuity. Measure frame times, GPU/memory and check 120 Hz on HONOR Magic 8 Pro.

## 8. Exact source inventory

15 modified, 4 added (including this report), 2004 unchanged, 0 removed.

### Modified
- `app/build.gradle.kts`
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/PrismChromeGeometry.kt`
- `app/src/main/java/com/prism/music/PrismGlassChrome.kt`
- `app/src/main/java/com/prism/music/PrismaFloatingNav.kt`
- `app/src/main/java/com/prism/music/ui/components/Components.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/LocalCollectionDetails.kt`
- `app/src/main/java/com/prism/music/ui/screens/LocalMusicScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/PrismaArtistArtwork.kt`
- `app/src/main/java/com/prism/music/ui/theme/Glass.kt`
- `app/src/main/java/com/prism/music/ui/theme/GlassMaterialPolicy.kt`
- `app/src/test/java/com/prism/music/PrismScrollAdaptiveTest.kt`
- `tools/prism-glass/ChromeRegression.kt`

### Added
- `app/src/main/java/com/prism/music/ui/theme/ChromeScrollEdge.kt`
- `app/src/main/java/com/prism/music/ui/theme/ScrollOpticsPolicy.kt`
- `tools/prism-glass/Build6Regression.kt`
- `PRISM-GLASS-BUILD-6.md`

## Delivery
Replace all numbered source parts together and run existing manual release workflow. No YAML replacement or signing secret changes.
