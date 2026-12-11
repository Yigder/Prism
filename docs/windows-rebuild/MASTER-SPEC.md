# Prism Glass — Complete Windows Reconstruction & Unified Cross-Platform Architecture

## Primary objective

Implement a complete, production-quality Windows version of Prism Glass with full functional, visual, behavioral and animation parity with the latest Android version.

Repository:
https://github.com/jared-dot/Prism-Glass

The attached Windows desktop workspace reference is approved and must be used as the authoritative desktop layout.

A complete architectural reconstruction is authorized if necessary. Do not preserve incomplete or unsuitable implementations merely because they already compile.

However, preserve the original Prism functionality, algorithms, user experience and established Prism Glass design identity.

The intended result is one unified music application available on Android phones, Android tablets and Windows PCs, not an Android application accompanied by a feature-reduced desktop client.

## 1. Baseline and preservation

Use the latest successfully integrated repository source.

Before starting:

- Identify the latest stable Android and Windows commits.
- Preserve any concurrent tablet refinements.
- Create a dedicated development branch for the reconstruction.
- Record the baseline commit and existing build status.
- Inventory all Android features, settings, engines, integrations, screens, animations and platform dependencies.
- Inspect the actual implementation and call paths rather than relying exclusively on README files or previous feature reports.

Preserve the existing Android phone and tablet experience throughout the migration.

Do not change:

- Application ID.
- Existing app icon.
- Signing identity.
- Update compatibility.
- Existing user data.
- Established Android layouts.
- Existing Liquid Glass appearance.
- Existing working functionality and animations.

Do not revert previously implemented improvements.

## 2. Reference implementations

Use the following projects selectively:

**Prism — Authoritative functional foundation**

https://github.com/Yigder/Prism

Preserve its original features, algorithms, audio engines, integrations, personalization and behavior.

**Metrolist — Cross-platform integration reference**

https://github.com/MetrolistGroup/Metrolist

Investigate compatible implementations for authentication, streaming, media playback, downloads, native desktop integration and other relevant platform services.

**FocalSonic — Desktop implementation reference**

https://github.com/SamsidParty/FocalSonic

Investigate desktop workspace behavior, window management, native interactions and Apple Music-inspired presentation.

**Apple Music — Visual and motion reference**

Use its desktop spatial organization, visual hierarchy, artwork presentation and fluid animations as inspiration while following the approved Prism Glass workspace.

Inspect the actual upstream source before adopting implementations.

Do not indiscriminately merge entire applications. Retain all required licenses, attribution and source notices.

## 3. Unified application architecture

Replace the existing frozen desktop source snapshot approach with a maintainable canonical shared architecture.

The current `desktop/PORTABLE-SNAPSHOT.md` documents manually maintained copies of portable Android components. Eliminate this long-term duplication.

Use Kotlin and Compose Multiplatform.

Establish shared modules for:

- Domain models and application state.
- Networking and stream resolution.
- Authentication and account management.
- Library repositories and database.
- Playback orchestration and queue management.
- Audio analysis and processing algorithms.
- Lyrics and Canvas.
- Recommendations and personalization.
- Settings and appearance.
- Backup and synchronization.
- Design tokens and reusable UI components.
- Animation and motion policies.

Use common Kotlin Multiplatform source sets wherever appropriate, shared JVM modules for JVM-specific libraries, and platform-specific adapters for operating-system dependencies.

Do not force Android-specific code into common source sets.

Android and Windows must retain independently buildable platform entry points and CI workflows.

A fix to a portable algorithm or shared component should benefit both platforms without manually copying source files.

Avoid introducing unnecessary abstraction layers, duplicated state, competing repositories or multiple sources of truth.

## 4. Database and persistence reconstruction

Replace the limited desktop properties and JSON-backed library architecture with a complete transactional database.

Investigate Room Multiplatform and SQLite compatibility with the current Prism database.

Reuse the existing Android data models, repository semantics, queries and migrations wherever possible.

Support:

- Songs, artists and albums.
- Favorites and bookmarks.
- Playlists and nested playlist folders.
- Smart playlists and tags.
- Listening history.
- Play counts and listening statistics.
- Replay and historical recaps.
- Lyrics and translations.
- Artwork and Canvas metadata.
- Audio analysis and transition metadata.
- Per-song audio adjustments.
- Podcasts and episode progress.
- Downloads and cache metadata.
- Account-specific library state.
- Recommendation preferences.
- Playback sessions and queues.

Provide tested migrations for existing Android databases and current desktop storage.

Do not delete existing user data or silently reset preferences.

Use transactions, appropriate indexes, bounded caches, reactive queries and asynchronous database operations.

## 5. Authentication and online services

Implement the complete existing Prism authentication and integration feature set.

### YouTube Music

Support:

- Secure sign-in.
- Account switching.
- Session restoration.
- Personalized Home.
- Account library.
- Liked songs and playlists.
- Playlist editing.
- Uploaded music.
- Search suggestions and history.
- Artist, album and playlist browsing.
- Recommendations and radio.
- Music videos.
- Public and authorized account-specific playback.
- Complete pagination and continuation loading.

Reuse Prism's existing InnerTube client, catalogue parsers, ranking logic, account handling and stream resolution policies.

Use supported authentication mechanisms and appropriate secure desktop browser integration. Do not bypass access restrictions, DRM or provider authorization.

### Spotify

Port the complete Spotify integration available in Android Prism.

Include:

- Secure account authentication.
- Existing PKCE authorization where applicable.
- Browser-based authorization and validated loopback callbacks.
- Token refresh.
- Library and playlist import.
- Nested playlist folders.
- Liked songs.
- Recently played and top tracks.
- Track matching.
- Existing synchronization behavior.
- Spotify Canvas.
- Existing playlist editing and queue integration where authorized.

Spotify functionality must match the Android implementation and actual granted service permissions.

### Additional integrations

Port Last.fm, Discord presence and all other relevant integrations discovered in the Android inventory.

Preserve existing behavior rather than implementing simplified replacements.

Store account credentials securely using Windows DPAPI or another appropriate OS-protected mechanism.

Never write credentials, cookies, authorization headers or signed streaming URLs to ordinary logs or portable backups.

## 6. Complete playback architecture

Replace or substantially restructure `DesktopPlayerConnection.kt` if its current architecture cannot support full Prism functionality.

Create a coherent shared playback coordinator responsible for:

- Playback state.
- Queue management.
- Track preparation.
- Audio source resolution.
- Buffering.
- Playback clocks.
- Seeking.
- Transition scheduling.
- Audio processing.
- Audio analysis.
- Recovery and session restoration.

Retain and improve the existing native Windows foundation:

- FFmpeg decoding.
- JavaCPP integration.
- Sonic time stretching and pitch processing.
- miniaudio.
- WASAPI.
- Native PCM ring buffer.
- Existing C++ audio bridge.

Do not downgrade playback to JavaFX, a browser media element or another simplified adapter.

Use the original Android playback engine as the behavioral and algorithmic reference.

Implement all existing playback features, including:

- Play, pause, previous and next.
- Queue editing and reordering.
- Play next and add to queue.
- Shuffle modes.
- Repeat modes.
- Autoplay and radio.
- Playback history.
- Session restoration.
- Seek and scrubbing.
- Local and online playback.
- Offline playback.
- Podcasts and episode progress.
- Audio quality selection.
- Stream caching.
- Network recovery.
- Device recovery.
- Playback diagnostics.
- Background playback.

Use the actual consumed audio position as the authoritative playback clock wherever appropriate.

Prevent stale resolver completions, stale decoder output, race conditions and playback state inconsistencies.

## 7. Advanced audio engine parity

Integrate all existing Prism audio algorithms into the live desktop playback pipeline.

### Transitions

Implement complete:

- Gapless playback.
- Crossfade.
- Original transition curves.
- Intelligent AutoMix.
- DJ Mode.
- Beat matching.
- Tempo matching.
- Harmonic key matching.
- Energy-aware transition selection.
- Skip blending.
- Next-track preparation.
- Transition preview.
- Existing transition effects.

Reuse original Prism algorithms such as `MixMoves`, `MusicKey`, `SharedTempo`, `TransitionFx`, `SongShape` and other relevant components.

Do not substitute generic fixed-duration crossfade for intelligent AutoMix.

### Audio adjustments

Implement:

- Independent speed and pitch.
- Per-song adjustment persistence.
- Parametric equalization.
- Equalizer presets.
- Headphone equalization.
- Loudness normalization.
- Spatial audio.
- Existing audio effects.
- Audio meters.
- Waveforms.
- Key and BPM analysis.
- Nerd statistics.
- All other Android audio settings.

Every setting must control the actual processing engine.

Test equivalent Android and Windows processing behavior with identical deterministic audio fixtures.

Keep allocation, blocking operations, network access, inference and database access outside real-time audio callbacks.

## 8. Neural karaoke and stem separation

Implement the complete original Prism neural karaoke system.

Reuse the existing Spleeter implementation, ONNX model behavior, FFT processing and stem algorithms.

Integrate:

- Model installation and validation.
- Audio decoding.
- Vocal and instrumental separation.
- Background inference.
- Stem caching.
- Playback synchronization.
- Vocal and instrumental controls.
- Karaoke playback modes.
- Existing speed and pitch interactions.
- Seeking and track changes.
- Cancellation.
- Memory management.
- Next-track preparation.
- Cache management.
- Progress and error reporting.

Support universal CPU inference.

Investigate optional GPU acceleration through compatible ONNX Runtime execution providers, including NVIDIA CUDA and Windows-compatible GPU backends where supported.

Automatically select a supported backend, with reliable CPU fallback.

Do not require an NVIDIA GPU for ordinary functionality.

Validate actual output, stem alignment, playback transitions and inference failure handling.

Merely including the neural source code or ONNX dependency does not constitute implementation.

## 9. Full lyrics engine

Port the complete Android lyrics repository rather than retaining a simplified desktop lyrics parser.

Reuse existing Prism lyrics formats, providers, matching logic, caching and synchronization.

Implement:

- Plain lyrics.
- Line-synchronized lyrics.
- Word-by-word synchronized lyrics.
- Instrumental gaps.
- Romanization.
- Translation.
- Existing provider selection.
- Lyrics search.
- User-provided lyrics.
- Lyrics editing.
- Embedded local lyrics.
- Timing adjustment.
- Seek by lyric line.
- Original animated lyric presentation.
- Fullscreen lyrics.
- Sidebar lyrics.
- Existing lyric appearance controls.

Lyrics timing must use the actual playback clock and correctly account for playback speed, seeking and transitions.

Preserve the original lyrics animation quality and scrolling behavior.

## 10. Canvas, video and artwork

Port Prism's complete animated artwork and Canvas system.

Reuse existing clip discovery, matching, caching, prefetching, timing and fallback policies.

Replace Android-specific media APIs with appropriate desktop decoding and rendering adapters.

Support:

- Animated album artwork.
- Spotify Canvas where authorized.
- Immersive Canvas.
- Music video playback.
- Static artwork fallback.
- Dynamic artwork-derived colors.
- Mesh gradients.
- Original Now Playing backgrounds.
- Album and artist artwork.
- Artwork shared-element transitions.
- Visibility-aware video rendering.
- Canvas prefetching.
- Cache management.

Use hardware-assisted decoding and rendering when supported, with reliable fallback.

Avoid unnecessary CPU/GPU usage when Canvas is hidden, minimized or offscreen.

Do not display static placeholder artwork as a substitute for working animated artwork.

## 11. Complete library and personalization

Port every existing Android library and personalization capability.

Include:

- Recently played.
- Recently added.
- Saved songs.
- Artists.
- Albums.
- Playlists.
- Nested playlist folders.
- Favorites.
- Pinned content.
- Smart playlists.
- Downloads.
- Offline library.
- Local audio.
- Local metadata.
- Embedded artwork.
- Playlist artwork.
- Tags.
- Search within collections.
- Duplicate management.
- Multi-selection.
- Sorting and filtering.
- Listening history.
- Statistics and Replay.
- Discover.
- For You.
- Made For You.
- Release Radar.
- Seasonal mixes.
- Personalized recommendations.
- Podcasts.
- RSS feeds.
- Episode downloads.
- Existing import and export functionality.
- Music recognition.
- All other library features identified during the source audit.

Use the existing Prism algorithms and data semantics.

Do not replace personalized content with generic or hardcoded shelves.

## 12. Approved Windows workspace

The attached reference image is the approved desktop layout.

Recreate its spatial organization and visual hierarchy while preserving Prism Glass's established visual language.

### Left sidebar

Implement a permanent, resizable and collapsible sidebar.

Include:

- Integrated Search.
- Home.
- Library.
- Podcasts.
- Recently added.
- Artists.
- Albums.
- Songs.
- Downloads.
- Playlist folders.
- Playlists.
- Favorites.
- Other relevant library destinations.
- Settings.

Include proper playlist and folder creation, editing and organization.

The sidebar must support smooth collapse and expansion, scrolling, selection animations and drag-and-drop where appropriate.

### Center browsing workspace

The center pane must contain the complete browsing experience.

Include all Android-equivalent pages, shelves, detail screens, search results, collection views and settings.

Adapt shelf density and content arrangement responsively to available width.

Maintain consistent artwork sizes, corner radii, typography, spacing, menus and navigation.

Use meaningful loading, error, empty and retry states.

Do not create simplified desktop versions of feature-rich Android pages.

### Right sidebar

Implement a resizable and collapsible contextual pane.

Support:

- Now Playing.
- Animated artwork and Canvas.
- Track information.
- Artist information.
- Lyrics.
- Queue.
- Relevant playback actions.

Retain selected pane state and support independent scrolling.

All visible panes must remain independently interactive.

Hidden or collapsed panes must not intercept input.

### Permanent bottom player

Use the approved full-width floating Liquid Glass playback bar.

Include:

- Current track artwork.
- Track and artist information.
- Previous, play/pause and next.
- Seek bar and playback times.
- Shuffle and repeat.
- Favorite action.
- Queue and lyrics access.
- Volume.
- Audio output controls.
- Additional playback options.

Arrange controls responsively without sacrificing functionality.

Keep playback controls visible during browsing and settings navigation.

### Native window

Retain native minimize, maximize, restore and close functionality.

Support fullscreen Now Playing, compact window mode and responsive layouts.

Do not stretch a phone interface across a desktop window.

## 13. Liquid Glass and appearance parity

Use a shared canonical design system derived from the latest working Android Prism Glass implementation.

Preserve:

- Regular and Clear glass materials.
- Refraction.
- Transparency.
- Tint.
- Blur.
- Wash.
- Highlights.
- Shadows.
- Adaptive contrast.
- Dynamic color.
- Mesh gradients.
- Inner optical borders.
- Rounded geometry.
- Scroll-edge effects.
- Frosted menus.
- Existing appearance settings and defaults.

Use Haze, Skia shaders and compatible desktop rendering techniques.

Where identical rendering APIs are unavailable, implement equivalent visual behavior using the appropriate platform-specific renderer.

Validate rendered output rather than assuming that equal numerical settings produce identical optics.

Avoid adding unrelated Material Design styling.

## 14. Complete animation parity

Inventory every existing Android animation and provide a corresponding Windows implementation.

Include:

- Navigation selection lens.
- Search expansion and dismissal.
- Shared-element artwork flight.
- Now Playing expansion and collapse.
- Sidebar transitions.
- Popup expansion from originating buttons.
- Menu dismissal.
- Track changes.
- Dynamic background changes.
- Queue transitions.
- Lyrics scrolling and highlighting.
- Artwork expansion.
- Playback control animations.
- Settings transitions.
- Library interactions.
- Hover and press effects.
- Drag-and-drop feedback.

Reuse canonical animation specifications and shared transition state wherever possible.

Ensure interruption, reversal, cancellation, rapid interaction, resizing and reduced-motion behavior are correct.

Do not replace existing sophisticated animations with instantaneous state changes.

Any new functionality must include appropriate animations consistent with Prism Glass.

Prevent flickering, clipping, duplicated content, incorrect shared-element bounds and temporary opaque surfaces.

## 15. Native Windows integration

Implement proper desktop application functionality.

Include:

- Windows System Media Transport Controls.
- Media flyout metadata and artwork.
- Hardware media keys.
- Configurable keyboard shortcuts.
- Mouse hover.
- Right-click context menus.
- Trackpad scrolling.
- Touchscreen support.
- File and folder drag-and-drop.
- Ctrl and Shift multi-selection.
- Audio output device enumeration and selection.
- Default audio device changes.
- Device disconnection recovery.
- System tray.
- Background playback.
- Native notifications.
- Sleep and resume recovery.
- High-DPI scaling.
- Multi-monitor behavior.
- Persistent window geometry.
- Window snapping compatibility.
- Accessible keyboard navigation.
- Screen-reader semantics.
- Supported file associations and deep links.

Use Windows-specific services where appropriate.

Android Auto and genuinely Android-exclusive system integrations are acceptable platform exceptions.

Ordinary music playback, audio effects, Canvas, lyrics, karaoke and library functionality are not acceptable platform exceptions.

## 16. Cross-device functionality

Implement the approved additional cross-platform capabilities.

Build upon Prism's existing device-linking and backup infrastructure where suitable.

### Portable backup

Provide full bidirectional backup compatibility between Android and Windows.

Preserve supported settings, library data, playlists, listening history, statistics and per-song adjustments.

Do not transfer raw platform-specific paths, caches or authentication secrets.

### Device identification

Correctly distinguish:

- Playing on phone.
- Playing on tablet.
- Playing on PC.
- Other supported linked playback devices.

Do not hardcode mobile device labels on Windows or tablets.

### Device pairing

Support secure device discovery and explicit pairing.

Use authenticated and encrypted communication.

Allow users to revoke linked devices.

### Playback handoff

Allow users to continue an existing playback session on another linked device.

Transfer supported track identities, queue, position, playback mode and relevant settings.

Prevent unintended simultaneous playback.

Handle unavailable tracks and provider permissions gracefully.

### Remote playback control

Allow supported linked devices to control playback on another device.

Include play, pause, seek, previous, next, queue and volume controls where supported.

### Library and history synchronization

Implement synchronization for supported library entities, playlists, settings and listening history.

Provide explicit synchronization settings, conflict handling, deduplication, deletion semantics, offline changes and recovery.

Use stable identifiers and versioned synchronization protocols.

Do not assume that sharing database schemas automatically provides synchronization.

## 17. Performance engineering

Treat performance as a core requirement.

Audit:

- Startup time.
- Memory consumption.
- Idle CPU usage.
- GPU usage.
- Frame pacing.
- Playback latency.
- Audio underruns.
- Seek latency.
- Track transitions.
- Artwork decoding.
- Canvas decoding.
- Database queries.
- Network requests.
- Neural inference.
- Large playlists.
- Large libraries.
- Window resizing.

Use lazy UI composition, stable state models, appropriate caching, bounded concurrency, cancellation and efficient background processing.

Avoid excessive recomposition, unnecessary allocations and redundant glass backdrop sampling.

Maintain smooth animation at the display's supported refresh rate where practical.

Do not introduce performance regressions on Android to improve desktop performance.

## 18. Windows packaging

Retain independent Windows build automation.

Produce working:

- Windows EXE installer.
- Windows MSI installer.
- Portable distribution.

Retain a self-contained runtime.

Preserve the existing installer upgrade identity where compatible.

Audit the current packaging configuration, including:

- Java runtime modules.
- FFmpeg classifiers.
- JavaCPP binaries.
- ONNX Runtime.
- Native audio libraries.
- Duplicate dependencies.
- Optional neural model resources.

Measure actual installer size, portable archive size and installed application size independently.

Reduce unnecessary installation size without sacrificing functionality.

Download optional large models on demand where appropriate, with integrity verification and offline reuse.

Include correct application icon, metadata, licenses and source notices.

Validate clean installation, upgrades, uninstallation and portable execution.

## 19. Implementation execution strategy

This is an implementation task, not another architecture proposal.

Begin implementing immediately after establishing the baseline and comprehensive feature inventory.

Use the following internal dependency order:

1. Canonical shared architecture and platform boundaries.
2. Database and persistence.
3. Authentication, networking and integrations.
4. Playback orchestration and native audio.
5. Advanced DSP, AutoMix and DJ Mode.
6. Neural karaoke, Canvas and lyrics.
7. Library, personalization and offline functionality.
8. Approved Windows workspace and animation parity.
9. Native Windows integration.
10. Cross-device functionality.
11. Performance, packaging and final validation.

This order may be adjusted when technically necessary, but no required feature may be silently excluded.

Work through coherent incremental commits.

Run relevant tests at each checkpoint.

Keep intermediate states buildable wherever possible.

Do not merge incomplete migration work into the stable main branch.

Do not stop after creating module skeletons, interfaces or a feature inventory.

Do not stop merely because a Windows executable successfully compiles.

## 20. Context and usage efficiency

Maintain persistent development records inside the reconstruction branch:

- `docs/windows-rebuild/MASTER-SPEC.md`
- `docs/windows-rebuild/FEATURE-PARITY.md`
- `docs/windows-rebuild/ARCHITECTURE.md`
- `docs/windows-rebuild/PROGRESS.md`
- `docs/windows-rebuild/VALIDATION.md`

Record:

- Baseline commit.
- Implementation decisions.
- Changed source paths.
- Completed functionality.
- Remaining functionality.
- Known regressions.
- Test commands and actual results.
- External blockers.
- Next concrete implementation action.
- Last verified commit.

Update the progress records after each significant checkpoint.

If a context or usage limit interrupts development, leave a coherent checkpoint and sufficient information for the next session to resume without repeating the full repository audit.

Avoid repeatedly reading unchanged files, regenerating complete source archives, rerunning irrelevant builds or producing unnecessarily long progress reports.

Do not sacrifice implementation quality for usage efficiency.

## 21. Mandatory feature parity audit

Construct a comprehensive feature matrix from the actual Android source.

Do not limit the audit to features explicitly mentioned in this specification.

For every feature, track:

- Android source reference.
- Shared implementation.
- Windows implementation.
- Engine integration.
- UI integration.
- Automated test coverage.
- Windows runtime validation.
- Android regression validation.
- Final parity status.

A feature must not be marked complete simply because a related class, algorithm, dependency or UI control exists.

Use the following status distinctions:

- Missing.
- In progress.
- Implemented in source.
- Integrated.
- Automated tests passed.
- Runtime verified.
- Full parity verified.
- Genuine platform exception.
- Externally blocked.

Explain genuine exceptions and external blockers individually.

## 22. Mandatory validation

Add and execute meaningful tests covering:

- Database migrations.
- Authentication and session lifecycle.
- Catalogue parsing.
- Stream resolution.
- Network recovery.
- Offline playback.
- Queue behavior.
- Playback restoration.
- Decoder correctness.
- Gapless transitions.
- Crossfade.
- AutoMix.
- DJ Mode.
- DSP output.
- Independent speed and pitch.
- Neural stem separation.
- Lyrics synchronization.
- Canvas timing.
- Library operations.
- Portable backup round trips.
- Device pairing.
- Playback handoff.
- Remote controls.
- Synchronization conflicts.
- Windows media integration.
- Audio device changes.
- Responsive desktop layout.
- Animation interruption.
- Input handling.
- Installation and upgrades.

Use real deterministic fixtures where possible.

Run Android unit and integration tests to detect regressions.

Run Windows-native and desktop JVM tests.

Build both Android and Windows distributions.

Where physical device testing is unavailable, clearly identify the remaining runtime validation instead of claiming it passed.

Never report unexecuted tests as successful.

## 23. Final acceptance criteria

The reconstruction is complete only when:

- All existing portable Android features have functional Windows equivalents.
- All approved additional cross-device features are implemented.
- The approved Windows workspace is faithfully reproduced.
- Every visible control performs its intended function.
- Every supported setting affects the actual corresponding engine.
- All portable algorithms have a canonical shared implementation where practical.
- Existing Android phone and tablet behavior remains intact.
- All platform-appropriate animations are implemented.
- Native Windows services function correctly.
- Existing user data survives migration.
- Playback and audio processing are reliable.
- Installation and upgrades work correctly.
- Relevant automated tests pass.
- Required runtime behavior has been verified.
- Remaining external restrictions and genuine platform exceptions are explicitly documented.

No placeholder screens.

No fake functionality.

No disconnected settings.

No silent feature omissions.

No unnecessary simplifications.

No misleading completion claims.

No wholesale replacement of Prism functionality with another music player's behavior.

The finished Windows version must feel like the same Prism Glass application available on Android, adapted properly to desktop computing.

Proceed with implementation.