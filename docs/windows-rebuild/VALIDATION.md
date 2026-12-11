# Validation — accumulated reconstruction

## Executed locally

- Verified repository commit and successful baseline CI runs through GitHub connector; they predate this revision.
- Retrieved baseline source and checked 33 Main.kt anchors and 19 further exact anchors across Android lyrics, desktop player/store/catalogue/decoder. All matched once. Checkpoint and tablet source transformations include additional fail-closed checks at application time. Full application against a cloned working tree has not run.
- Local Kotlin 1.9/JDK 21: 2,797 workspace/queue cases passed; LargePanePolicy.kt copied from inspected baseline and Git blob hash exactly verified (`d7f79a8a35d66e74d99152bd79697b8b8cd4d9ad`). Pure policy tests, not rendered UI.
- Local Kotlin 1.9/JDK 21: 34,856 PCM channel samples passed across 4 original crossfade curves, four fixture lengths and chunk boundaries. Baseline CrossfadeCurve and PcmTransitions Git blob hashes verified before transforming PCM mixer. Tests do not establish native device audio behavior.
- Python SQLite: exact playlist SQL schema/UPSERT rollback/retry, order, dedupe, cascade, timestamp conflict and reopen passed. Exact preferences SQL schema/list/scalar UPSERT rollback/restart passed. Python SQL tests do not prove Kotlin JDBC migration works.
- Python script syntax and validation workflow YAML parsing passed. Tablet patch previously tested pure geometry; not device verified.

## Unexecuted / blocked

GitHub `git ls-remote` failed: Could not resolve host github.com. No full clone or Gradle dependency retrieval, Android SDK, Windows OS/WASAPI device, signed-in test accounts, physical tablets or desktop graphics. New Android/Windows source has not been compiled or rendered. New Gradle/JDBC/Compose/native tests and full provider/runtime tests not executed. No source or build distributed as complete. No GitHub workflow was dispatched for this revision because it has not been pushed.

## CI

The new branch-only workflow `.github/workflows/reconstruction-validation.yml` will run focused Android regression tests (tablet search, original LRC/lyrics, embedded lyrics, glass defaults) and desktop native/JVM tests when branch is pushed. The existing independently triggered Android release APK and Windows EXE/MSI/portable workflows are retained unchanged. Use them on the reconstruction branch. On actual devices verify tablet touch and Search, Windows independent panes and animations, audio output/seek/queue, local lyrics, DB migration, installers and upgrades. Do not mistake successful compilation for full parity.

## Continuation validation (new integration)

- Executed local Kotlin 1.9/JDK21 compilation of `DesktopStemMix.kt`, `DesktopLyricDatabase.kt`, `LyricPreferences.desktop.kt` and the standalone `local-validation/StemMixCheck.kt`. The latter ran 338,580 actual stereo channel samples (three sample rates, three starting gains, three targets), checking gain endpoint, finite bounded output and per-frame slew. This tests subtraction and gain control only, not neural inference, decoded alignment or actual playback.
- Python SQLite ran `validate_lyrics_sql.py` against actual SQL literals from `DesktopLyricDatabase.kt`: schema version, update, namespace, cache miss removal, reopen and persisted data passed. Re-ran prior playlist and preferences SQL tests successfully. Kotlin DAO compiled, JDBC runtime remains untested.
- Python patch script bytecode compilation and validation workflow YAML parsing passed. Checked pinned Android lyric preference/cache/diagnostic boundary counts, original `TrackPcm` constructor/refill/close, and desktop catalogue / UI call sites from connector reads. Fail-closed baseline hash and exact-anchor checks will run on the user's clone; full patch application has NOT run locally.
- Added `DesktopContinuationTest.kt` for original OAuth PKCE/state, Windows DPAPI roundtrip with synthetic secrets, SQLite DAO/preferences reopen, original TTML/LRC and sync editor, and stem gain control. Those Gradle tests are not executed. Prior pure checks listed above belong to earlier package, not a new full build.
- The original neural model release/checksum is pinned, but neither the download nor inference was executed. The actual provider, desktop/native/Android builds and physical runtime are unverified. See `CONTINUATION-BLOCKERS.md` for separation of missing implementation and validation limitations.
