<div align="center">

<img src="images/prism-glass.png" width="112" alt="Prism Glass monochrome application icon" />

# Prism Glass

**Your music, through a different lens.**

An independent Android music player fork of [Prism](https://github.com/Yigder/Prism),<br />
reimagined through an Apple Music-inspired visual language.

[![Android](https://img.shields.io/badge/Android-8.0%2B-18181B?style=for-the-badge&logo=android&logoColor=3DDC84)](https://www.android.com/)
![Liquid Glass](https://img.shields.io/badge/Liquid_Glass-18181B?style=for-the-badge)
[![GPL](https://img.shields.io/badge/GPL--3.0%2B-18181B?style=for-the-badge)](LICENSE)
![Status](https://img.shields.io/badge/Work_in_Progress-D92A50?style=for-the-badge)

[**Download / Releases**](https://github.com/jared-dot/Prism-Glass/releases) · [**Original Prism**](https://github.com/Yigder/Prism) · [**Issues**](https://github.com/jared-dot/Prism-Glass/issues)

</div>

---

<div align="center">
<img src="images/prism-hero.jpg" width="960" alt="Prism Glass visual showcase" />
</div>

## ✦ A different look. A familiar foundation.

Prism Glass is a personal, design-focused fork of Prism, created to bring a cleaner, more immersive Apple Music-inspired listening experience to Android without rebuilding the original music player from scratch.

The idea is simple: let artwork lead, keep navigation out of the way, and make everyday interactions feel more connected. Floating glass controls, adaptive artwork environments, restrained typography and fluid transitions define the project's visual direction.

The playback, library, lyrics and other core capabilities are largely inherited from the original Prism project. Prism Glass is primarily an exploration of **how a music player can look and feel**, with full credit to its upstream foundation.

## ◇ A closer look

<div align="center">

<img src="images/prism-01-browse.jpg" width="720" alt="Source-derived Home and Library UI previews with floating mini-player and separate Search button" />

**Browse your way.** Personalized Home sections, a customizable library and floating controls that keep the music close.

<img src="images/prism-02-collections.jpg" width="720" alt="Source-derived Artist and Album UI previews with full-page artwork-derived backgrounds" />

**Artwork takes center stage.** Immersive collection headers, adaptive palettes and simplified playback controls.

<img src="images/prism-03-search-menus.jpg" width="720" alt="Source-derived Search and adaptive action menu UI previews" />

**Less interruption.** Bottom Search, voice search access, and translucent action menus.

<img src="images/prism-04-player-appearance.jpg" width="720" alt="Source-derived Now Playing and Appearance UI previews" />

**Make it yours.** Artwork-led playback, adjustable glass and menu appearance, and monochrome launcher icons.

<img src="images/prism-05-lyrics-queue.jpg" width="720" alt="Illustrative synchronized lyrics and playback queue" />

**Stay with the music.** Follow synchronized lyrics and manage what plays next without leaving the listening experience.

<img src="images/prism-06-replay-speed.jpg" width="720" alt="Illustrative Replay listening statistics and per-song speed and pitch controls" />

**Listen on your terms.** Explore your listening history and personalize playback with per-song adjustments.

<img src="images/prism-07-playlist-compact.jpg" width="720" alt="Illustrative adaptive playlist and compact floating navigation" />

**More room for music.** Inset playlist artwork and compact navigation designed to give content more space.

</div>

> [!NOTE]
> These are source-derived UI reconstructions based on Prism Glass v1.0.3 (Build 4), with illustrative artwork and sample music data. They are not screenshots captured from a running APK. Exact appearance, optical effects, motion and feature availability may differ on a real device.

## ◈ Design & experience

| | |
| :--- | :--- |
| **Liquid Glass** | Floating navigation, mini-player, separate Search and translucent controls built around shared optical materials. |
| **Adaptive artwork** | Artist, album and playlist environments that take their character from the music's artwork. |
| **Fluid navigation** | Scroll-adaptive compact navigation, bottom Search and coordinated artwork-led collection transitions. |
| **Personal appearance** | Light and dark themes, accent colors, glass and menu sliders, customizable navigation and launcher icon options. |
| **Playback customization** | Preserved Prism player styles, speed and pitch controls, queue management and listening tools. |
| **Thoughtful details** | Artist typography, reusable collection layouts, adaptive menu contrast and accent-aware discovery and listening history. |

These describe the design direction and source-level features, not a guarantee that every detail is complete or validated on every device.

## ♫ Built on Prism

Prism Glass builds on the work of [Yigder and the Prism contributors](https://github.com/Yigder/Prism). The inherited foundation includes:

- YouTube Music playback, library organization, local files and downloads.
- Synchronized lyrics, translations and customizable player layouts.
- Karaoke / Sing, mixes, DJ features and playback transitions.
- Listening history, Replay, discovery, Android Auto and account integrations.
- Spotify-related features, including Canvas, where supported.
- Last.fm integration and playback personalization.

Availability depends on the build, device, account setup and third-party service support. For the original feature descriptions, documentation and upstream development, visit **[Yigder/Prism](https://github.com/Yigder/Prism)**.

## ✧ Details that make the difference

### A library that stays yours

Organize songs, albums, artists and playlists; browse downloaded and local music alongside supported online sources. The original Prism library and playback foundation remains central to the fork.

### A player that fits your listening style

Explore synchronized lyrics, queue editing, playback speed and pitch, and the inherited mixing and singing tools. Speed and pitch adjustments are designed to be remembered per song. Availability varies with the playback source and device.

### Appearance without a fixed look

Choose a theme and accent, adjust floating glass and menu materials independently, and select a monochrome or original launcher icon. Collection colors are designed to follow artwork rather than force every page into the same palette.

### Listening history, not just playback

Replay brings together on-device listening summaries and top artists and songs. Supported account integrations and Android Auto extend the experience beyond the main browsing screens.

## ↓ Download

When an APK is available, it can be downloaded from the [GitHub Releases](https://github.com/jared-dot/Prism-Glass/releases) page.

1. Choose the release you want to try.
2. Download its APK asset and open it on an Android device (Android 8.0 or newer).
3. Allow installation from your browser or file manager if Android requests it.

Back up important data before installing experimental builds. Updates over an existing installation require compatible application signing. Prism Glass uses its own application ID, `com.jared.prismglass`.

## ⌘ Source & build

The complete Android source is distributed in numbered ZIP parts at the repository root. Download all parts from the same revision before reassembling them.

```sh
cat prism-glass-source.zip.part* > prism-glass-source.zip
unzip prism-glass-source.zip
```

From the extracted source, use the included Gradle wrapper:

```sh
./gradlew :app:assembleRelease
```

The repository's manual GitHub Actions workflow also supports building from the split source archive. Release signing requires the appropriate signing configuration; private signing keys and service credentials are not included in the README package. The source archive contains the full upstream license, build files and available implementation reports.

## ⚑ Work in progress

Prism Glass is a personal hobby project developed through AI-assisted coding and experimentation. It is not intended to be a commercial product or a replacement for the original Prism project.

Development happens in my spare time, at my own pace. There is **no fixed release schedule, guaranteed maintenance, support commitment or promise of future updates**.

Some features may be incomplete, experimental or subject to change. In particular, the Build 4 source introduces rendering and appearance changes, but physical-device verification of the glass effects and other UI behavior remains pending. The source previews should not be treated as proof that rendering issues have been resolved.

Feedback and bug reports are welcome, but a fix or immediate response is not guaranteed.

## ♡ Credits

| Project / contributor | Contribution |
| :--- | :--- |
| [Yigder / Prism](https://github.com/Yigder/Prism) and its contributors | Original application, core functionality and upstream development. |
| [Jared Alasa-as](https://github.com/jared-dot) | Prism Glass fork, visual direction and UI experimentation. |
| [ChatGPT](https://chatgpt.com/) | AI-assisted design and coding. |
| [Haze](https://github.com/chrisbanes/haze) | Backdrop blur and glass rendering infrastructure. |
| Apple Music | Visual inspiration only. |

Full credit for the original application and inherited functionality belongs to the upstream developers and contributors. Please consider supporting the [original Prism project](https://github.com/Yigder/Prism).

## § License & disclaimer

Prism Glass is a derivative of Prism, distributed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)**, retaining applicable upstream copyright and license notices. See [LICENSE](LICENSE) and the [upstream license](https://github.com/Yigder/Prism/blob/main/LICENSE).

Prism Glass is an independent, unofficial project. It is not affiliated with, endorsed by or sponsored by Apple, Google, YouTube, Spotify or any other third-party service. Apple Music is a design reference only; Prism Glass is not an Apple Music client and does not provide access to Apple Music's subscription catalog.

Third-party trademarks, music, artwork, lyrics and other copyrighted materials remain the property of their respective rights holders. The software license does not grant rights to third-party media or trademarks. Users are responsible for complying with applicable laws and service terms.

---

<div align="center">

**Prism Glass**

*Built on Prism. Reimagined through glass.*

A personal project by [Jared Alasa-as](https://github.com/jared-dot).

</div>
