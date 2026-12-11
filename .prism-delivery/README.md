# Apply Build 7 unified changes

Base: `0f1271a01bf8f3f7a7e0040eb58d68cb8208ea28` on main. No remote writes. Patches are independent, touch disjoint paths and can be applied in either order. No deleted or renamed paths.

## Preferred Git patch workflow
Extract outside the checkout. In the repo root check `git status --short` and `git rev-parse HEAD`. Stop if dirty or HEAD differs; reconcile rather than force. Run `git apply --check <extracted-path>/.prism-delivery/tablet.patch`, then `git apply <extracted-path>/.prism-delivery/tablet.patch`. Repeat for `windows.patch` if desired. Review `git diff`, `git status`, then commit and push. Both patches were checked and applied against reconstructed verified touched-file originals (not a full remote clone); resulting files match the overlay byte-for-byte.

## GitPush alternative
Extract the ZIP, physically remove `.prism-delivery` from the upload folder, and upload only `app/` and `tools/` for Android, `desktop/` for Windows, or all three together, preserving paths at repository root. Do not upload metadata/patches. Do not apply both overlay and patches. Verify base and manifest; reconcile newer changes before overwrite. No .github files, signing changes or archive parts.

Run existing Android build-apk.yml and Windows build-windows.yml manually and independently. See reports and raw logs. Partial development candidate, not a verified release.
