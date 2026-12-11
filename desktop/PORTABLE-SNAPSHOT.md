# Isolated desktop source snapshot

Frozen from Prism Glass 1.0.6 (7), revised Windows baseline SHA-256 b9c8f357c5ba1a2976cc9f4c2b47105a54abefc69985c3ce2afba0ea939fc84f; includes explicitly requested default changes. Source in `src/main/kotlin/com/prism/music/` is independent of the Android app. Catalogue files use the prior desktop JVM boundary substitutions; no live generation or Android source paths. Future updates must explicitly review and copy selected changes, with tests on each platform. Upstream attribution and repository license retained.

Native Windows revision: added frozen DSP, FFT, separation and transition sources from the platform-separated Build 7 Android baseline (33e94a32d3ed0c1ce3fe03326c14ded8866e6152ba63287edc9ae0027c8729cb). PCM processor lifecycle adapted for JVM. No live Android dependency. Snapshot checksums cover the frozen Kotlin files; they do not assert feature parity.
