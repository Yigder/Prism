# Prism Glass 1.0.1 (Build 2) — recovery/refinement candidate

Baseline: exact supplied Build 1, `prism-glass-source.zip` SHA-256 9ace451e53e883a32c666aaff149704154199f3a072593e9e27bf15963f2f35a. Not original Prism or Meld. Source edits only; device screenshots are defect evidence, not verification of this candidate.

## Requirement-by-requirement

| Item | Implementation and remaining limitations |
|---|---|
| 1 Canonical layouts | CollectionScreen chooses album hero only; all CollectionType playlist variants handled by that screen share centered cover; tablet landscape retains side-by-side adaptation. Separate local music artist/album and provider-specific routes not exhaustively migrated or rendered. Partial. |
| 2 Artist | Artwork fills measured content instead of reserving mirror extent; width-fit, soft wide-source extension, later blur ramps, standard typography unless an explicit signature was chosen, contrast-aware header/status-bar ink and title centered at seam. No provider photo source changes; original available photo can still be cropped by provider. Sticky headers, Featured and wide images need device verification. |
| 3 Album | Shared content-driven artwork/background, centered metadata and native Play pill. Status icons follow decoded top-region luminance. Connected share/overflow capsule and all album variants not fully completed. |
| 4 Playlist | Shared centered rounded fit cover, artwork palette, disabled legacy full-width controls. Separate provider-specific routes not exhaustively validated. |
| 5 Lens | Adaptive width/height (1.42x vertical target limited by >=1.35 aspect); separate Haze source on navigation material, foreground icons drawn afterward, reduced lens-specific refraction/specular. Native pointer handling retained; GPU sampling, haptics and clipping not device verified. |
| 6 Compact | Clip mini-player and Play/Pause press layers to capsule/circle, increase leading padding, clip compact circles. Full shared-element morph and continuous expanded/compact/Search animation are outstanding. |
| 7 Glass | Header discs can sample actual in-page Haze; lighter fallback, default frost reduced from 2.0 to 0.85, one-time migration of old 2.0 preference. Shared pane and action group material refinements. Exhaustive app-wide audit, geometry and dark-mode streak verification outstanding. |
| 8 Menus | Android 12+ cross-window blur-behind through ModalBottomSheet dialog window if host permits, actual radius slider; no artwork-only ActionSheet backdrop; translucent parent and nested ActionGroup/pane. Unsupported or disabled blur falls back to at least 90% outer opacity for legibility; zero blur intentionally unblurred. All standalone DropdownMenus/dialogs/custom explicit fills not migrated. Actual window blur on HONOR unverified. |
| 9 Home/Library | Smaller On Repeat carousel, reduced Made-for-You subtitle, stronger section headings, no automatic inserted shelves, persisted Library categories visibility/order and existing tile reorder editor. Full Apple Music Home redesign not completed. |
| 10 Appearance | Removed main Looks gallery/scan/import surfaces, disable scheduled/seasonal Looks, canonical floating nav, Clear, PILL, no alternate collection hero, neutral fixed shapes, no global custom fonts/backgrounds at runtime; simplified pages. Legacy implementation, some old previews and internal Look helpers remain for migration/backups and other references; comprehensive removal incomplete. Existing player-specific settings retained. |
| 11 Settings | Simplified settings/search for main appearance pages, removed full-width and auto-add controls, added native category preferences and Mixing toggle. Full search/reset/preview and migration audit incomplete; legacy upstream tests may assert removed options. |
| 12 Mixing | Existing BlendNow.automix state takes priority over other center labels even during skippingTo; fade-in and toggle, normal labels restored on end. No AutoMix algorithm changes; actual transition lifetime including handoff unverified; waveform/exit animation not implemented. |
| 13 Spotify Canvas | No Spotify auth, retrieval, caching, conditions or Canvas logic changes; source paths verified. |
| 14 Voice | Android SpeechRecognizer with permission, partial/final text, cancel, RMS mic animation, error feedback and disposal. No external Google recognition activity launched. Device recognizer, keyboard, lifecycle and service errors require validation. |
| 15 Karaoke | Existing engines, models and stem files retained. Current track urgent scheduling, start near playhead with bounded estimate, seek and speed callbacks refresh pending work; contiguous 1.5 s acquire / .4 s retain lead and diagnostics. In-flight job reprioritization, throughput, fallback, seek/speed alignment and real audio quality not validated; no guaranteed seamless handoff. Shared placeholder and compact animation work partial. |
| 16 Protected features | Full-screen player source diff restricted to Mixing center label; original Canvas manual visibility retained. No changes to Spotify implementation, Mix algorithm, Room schema, lyrics providers or neural models. Native playback service only touched to refresh Sing scheduling. No new phone lyrics or updater. Runtime features unverified. |
| 17 Validation | Standalone pure Kotlin checks passed; syntax parsing only. Android Gradle startup blocked by unavailable wrapper distribution. No device/emulator/audio/rendering/account testing. |
| 18 Delivery | 1.0.1 / 2, app ID unchanged. Manual-only workflow copied byte-for-byte from the successfully used SDK37.0 correction. No key/credentials or personal backup files included. Full root archive split at 20 MiB. |

## Actual verification
- Standalone production geometry/appearance parser regression: Passed 2371 assertions: lens geometry, monotone blur ramps, width-fit geometry, native appearance value round trips.
- Kotlin PSI syntax parser: Parsed 1422 Kotlin/KTS files, 0 syntax errors. Does not type-check Android APIs.
- XML well-formedness: 135 files checked; 0 parse errors: [].
- Gradle `:app:assembleRelease :app:testDebugUnitTest -PdebugSign --offline`: wrapper download failed with `java.net.UnknownHostException: services.gradle.org`; no Android compilation, unit suite, APK assembly or device test completed. Older tests expecting alternative layouts may need updates; only FullWidthPicturesPageTest was updated to match canonical layout intentionally.
- Protected source comparisons: 65 Spotify, Canvas-named, lyrics, database/schema and Mix files unchanged. Glass.kt intentionally modified only for lens-specific optics and Clear blur slider; full player layout not rewritten.
- Workflow matches corrected manual-only SDK37.0 workflow. Signing configuration unchanged; no private signing files.

## Exact file inventory relative to Build 1
Modified (40):
- `.github/workflows/build-apk.yml`
- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/PrismaFloatingNav.kt`
- `app/src/main/java/com/prism/music/PrismaLens.kt`
- `app/src/main/java/com/prism/music/connect/Handoff.kt`
- `app/src/main/java/com/prism/music/data/Backup.kt`
- `app/src/main/java/com/prism/music/data/looks/LookStore.kt`
- `app/src/main/java/com/prism/music/data/prefs/PrismGlassAppearance.kt`
- `app/src/main/java/com/prism/music/data/prefs/Settings.kt`
- `app/src/main/java/com/prism/music/playback/PlaybackService.kt`
- `app/src/main/java/com/prism/music/playback/sing/Sing.kt`
- `app/src/main/java/com/prism/music/playback/sing/VocalStemProcessor.kt`
- `app/src/main/java/com/prism/music/ui/components/ActionSheet.kt`
- `app/src/main/java/com/prism/music/ui/components/Components.kt`
- `app/src/main/java/com/prism/music/ui/components/Design.kt`
- `app/src/main/java/com/prism/music/ui/components/Frosted.kt`
- `app/src/main/java/com/prism/music/ui/player/MiniPlayer.kt`
- `app/src/main/java/com/prism/music/ui/player/NowPlaying.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistTransitionGeometry.kt`
- `app/src/main/java/com/prism/music/ui/screens/CatalogueScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/ForYouScreens.kt`
- `app/src/main/java/com/prism/music/ui/screens/HomeScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/LibraryScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/PrismaArtistArtwork.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/SettingsIndex.kt`
- `app/src/main/java/com/prism/music/ui/screens/SettingsScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/HomeLibraryPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/PlayerPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/SettingsMap.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/TabsMiniPlayerPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/TextIconsPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/ThemeColorsPage.kt`
- `app/src/main/java/com/prism/music/ui/theme/Glass.kt`
- `app/src/test/java/com/prism/music/FullWidthPicturesPageTest.kt`
- `tools/prism-glass/Regression.kt`

Added (3):
- `app/src/main/java/com/prism/music/ui/components/MenuMaterial.kt`
- `app/src/main/java/com/prism/music/ui/screens/NativeVoiceSearch.kt`
- `docs/PRISM-GLASS-BUILD-2.md`

Removed: none.

Byte-identical baseline files: 1926.

This is a development candidate, not a fully validated release. The first GitHub build must confirm Android type checking and APK generation. Compare on-device with the supplied screenshots before considering the visual issues closed.


---

# Build 2 final revision — 1.0.1 / versionCode 2

Baseline: exact delivered Build 2 root archive (SHA-256 `74a5514469b8dd57e28430cdfc89bf1ef086772fdfc997510f730b7ccae4ad73`). The original Build 2 report above remains the record of that candidate. This appendix describes only the targeted revision. No original Prism/Meld rebase, no version change.

## Requirement-by-requirement

| Requirement | Actual implementation / limitations |
|---|---|
| 1. Approved icon | **Blocked.** The exact approved `a_clean_modern_app_icon_logo_in_a_flat_minimal.png` was located in Library, but both attempts to materialize the original image bytes returned “This Project file does not have an authorized raw-byte materialization path.” Current attachments are collection screenshots, not the approved icon asset. Existing launcher, monochrome, splash, About and other branding resources are unchanged rather than substituting an invented design. |
| 2. Higher artwork positioning | Shared production title geometry now centers the title at 76% of the original displayed seam height (subject to measured title height and status/header clearance). Upper picture is still width-fitted; original and reflection use the same cached bitmap. Tint begins at 62% of seam height, reaches 60% at the title, then 83% at the seam and fades to the continuous background. Monotone gradient stops clamp safely for tall artwork; content still determines measured height. Google artwork requests use width-only resizing with original URL fallback, rather than forcing square crop. Artist/album title spacing and sticky reveal start earlier. No real rendered tests; extreme portrait and provider-cropped source quality require device review. |
| 3. Balanced actions | Shared Album/Playlist PlayShufflePills always builds Shuffle, weighted solid Play capsule and Add/Remove from Library or actual page overflow when no save operation is supported. Header More is omitted while fallback primary action is in view and can return when scrolled offscreen. Artist retains native circular Shuffle/Play/Favorite sizes. Local albums and Blend also use shared primary row; local artist uses native artist buttons and existing favorite store. Empty Downloads retains intentional no-play header; Play/Shuffle disabled only when no playable content exists, not fake actions. |
| 4. Minimal album/playlist | Direct header download removed; existing menu retains download/remove/keep-downloaded/cover edit/edit/delete/duplicates/radio and other original actions. Header Back and Share/Overflow use connected native frosted capsules. Search, sort, genres and download-kind chips hidden by default; “Search & filters” action reveals existing controls and scrolls to them. Done clears transient filters/query but preserves persistent sort settings. Album search now available for small collections. Existing description splitter and linked CC attribution retained, opaque box removed, three-line preview. Cover edit overlay removed but cover tap and menu remain. |
| 5. Canonical collections | Common CollectionScreen routes for YouTube albums/playlists, Spotify-synced Prism playlists, local-created/imported/smart playlists, mixes, liked, downloads and tags retain canonical album hero vs centered playlist cover. Legacy full-width flag cannot change hero predicate. Removed obsolete cropped HeroHeader. Separate on-device local album/artist routes now use shared processed artwork/controls and original grouped/numbered track lists, play queue and locate action; local artist falls back to available local art, not fabricated network photos. Blend uses centered 248dp cover, continuous palette from custom cover or first track, shared row and existing social actions. Compact route detection extended to mix/tag/blend and non-tab Downloads/Liked. Landscape tablet side-by-side adaptation intentionally retained; local detail route remains inside Local root (compact row not independently routed). No comprehensive provider/runtime traversal; podcasts/folders/TV special screens are not reclassified as music collection pages. |
| 6. Glass | Added collection-only header capsule using existing GlassSurface/Haze with explicit low tint and no optical refraction; shared row side buttons use local subtle tint to avoid sampling own source. Artist and Blend overflow use existing Build 2 ActionSheet/PrismSheet and ActionGroup rather than opaque dropdown. Collection filter sort dropdown remains native. Actual cross-window blur is still dependent on OS support. Glass.kt and all shared engine files byte-identical to Build 2. |
| 7. Preservation | No changes to shared glass renderer, navigation lens math, mini-player, Search voice recognizer, full-screen player, Spotify/Canvas, AutoMix, Karaoke, audio processing, services, database, preferences, signing, updater removal, Home/Library or Backup. MainActivity edit limited to recognizing extra collection destinations for existing compact chrome. Existing incomplete Build 2 tasks remain incomplete, not claimed solved. |
| 8. Validation | Actual standalone pure Kotlin regression and syntax checks below. Updated Compose test expectations for canonical album hero and explicitly opened search; not executed due Gradle wrapper download failure. No actual rendering, physical device, account or playback tests. |
| 9. Delivery | Same application ID, version 1.0.1, versionCode 2. Corrected manual-only SDK 37.0 workflow matches baseline byte-for-byte; no signing files. Root archive split into 20 MiB chunks, all reassembly bytes verified. |

## Actual verification
- Passed 4044 assertions: lens geometry, monotone blur ramps, width-fit geometry, native appearance value round trips, higher-title clearance and ordered fade stops (standalone production geometry/appearance helpers; not Android).
- Parsed 1424 Kotlin/KTS files, 0 syntax errors (PSI syntax only; not Android type checking).
- 135 resource XML files parsed successfully.
- `bash gradlew :app:assembleRelease :app:testDebugUnitTest -PdebugSign --offline` attempted: `java.net.UnknownHostException: services.gradle.org` downloading Gradle 9.8.0. No Kotlin Android compilation, full Gradle unit tests, APK assembly, on-device visuals or feature runtime tests were completed.
- 480 protected engine, player, settings, resource, integration, schema, signing/build and workflow files checked byte-identical.

## Exact modified-file inventory relative to delivered Build 2
Modified (12):
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/ArtistTransitionGeometry.kt`
- `app/src/main/java/com/prism/music/ui/screens/BlendScreens.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionAbout.kt`
- `app/src/main/java/com/prism/music/ui/screens/CollectionScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/LocalMusicScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/PrismaArtistArtwork.kt`
- `app/src/test/java/com/prism/music/AlbumHeroPageTest.kt`
- `app/src/test/java/com/prism/music/CollectionSearchScrollTest.kt`
- `docs/PRISM-GLASS-BUILD-2.md`
- `tools/prism-glass/Regression.kt`

Added (2):
- `app/src/main/java/com/prism/music/ui/screens/CollectionChrome.kt`
- `app/src/main/java/com/prism/music/ui/screens/LocalCollectionDetails.kt`

Removed: none. Byte-identical original files: 1957.


# Additional revision — same 1.0.1 / 2

Baseline: exact Build 2 Final Revision ZIP, SHA-256 `ccab2068805f5353068d75b39e9afc5aa4b8185396428728647526f5b8fd51ec`. This is not Build 3. Supplied icon attachment is WebP (the original received bytes are retained in `design/branding/approved-prism-glass.webp`), not a newly generated image.

| Requirement | Implementation and limitations |
|---|---|
| 1 Branding | Approved image pixels used for default legacy/round, adaptive, monochrome, splash and About resources. Removed black matte via artwork mask; extended existing edge pixels for adaptive layer and scaled note to fit central 66 dp circle. Existing intentionally selectable alternate launcher icons retained. Actual launcher masking/parallax and splash not device-tested. |
| 2 Directional navigation | NavHost derives transitions from actual source/target tab indexes and forward/pop; explicit tab-switch intent for nested-page switching; no navigation when active root is repressed. Root-only saved state and reduce-motion setting retained. Rapid/predictive back and scroll restoration not executed on Android. |
| 3 Player expand/minimize | Stable destination chrome remains mounted beneath full-screen player even while it is open, so compact destination does not temporarily become expanded. Existing CoverFlight and slide/fade transitions retained. Full shared-element interpolation of player bounds, title, artist and transport controls is NOT complete; physical animation/interruptions unverified. |
| 4 Compact expand/contract | Shared bottom geometry animates mini-player bounds and navigation width from one compact progress value; intentional user vertical nested scroll beyond 28 dp contracts an expanded nested page; root pages remain expanded. Icon/label replacement is still threshold-based rather than a complete continuous morph. |
| 5 Two-stage Search | First tap toggles root-owned inactive search field without navigation/focus/keyboard. Text or mic activates the actual Search route; NavHost vertical entrance. Shared query, root field and search controls remain present across activation. |
| 6 Search page | Bold large heading, simpler accent category pills, recent history list with individual remove/clear, smaller spaced recent items, translucent Top Result with less decoration. Existing providers, suggestions, discovery, filters, result rows and actions retained. This is targeted refinement; exhaustive Apple Music redesign and all layouts unverified. |
| 7 Search mini-player | Root chrome animates mini visibility according to actual IME visibility; remains above inactive or active non-keyboard search. Existing MiniPlayer playback and gestures retained. Actual keyboard animation synchronization and audio continuity unverified. |
| 8 Search dismissal | Back or X pops the Search route; vertical exit, shared field contracts to right and restores previous nested/root chrome. Inactive X and Back only close field. Query is not cleared on keyboard dismissal. Exact interrupted IME/nav sequencing unverified. |
| 9 Field | Single-line Search music placeholder and BasicTextField, no automatic font shrinking, native horizontal scrolling, root Haze backdrop, 64 dp field and X; original wide-window fallback field also updated. |
| 10 Queue | Queue appended if missing in stored player button list, de-duplicated, reorder retained, removal disabled in row editor; active Queue close glyph shown even with Tidier Queue. Tidier row presentation itself retained. PlayerControls sizes adapt to available width. Existing InlineQueue and playback queue untouched. Hidden whole button-row or special player layouts continue to respect player preferences and existing gesture/menu access; actual open/close unverified. |
| 11 Last.fm | Upstream client present and available only with API key AND shared secret. Native authentication callback prismglass://lastfm, session, Now Playing, scrobble queue and history logic unchanged. Gradle reads optional LASTFM_API_KEY and LASTFM_SECRET env variables with existing local.properties fallback. Corrected manual-only workflow injects optional secrets during assembly and rejects one-sided configuration. API credentials intentionally absent. API shared secret is compiled into APK per original architecture and must not be treated as confidential after distribution. Real authentication and scrobbling NOT tested. |
| 12 Coordinated motion | Shared root geometry, common spring/snap motion, one MiniPlayer instance across phone chrome states, root-owned active Search field, route-aware transitions; native player overlay remains separate. Exact shared-element full player and compact tab-content morphing and interrupted-motion/device validation incomplete. |
| 13 Minimal materials | Root Search uses existing Haze source; Accounts groups opt into existing translucent pane when glass enabled and not performance mode; Top Result loses spectrum rim/opaque pane. No global renderer changes. Full affected-interface visual audit unverified. |
| 14 Collection revision | Artist, collection, local artist/album geometry and previous title/fade/controls revisions retained byte-for-byte. |
| 15 Protection | Existing NowPlaying.kt, Glass.kt, original Spotify/Canvas, last.fm client, playback, neural processing, DB, Queue and lyrics production files protected. Changes limited to UI controls/preferences, credential config, workflow and branding. |
| 16 Validation | Existing 4,044 standalone assertions + 8,749 new pure geometry/direction assertions passed. 1,427 Kotlin/KTS files parsed without syntax errors. 138 XML files including manifest parsed. YAML parsed and only workflow_dispatch trigger; monochrome note radial extent 32.58 dp within 33 dp safe radius. Gradle startup attempted; blocked by UnknownHostException services.gradle.org (Gradle 9.8.0), before compiler; Gradle tests and APK assembly not run. No real rendered UI, high-refresh GPU, Android Auto, playback or account tests performed. |
| 17 Delivery | Existing applicationId, version and signing preserved. Updated workflow retains SDK 37.0 fix and manual ZIP reassembly. Three parts max 20 MiB; ZIP integrity and reassembly tested. |

### Last.fm setup
Create your own permitted Last.fm API account at https://www.last.fm/api/account/create (see https://www.last.fm/api/authentication). Add repository Actions secrets `LASTFM_API_KEY` and `LASTFM_SECRET`; use callback `prismglass://lastfm` if requested/accepted by provider. Existing four signing secrets unchanged. Replace repository `.github/workflows/build-apk.yml` with delivered workflow outside ZIP, then manually build release. Sign in from Accounts & sharing after installation. If no API credentials, app still builds and truthfully shows Last.fm unavailable. Do not share credentials or commit them. Native BuildConfig embeds credentials in APK; for public release review Last.fm terms and obtain provider-approved distribution arrangement.

### Actual changed files relative to latest Build 2 Final Revision

18 modified, 11 added, 0 removed, 1953 unchanged.

Modified:
- `.github/workflows/build-apk.yml`
- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/data/prefs/Settings.kt`
- `app/src/main/java/com/prism/music/ui/player/MiniPlayer.kt`
- `app/src/main/java/com/prism/music/ui/player/PlayerControls.kt`
- `app/src/main/java/com/prism/music/ui/screens/PlayerYourWay.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchLanding.kt`
- `app/src/main/java/com/prism/music/ui/screens/SearchScreen.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/AccountsSharingPage.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/BackupAboutPage.kt`
- `app/src/main/res/drawable/ic_launcher_foreground.xml`
- `app/src/main/res/drawable/prism_glass_launcher_background.xml`
- `app/src/main/res/drawable/prism_glass_launcher_foreground.xml`
- `app/src/main/res/drawable/prism_glass_launcher_mono.xml`
- `app/src/main/res/mipmap-anydpi/ic_launcher.xml`
- `docs/PRISM-GLASS-BUILD-2.md`

Added:
- `app/src/main/java/com/prism/music/PrismChromeGeometry.kt`
- `app/src/main/java/com/prism/music/PrismGlassChrome.kt`
- `app/src/main/res/drawable-nodpi/prism_glass_adaptive_art.png`
- `app/src/main/res/drawable-nodpi/prism_glass_brand.png`
- `app/src/main/res/drawable-nodpi/prism_glass_monochrome.png`
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml`
- `app/src/main/res/mipmap-anydpi/ic_launcher_round.xml`
- `app/src/main/res/values-v31/themes.xml`
- `design/branding/approved-prism-glass.webp`
- `tools/prism-glass/ChromeRegression.kt`


# Scroll-adaptive navigation revision — same Build 2 (1.0.1 / 2)

Baseline: the three uploaded Additional Revision parts, reassembled byte-for-byte. SHA-256 of baseline ZIP: `1c1cda53986ab9cf78e0c40c5ead565a295788586d8d3ca0df39d1725fb00f3d`. The previous report above is retained as historical context. This revision supersedes its depth-based compact navigation behavior. Application ID remains `com.jared.prismglass`; Prism Glass, Jared Alasa-as, https://github.com/jared-dot/Prism-Glass. No version increment.

## Implementation and scope

| Requested area | Actual implementation and limits |
|---|---|
| 1–2 Scroll-adaptive navigation | Root-owned `barCompact` initially false; no route-depth or song-dependent compact trigger. Reuses the existing Prism root nested-scroll mechanism and signed directional accumulator, now factored into `PrismScrollDirection`. A single connection observes consumed `UserInput` vertical movement, rather than unconsumed pre-scroll. Density-scaled 28 dp directional threshold, reversal hysteresis, gesture boundaries, horizontal rejection and no state writes for same-direction movement. State retained between routes; only transient evidence resets on destination/gate changes. All browsing routes beneath the common NavHost use it (Home, Library, artist, album, playlist, folder, mix, browse, local, podcasts, etc.); settings/setup/non-browsing routes, keyboard, selection, Search and full-player presentation are excluded from normal scroll transitions. Fling/programmatic `SideEffect`, zero consumption and overscroll are rejected. Actual dispatch across every scrolling container, multi-touch, menus/sliders, accessibility-generated scrolling and all routes was not exercised on Android. |
| 3 Directional morph | One existing `PrismaFloatingTabs` glass capsule stays mounted during expansion/contraction. Selected tab's cell continuously grows into the compact circle while other cells contract/fade and labels shrink; existing optical lens retained at rest and during expanded interaction. Hidden inactive tabs disabled and removed from accessibility. Single MiniPlayer instance moves and shrinks; artwork and padding interpolate, optional Previous/Next buttons continuously reduce width and opacity. Search/X stays 64 dp. Chrome and page insets share the same root spring/snap progress. The mini first closes its vertical gap while shrinking across, then completes its downward motion once horizontal clearance is reached; this staged movement deliberately prevents intermediate rectangular overlap. No Liquid Glass renderer change. Real visual/optical continuity, clipping, jank and touch timing remain unverified. |
| 4 Manual expansion | Compact active-tab press updates the same `barCompact` state, resets gesture evidence, does not navigate, and reuses reverse spring. Retapping actual current root still avoids navigation; tab directions retained. |
| 5 Preference | Existing `nav_hide_on_scroll` key and setter restored. Default is enabled in both `AppSettings` and Prism Glass's appearance defaults. Existing explicit `nav_hide_on_scroll` values win; when absent, an explicitly saved legacy `adaptive_compact_navigation` is used; otherwise true. This preserves saved off values, including old Looks that explicitly stored off. Existing look/backup key registration retained; look serialization uses the resolved value. Reset and Settings search use the original key. English setting location: Settings → Appearance → Navigation → Navigation bar → Compact on scroll. Non-English translations retain the original localized shrink-on-scroll wording. No new unrelated appearance options. On side rails (tablets/wide layout) the existing rail presentation stays unchanged. Backup/Restore round-trip on a real Android installation is not executed. |
| 6 Search | The existing shared query, dedicated Search route, voice, one-line field, two-stage interaction and keyboard mini visibility remain. Search temporarily masks the underlying compact presentation, lifts the mini out of the compact row before the right-anchored Search field opens, and reverses to the previous compact/expanded target on dismissal. Root scroll detection suspended throughout inactive/active Search and keyboard. Real IME behavior, search results, voice recognition and rapid interrupted gestures unverified. |
| 7 Now Playing | Underlying floating chrome remains mounted in the current presentation, with scroll state frozen during open/settled/leaving player and Queue. Existing CoverFlight uses actual measured artwork bounds; it now interpolates measured artwork corner radii and resumes intermediate progress on interrupted return/open where endpoints are available, and hides the mini artwork while flight overlay is present. Only the corner-radius argument in `NowPlaying.kt` changed; original Canvas guard, Canvas rendering and all media/player controls remain intact. Existing swipe/header/Back dismiss pathways are retained. The full shared-element flight of title, artist, whole mini-player surface and transport controls is NOT complete; existing slide/fade remains for the rest of the player. Reversal of whole player, non-rounded artwork shape fidelity, queue presentation and actual playback/flight timing remain unverified. |
| 8 Unified motion | Root saveable presentation state plus independent Search/player activation, one shared compact/Search/mini animation progress set, no route-reset of the presentation, original reduced-motion snap for chrome. Tab-lens drag keeps its pre-existing independent optical interaction animation (not another compact-state controller). |
| 9 Performance | Scroll accumulator is ordinary non-snapshot state; only threshold crossings update Compose state. No separate per-page listeners, no new bitmap capture, no second mini player for the phone chrome morph, no glass renderer rewrite. Insets still change with chrome height, so layout work and frame pacing need device profiling. HONOR Magic 8 Pro high-refresh, GPU, audio continuity and power use are NOT measured. |
| 10 Protection | Entire original approved branding/launcher/splash, Liquid Glass renderer, all collection, Search engine, queue, Last.fm engine, Spotify/Canvas authentication/retrieval/visibility/cache/playback/sync, karaoke and Android Auto production code are unchanged, except the targeted shared root chrome/preferences/player presentation files listed below. No APK functional regression is ruled out without compilation and runtime tests. |
| 11–12 Validation and delivery | See actual results below. Full source delivered as numbered contiguous ZIP parts, max 20 MiB. Existing manual-only workflow is byte-identical both to the archive baseline and the separately uploaded `build-apk(6).yml`; no YAML replacement required. Signing and optional Last.fm credentials remain exactly as supplied. |

## Actual validation

- Reassembled baseline ZIP verified with CRC and SHA-256. Final archive file set and content hashes compared against the exact uploaded baseline; no removed files.
- Standalone Kotlin compiler (`kotlinc-jvm 1.9.0`) compiled and executed `ChromeRegression.kt` against the actual pure production geometry and scroll-direction classes: **1,031,828 assertions passed** (five widths, many compact/Search/mini intermediate states, non-overlap, density-scaled direction, hysteresis, reset, manual expansion, reversal, suspension and legacy preference precedence). This validates numeric geometry/logic only, not Compose layout or rendering.
- Original `Regression.kt` compiled and executed: **4,044 assertions passed**, covering lens geometry, collection fade/position geometry and appearance value encoding.
- Kotlin PSI syntax parser: **1,430 Kotlin/KTS files, zero syntax errors**. This is not type resolution or Android compilation. XML parser: **140 XML files passed**. Workflow YAML parsed; separately uploaded YAML matches source exactly.
- Added JVM JUnit `PrismScrollAdaptiveTest` and Android instrumentation `ScrollAdaptiveNavigationAppTest` for nested playlist gestures, manual expansion, inactive Search restoration, horizontal movement and disabled/reduced-motion smoke coverage. These Android/Gradle suites have NOT been compiled or executed.
- Attempted `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleRelease --no-daemon`. BLOCKED at wrapper download: `java.net.UnknownHostException: services.gradle.org` fetching Gradle 9.8.0. No Android SDK/Gradle distribution available in this environment. No Kotlin Android type checking, Gradle tests, APK assembly or signed APK verification completed. GitHub Actions can attempt the build with the unchanged workflow; successful compilation is not claimed.
- Remaining physical-device checklist: all listed root/nested routes and list/grid types; actual slow/fast/reverse/interrupt scroll, manual expansion and retained list position; no accidental compact during controls, horizontal/reorder/programmatic scroll or keyboard; both Search configurations and actual IME/voice/query restore; Now Playing from compact/expanded and queue, title/artist/control flight; on/off switch, saved preference and Backup & Restore; light/dark and reduce motion; playback continuity and high refresh frame timing on HONOR Magic 8 Pro. None of these are reported as passed.

## Exact modified-file inventory relative to uploaded Build 2 Additional Revision

13 modified, 3 added, 0 removed, 1969 byte-identical original files.

Modified:
- `app/src/main/java/com/prism/music/MainActivity.kt`
- `app/src/main/java/com/prism/music/PrismChromeGeometry.kt`
- `app/src/main/java/com/prism/music/PrismGlassChrome.kt`
- `app/src/main/java/com/prism/music/PrismaFloatingNav.kt`
- `app/src/main/java/com/prism/music/data/prefs/PrismGlassAppearance.kt`
- `app/src/main/java/com/prism/music/data/prefs/Settings.kt`
- `app/src/main/java/com/prism/music/ui/player/CoverFlight.kt`
- `app/src/main/java/com/prism/music/ui/player/MiniPlayer.kt`
- `app/src/main/java/com/prism/music/ui/player/NowPlaying.kt`
- `app/src/main/java/com/prism/music/ui/screens/settings/TabsMiniPlayerPage.kt`
- `app/src/main/res/values/strings.xml`
- `docs/PRISM-GLASS-BUILD-2.md`
- `tools/prism-glass/ChromeRegression.kt`

Added:
- `app/src/androidTest/java/com/prism/music/ScrollAdaptiveNavigationAppTest.kt`
- `app/src/main/java/com/prism/music/PrismScrollDirection.kt`
- `app/src/test/java/com/prism/music/PrismScrollAdaptiveTest.kt`

Removed: none.


## Build 2 Scroll-Adaptive Navigation — Kotlin compile correction (2026-12-10)

GitHub Actions commit `de073fe84868b8f36e2daa26a650f412aa2683e1` passed source reassembly, Java/Gradle/SDK setup, signing validation, resources and KSP, but `:app:compileReleaseKotlin` failed at `MainActivity.kt:1404` with unresolved references `enabled` and `clickLabel`. Last.fm was disabled because both optional credentials were unset; not a build error.

Restored `MinimalTab`'s original clickable call, including `onClickLabel = tab.label` and default enabled state. `TabItem` retains the correctly scoped new parameters. The entire MinimalTab function now matches the Additional Revision baseline exactly.

Inventory relative to the preceding Scroll-Adaptive revision: only `app/src/main/java/com/prism/music/MainActivity.kt` (one line) and `docs/PRISM-GLASS-BUILD-2.md` (this note) modified. All other 1,983 archive entries byte-identical; none added or removed. Cumulative inventory remains 13 modified, 3 added, 0 removed. Version 1.0.1 / 2, application ID, branding, workflow and signing unchanged.

Validation: exact baseline function comparison, archive content comparison, ZIP CRC and split reassembly passed. Reported unresolved references corrected in source; Android recompilation, Gradle tests, APK assembly and device behavior remain unverified. New GitHub Actions run required; no workflow replacement.
