# Prism Glass v1.0.3 (Build 4) — implementation and release gate

Baseline: the exact reassembled Build 3 Additional Refinement ZIP (SHA-256 `01f17d23f1c838278a18dd2a0292cc7e1971752c55041b8fa97c22beebaaab13`). Application ID `com.jared.prismglass`; versionName 1.0.3; versionCode 4. Developer Jared Alasa-as. Existing workflow, persistent signing inputs, data schema and attribution retained. **Development candidate only: rectangular-artifact release gate remains open.**

## Source changes and limitations

1. **Glass architecture / Haze:** upgraded all three artifacts to 2.2.0, migrated production and test references to public GlassOptics.regular/clear, and upgraded Kotlin plugins from 2.4.20 to 2.4.21 to align with Haze. Removed the nested Compose GraphicsLayer page readback and all per-control probes. Floating chrome uses the existing Haze page source, with explicit source selection and ClearWhenUnavailable retention. Remembered style programs read the root tone state; foreground interactions are separate from the optical layer. Removed the redundant mini-player pull alpha and Search rectangular clipping; retained one temporary alpha layer only for keyboard-driven mini-player retraction to avoid an abrupt hide. Navigation lens samples the same source and stays mounted in expanded mode instead of being created on every press; it is suppressed during Search contraction. Transparent Play/Pause and separate Search remain. Existing local collection header sources remain isolated for in-page controls to prevent self-sampling. These are source-confirmed risk factors and corrections, not a confirmed GPU root cause. Haze still owns per-effect processing; experimental input-sharing, native backdrop and container merging were not enabled without measurements. Individual A/B rendering diagnosis and zero-artifact verification are blocked by unavailable device/compiled APK.
2. **Adaptive appearance:** one root-owned 360 ms Compose transition provides the destination background and neutral glass tone; hysteresis is reset on destination change, foreground threshold coordinated across adaptive controls, reduced motion snaps. Navigation target palette is registered before animating; preview extraction is asynchronous and keyed by entry/URL. Existing destination ownership protects registry cleanup. Unknown collections use the last compatible target until palette arrival. **Important tradeoff:** actual sampled pixel luminance and 500–800 ms sustained-change averaging are not implemented in this build; the earlier duplicate readback was removed rather than reintroduced. The root uses stable representative palette luminance and ignores passing scrolling artwork entirely. Genuine Haze optics still sample live content. Some in-page/fallback controls and system indicators are not fully synchronized in every case. No claim of final regional-pixel contrast.
3. **Navigation previews:** album links in shared song actions and Now Playing use the song's known metadata and available thumbnail (which can be a song thumbnail rather than the exact album cover); artist links preserve known title, cached artwork where available, and use a metadata-only preview when none is known. Several artist/album/playlist carousel, release and upload entry points now register preview items. The inherited shared-bounds artwork zoom, reverse navigation, root tabs, Search, and Now Playing animations remain. No new universal corner-radius, predictive Back or offscreen-origin interpolation. Not every direct route has artwork.
4. **Unified materials:** root tone overrides local independent adaptive tint choices. Migrated shared glass source/style applies to the existing adaptive chrome and collection controls. Existing non-adaptive surfaces, no-Haze fallbacks, and independent menu settings remain. All actual slider and optics responses require runtime tests.
5. **White-first content:** collection targets below near-white luminance (.78) are reduced if necessary to reach <= .175 luminance, allowing white ink with WCAG AA contrast for an opaque uniform surface. Dark mode retains the same artwork-derived hue by blending toward black. Very bright targets stay bright with black ink. Mid-transition content still picks the readable foreground for the current background. This can substantially darken borderline light-grey palettes, not just gently darken them. Existing readableOn active highlights and animated playing indicator are retained. Actual text over spatially varying artwork, regional composited card backgrounds and system indicator contrast are not fully audited or confirmed.
6. **Artwork:** fadeEnd = min(hero * 1.30, max(header - 10dp, 0)); handle zero/invalid geometry, use ordered fadeStops and an opaque terminal guard on the measured full header. Both processed art and loading thumbnail now use the same fade, final background and hero proportions; temporary flipped blurred thumbnail extension is used until processed mirror arrives. Local/Artist/Album callers continue through CollectionArtwork; loading preview uses the same geometry implementation but final metadata-dependent header height can differ. Existing artist typography and playlist covers retained. Added CPU fade-opacity reference and test of terminal pixel compositing, extended AlbumHeroPageTest and added an Android screenshot test for fallback artwork with short/long headers and color changes. Real cached/uncached artwork, theme transitions and seams remain unverified.
7. **Collection transitions:** inherited sharedBounds transitions kept, new preview paths support palette continuity. Exact corner radius and progressive control reveal, interrupt/predictive Back and device performance remain partial/unverified.
8. **Cards / buttons:** existing supporting cards and solid primary Play/neutral Featured Release Play arrangements retained; no exhaustive migration of remaining statistics/recommendation cards this pass. 
9. **Song selection:** previous removal of automatic video-player-opening event preserved. Static search finds no playback emission of _showPlayer; explicit player interactions remain. Verify all song/video entry points on device.
10. **Menus:** new MenuAppearance scheme estimates the composited surface from the independent menu tint and root background, chooses AA foreground, contrast-corrects accent/error/secondary ink and nested surface colors. Shared sheet and PrismAlertDialog use this scheme; quick actions now use crisp neutral foregrounds and contrast-corrected icon tiles rather than inherited decorative hues; row/header enabled icons use full foreground, active/destructive colors preserved. Existing sheet exposure controls live window blur and scrim. Independent popups/dropdowns, action-triggered dialog dismissal, final sampled pixels, gesture cancellation and responsiveness remain incomplete/unverified. No claim every menu was migrated.
11. **Launcher icons:** existing alias mechanism retains default .MainActivity, switches classic to Monochrome Light, Midnight to Monochrome Dark, Spectrum to Original Red, Solid to System adaptive (API 33+ picker). Added legacy and adaptive icon resources; default round resource updated, monochrome themed mask retained. Original red and splash/branding sources unchanged. Existing other aliases retained for compatibility, not exposed in new picker. System adaptive is Android launcher themed-icon support, not an app-controlled system-light/dark switch. Actual launcher switching, round icon masking, OS themed icons and notification-service behavior unverified. No app accent or splash change.
12. **Performance/preservation:** previous independent readback and per-control histories removed; style programs read shared tone, no forced opacity increase or deliberate removal of refraction. Stable source and reduced nested alpha/clipping in main chrome. No device performance or GPU measurement. No playback-engine/database/Spotify Canvas changes. Haze dependency and UI paths changed; functional compatibility needs compilation/runtime testing.

## Validation

- Gradle invocation: `./gradlew :app:compileReleaseKotlin :app:testReleaseUnitTest :app:assembleRelease --no-daemon --stacktrace`. Blocked before compilation: Gradle 9.8.0 download failed (`java.net.UnknownHostException: services.gradle.org`). Therefore Android compile, Gradle tests and APK assembly not completed. Haze 2.2/Kotlin dependency resolution and API compatibility are unverified in the actual Android project.
- Standalone Kotlin: Build 4 160,532 assertions; chrome 1,031,828; Build 3 adjustment/blur 5,892; sheet/hysteresis 11,870; lens/artwork/preferences 4,046. Passed. These count loop assertions, not distinct UI tests. Old backdrop policy test not rerun because its runtime sampler was retired.
- Kotlin 1.9 PSI syntax parsed 1,445 KT/KTS files, zero errors. Not a type/API check. XML parse 146 files passed.
- Device pixel test added, not executed. No emulator, GPU frame capture or physical device available. Recordings 10181.mp4 and 10183.mp4 not present among accessible attachments; used supplied written audit and available source, not claimed to have reviewed those recordings.
- Byte comparison of original workflow, Spotify/Canvas-named sources, original red icon and splash assets passed. No database/playback-engine files modified.

## Device release gate / differential diagnosis

Run the existing manual release-signing workflow, install over Build 3. Record before/after intermediate frames on the same device and same screen. Check Play/Pause stationary and rapidly, playback state changes without touch (headset/notification), transparent vs temporary circular Play/Pause diagnostic, ripple on/off diagnostic, Search presence and two-stage expansion, compact/expanded morph/reversal, pressed vs resting lens, Haze 2.0.1 vs 2.2.0 in separate diagnostic builds, and neighboring-control patches. Temporary diagnostic changes must not ship as disabled optics. Verify zero unintended rectangles before release. Test both themes, bright/dark/colorful collection entry and Back without scrolling, tint stability during scrolling, menu quick actions and swipe cancellation, uncached artwork/mirror boundary at different title lengths, launcher aliases/round/themed icons, slider response, root/collection transitions and per-song playback continuity. Measure frame timing and memory on HONOR Magic 8 Pro. Record causes independently; source risk factors are not confirmed physical-device causes.

## Exact source inventory

Compared by file bytes against the supplied Build 3 Additional Refinement archive. 35 modified, 13 added (including this report), 1966 unchanged, 0 removed.

### Modified (35)
- `app/build.gradle.kts`
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/PrismGlassChrome.kt`
- `app/src/main/java/com/prism/music/PrismaFloatingNav.kt`
- `app/src/main/java/com/prism/music/ui/Nav.kt`
- `app/src/main/java/com/prism/music/ui/components/ActionSheet.kt`
- `app/src/main/java/com/prism/music/ui/components/Components.kt`
- `app/src/main/java/com/prism/music/ui/components/Frosted.kt`
- `app/src/main/java/com/prism/music/ui/components/PrismAlertDialog.kt`
- `app/src/main/java/com/prism/music/ui/player/MiniPlayer.kt`
- `app/src/main/java/com/prism/music/ui/player/NowPlaying.kt`
- `app/src/main/java/com/prism/music/ui/player/PlayerOptions.kt`
- `app/src/main/java/com/prism/music/ui/player/WidePlayer.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistTransitionGeometry.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/ForYouScreens.kt`
- `app/src/main/java/com/prism/music/ui/screens/LocalCollectionDetails.kt`
- `app/src/main/java/com/prism/music/ui/screens/PrismaArtistArtwork.kt`
- `app/src/main/java/com/prism/music/ui/screens/UploadsScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/ThemeColorsPage.kt`
- `app/src/main/java/com/prism/music/ui/theme/AdaptiveGlass.kt`
- `app/src/main/java/com/prism/music/ui/theme/AppIcons.kt`
- `app/src/main/java/com/prism/music/ui/theme/BackdropSampling.kt`
- `app/src/main/java/com/prism/music/ui/theme/Glass.kt`
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml`
- `app/src/main/res/mipmap-anydpi/ic_launcher.xml`
- `app/src/main/res/mipmap-anydpi/ic_launcher_midnight.xml`
- `app/src/main/res/mipmap-anydpi/ic_launcher_round.xml`
- `app/src/main/res/mipmap-anydpi/ic_launcher_solid.xml`
- `app/src/main/res/mipmap-anydpi/ic_launcher_spectrum.xml`
- `app/src/test/java/com/prism/music/AlbumHeroPageTest.kt`
- `app/src/test/java/com/prism/music/Glass429Test.kt`
- `app/src/test/java/com/prism/music/GlassKindsTest.kt`
- `build.gradle.kts`

### Added (13)
- `app/src/androidTest/java/com/prism/music/Build4ArtworkPixelsTest.kt`
- `app/src/main/java/com/prism/music/ui/components/MenuAppearance.kt`
- `app/src/main/res/drawable-nodpi/prism_glass_icon_dark_fg.png`
- `app/src/main/res/drawable-nodpi/prism_glass_icon_dark_legacy.png`
- `app/src/main/res/drawable-nodpi/prism_glass_icon_light_fg.png`
- `app/src/main/res/drawable-nodpi/prism_glass_icon_light_legacy.png`
- `app/src/main/res/drawable/prism_glass_icon_dark_bg.xml`
- `app/src/main/res/drawable/prism_glass_icon_light_bg.xml`
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher_midnight.xml`
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher_solid.xml`
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher_spectrum.xml`
- `tools/prism-glass/Build4Regression.kt`
- `PRISM-GLASS-BUILD-4.md`

## Build and installation

No YAML replacement. Replace all numbered source parts together in the existing repository and run the existing manual workflow. Existing signing secrets and optional Last.fm credentials unchanged. This is not a verified stable release.

Haze reference: https://chrisbanes.github.io/haze/2.2.0/effects/glass/ and https://chrisbanes.github.io/haze/2.2.0/core-concepts/ .
