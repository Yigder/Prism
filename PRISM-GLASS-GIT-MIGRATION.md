# Prism Glass — Git source migration

Baseline: the uploaded Prism-Glass-main (1).zip, inner source SHA-256 `0c0ed013691f04995c753ef2bb3a61304304d203dc74bad07ecd6aacab7f2a85`. Contains Build 7 Tablet Refinement; versionName 1.0.6, versionCode 7, applicationId com.jared.prismglass.

- All 2133 original source files retained. Only README, .gitignore and the two workflow source-location steps changed. 2129 original files are byte-identical. The 10 public repository image files are included.
- No Android or Windows application source, dependencies, signing logic, secrets, version settings, Windows build/package steps, playback or user data changes. Manual workflow triggers, Android Last.fm environment variables, signing verification and cleanup are unchanged.
- The Android workflow now uses the checked-out root; the Windows workflow uses the checked-out desktop directory through SOURCE_DIR. The ZIP parts are no longer needed.
- Both YAML files parsed; all steps except source location compared identical. Linux source verification step executed successfully. All 2143 pre-report files staged successfully in a disposable Git repository. No Git history or .git directory bundled.
- The Android and Windows builds were not executed for this migration; this does not fix or validate any existing tablet/UI/compiler defects. No remote repository modification or workflow dispatch performed.

## Install in an existing clone (PowerShell)

Extract the contents of the single ZIP into the existing clone root, keeping its .git folder. Confirm the working tree is clean before starting. Remove only the old root archive files, then stage and commit the extracted files:

```powershell
Remove-Item -Path .\prism-glass-source.zip.part* -ErrorAction SilentlyContinue
Remove-Item -Path .\prism-glass-source.zip -ErrorAction SilentlyContinue
git add -A
git status --short
git commit -m "Migrate to tracked Prism Glass source"
git push origin main
```

Do not commit this delivery ZIP itself, or signing keys. Run Build Prism Glass APK manually with release signing. Existing GitHub repository secrets are retained because the repository itself is unchanged.
