# Prism Glass 1.0.0 (1) — implementation and verification report

## Status
Development candidate, not a verified finished release. Based on the supplied Prism 1.8.9 (71) tree. Internal namespace com.prism.music is retained; application ID com.jared.prismglass, separate public deep-link scheme, and independent signing configuration. No Meld playback engine or personal backup file was merged. Only native Look-allowlisted appearance values from the backup were used, with requested overrides. Upstream GPL license and notices retained. The screenshots in upstream documentation are not screenshots of this candidate.

## Requirements and limitations

| Requirement | Source work and outstanding validation |
|---|---|
| 1 Identity | App label, application ID, repository, version, launcher and public links configured. Internal namespace preserved. Installation, Android Auto discovery, external OAuth/handoff and signature behavior need testing. |
| 2 Native approach | Original settings repository, Haze, NavHost, player, lyrics and service architecture retained. 111 native appearance defaults, including new preferences, match the source allowlist types. Not an exhaustive settings/preview audit. |
| 3 Glass | Original Glass.kt byte-identical. Native glass and native control sizes retained. Local artist header backdrop connection. Connected Share/Overflow capsules and actual edge/polygon appearance not fully implemented/verified. |
| 4 Floating navigation | Three primary tabs and separate 64 dp Search/X, optical interaction lens 1.12 × 1.65, fixed Home/Library and configurable third. Native non-floating styles retained with Search among their destinations. Actual drag clipping, haptics and accessibility not verified. |
| 5 Adaptive compact bar | Nested music routes use a single 64 dp row with current primary tab, mini-player, Search. Next hidden in compact mode. Native alternate mini-player styles retained. Continuous morph between all states, joined-mode combinations and no-flicker behavior unverified; not a complete animation migration. |
| 6 Search | Bottom field, focus, keyboard, separate X, speech-recognition result into native search, song recognition retained via menu. Device IME, dismissal and microphone/service behavior need testing. Morph is a layout transition, not fully verified shared-element animation. |
| 7 Player | Original layout and engines retained with appearance defaults from backup; only Canvas and Mixing presentation changed in full player. Actual visual equivalence unverified. |
| 8 Artist | Width-fitted mirrored artwork, measured title, circular Shuffle/Play/Favorite, Featured Release, artist info relocated into overflow. Header Share and Overflow not joined. Device contrast and positioning require testing. |
| 9 Album | Shared width-fit hero and seam, centered metadata, play pill and circular side actions. Native alternate settings and existing actions retained. Device validation pending. |
| 10 Transition | Cached off-main-thread original/mirror continuous image with blur ramps and dominant background. Geometry tests pass; actual light/dark contrast, seams, long names, tablet layout not device verified. |
| 11 Playlist | Default centered non-hero cover, native artwork-derived page colors, wide Play and side actions on relevant collection kinds. Provider and custom-cover layout parity unverified. |
| 12 Menus | Menu opacity and blur preferences, 70% and 15 dp defaults; ActionSheet presentation updated. Blur currently applies to its existing artwork backdrop, not a fully shared live cross-window capture. Other PrismSheet/menu variants not fully migrated; genuine live backdrop blur remains incomplete. |
| 13 Home and Library | Home native shelves retained, auto-insertion disabled by default; no wholesale Home layout rewrite. Library overflow consolidates destinations and secondary controls; list and playlists-first defaults. Complete visual audit pending. |
| 14 Root navigation | Tab selection clears nested routes and attempts to retain root state. Back-stack behavior, scroll position, filters and startup destinations need Android tests. |
| 15 Accents | Music Red, Pink, Orange, Yellow, Green, Mint, Teal, Cyan, Blue, Indigo, Purple, Graphite presets; default light #D92345/dark #FA435C; native custom color support; shared artwork placeholder tint. Not every custom placeholder path audited. |
| 16 Karaoke | Stem reader returns actual contiguous frame count; handoff requires aligned contiguous lead (one second acquisition / shorter retention); readiness/fallback logging. Existing Quick/Light/Full models, progressive writing, separation and native scheduling retained. Prioritized scheduling, uninterrupted handoff and performance across seeks/speed/track changes NOT verified or fully optimized. |
| 17 Canvas | Inactivity delay removed from NowPlaying; manual middle-area hide/show uses existing animation and safety conditions. Existing Keep controls option retained with updated English description. Unused historical timing constant remains. Device gesture interactions unverified. |
| 18 Mixing | Existing center label displays Mixing when active AutoMix state is set; existing labels return after mixing. No AutoMix algorithm replacement. Dedicated waveform/text animation not implemented; active-state behavior needs testing. |
| 19 Themes | Own PRISMGLASS1 identifier and .prismglass extension, native archive machinery, Apple Glass built-in, new settings allowlisted, gallery metadata converted; upstream format intentionally not accepted. Parser checks only; Android importer/exporter, version migration and backup restoration unverified. No hosted fork gallery provisioned. |
| 20 Updater | Removed Updates.kt and update-check/notification/install entry points from phone and TV; manual release link. No automatic replacement. Some unused historical translations/docs remain; full resource pruning incomplete. Neural/model downloads retained. |
| 21 Branding | Independent adaptive and monochrome launcher vectors, About and README credits, upstream license retained. Original upstream documentation/screenshots retained for context. |
| 22 Preservation | No replacement of original Prism playback, Spotify, car lyrics, phone lyrics, video, database or neural models. Only scoped Karaoke reader/handoff and UI/identity-related integration changes. Runtime preservation cannot be certified from source alone. |
| 23 Settings/performance | Native renderer, performance mode and preference types preserved. Geometry and type validation performed. Complete settings preview/reset/restore and GPU benchmarking not executed. |
| 24 Build | Supplied workflow uses Gradle wrapper, Java 21, SDK 37, :app:assembleRelease and release/test signing. Supports ZIP or extracted repository. Source ZIP validated. Actual compilation and APK assembly blocked. |

## Validation actually performed

- Unmodified Prism baseline Gradle attempt and modified Gradle attempt (`:app:assembleRelease :app:testDebugUnitTest -PdebugSign --offline`) both stopped before compilation: Gradle 9.8.0 distribution unavailable, `java.net.UnknownHostException: services.gradle.org`.
- Standalone Kotlin regression executable: 1,136 assertions passed (actual lens and artwork geometry functions, blur ramp monotonicity, native LookValue value round trips). These are not Android unit/instrumentation tests.
- Kotlin PSI syntax parse: 1,420 Kotlin/KTS files, zero syntax errors. No type checking or Android API linking implied.
- All 111 configured appearance defaults match their native stored value kind, including lyrics keys.
- Resource XML parsing performed; no XML syntax failures. No Android resource linking implied.
- Original Glass.kt byte comparison passed. Production Kotlin updater references checked for UpdateChecker, UpdateProgress, .updates., UpdateInstallReceiver and TvUpdateBanner: none found.
- APK installation, real device interaction, Android Auto, OAuth/account synchronization, real playback, Karaoke, full backup round trip, theme importer and performance: unverified. No device test or hardware performance claim.
- No private signing keys, personal backup archive, personal databases, account/session values or listening history included. No unnecessary dependency upgrade.

## File inventory relative to supplied original Prism archive

1851 unchanged baseline files; 103 modified; 12 new (including this report); 2 removed.


### Modified

- `README.md`
- `app/build.gradle.kts`
- `app/src/androidTest/java/com/prism/music/TvSettingsTests.kt`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/prism/music/AppContainer.kt`
- `app/src/main/java/com/prism/music/AppShortcuts.kt`
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/TvActivity.kt`
- `app/src/main/java/com/prism/music/connect/Cast.kt`
- `app/src/main/java/com/prism/music/connect/Handoff.kt`
- `app/src/main/java/com/prism/music/data/MilestoneWatch.kt`
- `app/src/main/java/com/prism/music/data/Notifications.kt`
- `app/src/main/java/com/prism/music/data/Recap.kt`
- `app/src/main/java/com/prism/music/data/Rewinds.kt`
- `app/src/main/java/com/prism/music/data/foryou/ReleaseRadar.kt`
- `app/src/main/java/com/prism/music/data/imports/ImportMatchWorker.kt`
- `app/src/main/java/com/prism/music/data/imports/ImportReminders.kt`
- `app/src/main/java/com/prism/music/data/lastfm/LastFm.kt`
- `app/src/main/java/com/prism/music/data/looks/LookGallery.kt`
- `app/src/main/java/com/prism/music/data/looks/LookStore.kt`
- `app/src/main/java/com/prism/music/data/looks/Looks.kt`
- `app/src/main/java/com/prism/music/data/prefs/Settings.kt`
- `app/src/main/java/com/prism/music/data/recognize/Recognizer.kt`
- `app/src/main/java/com/prism/music/data/spotify/LoopbackReceiver.kt`
- `app/src/main/java/com/prism/music/data/spotify/Spotify.kt`
- `app/src/main/java/com/prism/music/playback/Mix.kt`
- `app/src/main/java/com/prism/music/playback/sing/Sing.kt`
- `app/src/main/java/com/prism/music/playback/sing/StemStore.kt`
- `app/src/main/java/com/prism/music/playback/sing/VocalStemProcessor.kt`
- `app/src/main/java/com/prism/music/ui/components/ActionSheet.kt`
- `app/src/main/java/com/prism/music/ui/components/Components.kt`
- `app/src/main/java/com/prism/music/ui/components/Design.kt`
- `app/src/main/java/com/prism/music/ui/lockscreen/LockScreenActivity.kt`
- `app/src/main/java/com/prism/music/ui/player/MiniPlayer.kt`
- `app/src/main/java/com/prism/music/ui/player/NowPlaying.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/BackupUi.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/HomeScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/LibraryScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/RecognizeCard.kt`
- `app/src/main/java/com/prism/music/ui/screens/ReplayScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/BackupAboutPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/HomeLibraryPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/SettingsMap.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/TabsMiniPlayerPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/ThemeColorsPage.kt`
- `app/src/main/java/com/prism/music/ui/theme/PrismIcons.kt`
- `app/src/main/java/com/prism/music/ui/tour/TourSteps.kt`
- `app/src/main/java/com/prism/music/ui/tv/TvHome.kt`
- `app/src/main/java/com/prism/music/ui/tv/TvLinkPages.kt`
- `app/src/main/java/com/prism/music/ui/tv/TvLinks.kt`
- `app/src/main/java/com/prism/music/ui/tv/TvPages.kt`
- `app/src/main/java/com/prism/music/ui/tv/TvSettingsPages.kt`
- `app/src/main/java/com/prism/music/widget/RecognizeWidget.kt`
- `app/src/main/java/com/prism/music/widget/ReplayWidget.kt`
- `app/src/main/java/com/prism/music/widget/Widgets.kt`
- `app/src/main/res/mipmap-anydpi/ic_launcher.xml`
- `app/src/main/res/values-ar/strings.xml`
- `app/src/main/res/values-b+fil/strings.xml`
- `app/src/main/res/values-bn/strings.xml`
- `app/src/main/res/values-cs/strings.xml`
- `app/src/main/res/values-de/strings.xml`
- `app/src/main/res/values-el/strings.xml`
- `app/src/main/res/values-es/strings.xml`
- `app/src/main/res/values-fa/strings.xml`
- `app/src/main/res/values-fr/strings.xml`
- `app/src/main/res/values-hi/strings.xml`
- `app/src/main/res/values-hu/strings.xml`
- `app/src/main/res/values-in/strings.xml`
- `app/src/main/res/values-it/strings.xml`
- `app/src/main/res/values-iw/strings.xml`
- `app/src/main/res/values-ja/strings.xml`
- `app/src/main/res/values-ko/strings.xml`
- `app/src/main/res/values-ms/strings.xml`
- `app/src/main/res/values-nl/strings.xml`
- `app/src/main/res/values-pl/strings.xml`
- `app/src/main/res/values-pt-rBR/strings.xml`
- `app/src/main/res/values-pt-rPT/strings.xml`
- `app/src/main/res/values-ro/strings.xml`
- `app/src/main/res/values-ru/strings.xml`
- `app/src/main/res/values-sv/strings.xml`
- `app/src/main/res/values-th/strings.xml`
- `app/src/main/res/values-tr/strings.xml`
- `app/src/main/res/values-uk/strings.xml`
- `app/src/main/res/values-ur/strings.xml`
- `app/src/main/res/values-vi/strings.xml`
- `app/src/main/res/values-zh-rCN/strings.xml`
- `app/src/main/res/values-zh-rTW/strings.xml`
- `app/src/main/res/values/strings.xml`
- `app/src/test/java/com/prism/music/BackupAboutPageTest.kt`
- `app/src/test/java/com/prism/music/IssueFixes1811Test.kt`
- `app/src/test/java/com/prism/music/IssueFixes181Test.kt`
- `app/src/test/java/com/prism/music/LookTest.kt`
- `app/src/test/java/com/prism/music/SoundPrefsTest.kt`
- `app/src/test/java/com/prism/music/ThemeGalleryTest.kt`
- `app/src/test/java/com/prism/music/TvDesignTest.kt`
- `baselineprofile/src/main/java/com/prism/music/baselineprofile/Journeys.kt`
- `settings.gradle.kts`
- `themes/README.md`
- `themes/index.json`

### Added

- `.github/workflows/build-apk.yml`
- `app/src/main/java/com/prism/music/PrismaFloatingNav.kt`
- `app/src/main/java/com/prism/music/PrismaLens.kt`
- `app/src/main/java/com/prism/music/data/prefs/PrismGlassAppearance.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistTransitionGeometry.kt`
- `app/src/main/java/com/prism/music/ui/screens/PrismaArtistArtwork.kt`
- `app/src/main/res/drawable/prism_glass_launcher_background.xml`
- `app/src/main/res/drawable/prism_glass_launcher_foreground.xml`
- `app/src/main/res/drawable/prism_glass_launcher_mono.xml`
- `docs/PRISM-GLASS-BUILD-1.md`
- `themes/nothing-theme.prismglass`
- `tools/prism-glass/Regression.kt`

### Removed

- `app/src/main/java/com/prism/music/data/Updates.kt`
- `themes/nothing-theme.prismlook`
