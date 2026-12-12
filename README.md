<div align="center">

<img src="fastlane/metadata/android/en-US/images/icon.png" alt="PlayTube Icon" width="112" />

# PlayTube

**A fast, private, and feature-rich YouTube client for Android.**  
*No ads · No tracking · No data collection*

<p>
  <a href="https://github.com/arslandaim-hub/PlayTube/releases/latest">
    <img src="https://img.shields.io/github/v/release/arslandaim-hub/PlayTube?style=flat-square&color=10b981" alt="Latest Release" />
  </a>
  <a href="https://github.com/arslandaim-hub/PlayTube/releases">
    <img src="https://img.shields.io/github/downloads/arslandaim-hub/PlayTube/total?style=flat-square&color=3b82f6&logo=github" alt="Total Downloads" />
  </a>
  <a href="https://github.com/arslandaim-hub/PlayTube/stargazers">
    <img src="https://img.shields.io/github/stars/arslandaim-hub/PlayTube?style=flat-square&color=fbbf24" alt="GitHub Stars" />
  </a>
  <a href="https://github.com/arslandaim-hub/PlayTube/network/members">
    <img src="https://img.shields.io/github/forks/arslandaim-hub/PlayTube?style=flat-square&color=fbbf24" alt="GitHub Forks" />
  </a>
  <a href="https://github.com/arslandaim-hub/PlayTube/blob/main/LICENSE">
    <img src="https://img.shields.io/github/license/arslandaim-hub/PlayTube?style=flat-square&color=6366f1" alt="License" />
  </a>
  <img src="https://img.shields.io/badge/Android-API%2024%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android API 24+" />
  <img src="https://img.shields.io/badge/Kotlin-100%25-B125EA?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 100%" />
</p>

<p>
  <a href="#features">Features</a> •
  <a href="#playtube-engine">PlayTube Engine</a> •
  <a href="#screenshots">Screenshots</a> •
  <a href="#technology-stack">Tech Stack</a> •
  <a href="#acknowledgements">Acknowledgements</a> •
  <a href="#license-and-code-usage">License</a> •
  <a href="#support-playtube">Support</a>
</p>

<br />

<p>
  <a href="https://github.com/arslandaim-hub/PlayTube/releases/latest">
    <img src="https://img.shields.io/badge/GET%20IT%20ON-GitHub-181717?style=for-the-badge&logo=github&logoColor=white" height="48" alt="Get it on GitHub" />
  </a>
  &nbsp;
  <a href="https://f-droid.org/packages/com.arslandaim.playtube/">
    <img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" height="48" alt="Get it on F-Droid" />
  </a>
  &nbsp;
  <a href="https://github.com/ImranR98/Obtainium">
    <img src="https://img.shields.io/badge/Updates%20via-Obtainium-4CAF50?style=for-the-badge" height="48" alt="Get Updates via Obtainium" />
  </a>
</p>

<sub>Use <a href="https://github.com/ImranR98/Obtainium"><b>Obtainium</b></a> to receive updates directly from PlayTube's GitHub releases.</sub>

<br /><br />

<img src="fastlane/metadata/android/en-US/images/PlaytubefeatureGraphic.png" alt="PlayTube Feature Graphic" width="100%" />

</div>

---

## Features

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>Playback &amp; Media</h3>
      <ul>
        <li><b>Fluid Glass UI</b> — Smooth, modern Material 3 interface built with Jetpack Compose.</li>
        <li><b>Adaptive DASH Streaming</b> — Automatic quality adjustment with manual resolution controls.</li>
        <li><b>Background Playback</b> — Keep listening with the screen off and full media controls.</li>
        <li><b>Picture-in-Picture</b> — Watch videos in a floating window while using other apps.</li>
        <li><b>SponsorBlock</b> — Segment markers and sponsor skipping right on the player timeline.</li>
        <li><b>Gesture &amp; Orientation Controls</b> — Swipe for volume and brightness, and switch effortlessly between portrait and landscape.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Discovery, Library &amp; Privacy</h3>
      <ul>
        <li><b>Privacy First</b> — Zero ads, zero trackers, and no Google account required.</li>
        <li><b>Incognito Mode</b> — Browse freely without affecting history or recommendations.</li>
        <li><b>Subscriptions &amp; Fast Imports</b> — Follow channels locally and import Google Takeout CSV lists instantly.</li>
        <li><b>Dedicated Shorts Feed</b> — Seamless vertical browsing for short-form videos.</li>
        <li><b>Multi-language Subtitles &amp; Comments</b> — Full subtitle support alongside comments and threaded replies.</li>
        <li><b>High-Quality Downloads</b> — Save supported videos and audio for reliable offline playback.</li>
      </ul>
    </td>
  </tr>
</table>

---

## PlayTube Engine

PlayTube features an **on-device recommendation engine** designed to surface relevant videos without ever sending your data to external servers.

- **Topic & Behavior Driven** — Learns from watch behavior, co-watch patterns, creator affinity, and real topics rather than raw title keywords.
- **Full Topic Control** — Add, browse, or remove topics directly in **Settings → PlayTube Engine** to shape your home feed.
- **Pause or Reset Anytime** — Pause recommendation learning or clear all learned data in a single tap.

---

## Screenshots

<div align="center">

| Home | Player | Search |
| :---: | :---: | :---: |
| <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/homescreen.png" width="230" alt="Home Screen" /> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/playerscreen.png" width="230" alt="Player Screen" /> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/searchscreen.png" width="230" alt="Search Screen" /> |

| Subscriptions | Library | Settings |
| :---: | :---: | :---: |
| <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/subscriptions.png" width="230" alt="Subscriptions Screen" /> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/library.png" width="230" alt="Library Screen" /> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/settings.png" width="230" alt="Settings Screen" /> |

</div>

---

## Technology Stack

| Layer | Technologies | Purpose |
| :--- | :--- | :--- |
| **Architecture** | MVVM, Clean Architecture, Repository Pattern | Modular separation across Domain, Data, and UI |
| **Reactive & Async** | Kotlin Coroutines, StateFlow | Structured concurrency and reactive state |
| **UI** | Jetpack Compose, Material Design 3, Compose Animations | Declarative UI, dynamic theming, fluid motion |
| **Storage** | Room Database, Jetpack DataStore | Local library persistence and app preferences |
| **Media & Network** | AndroidX Media3, NewPipeExtractor, Coil 3, OkHttp | Playback, stream extraction, image caching, networking |
| **Background & DI** | Hilt (Dagger), WorkManager | Dependency injection and reliable background downloads |
| **Build System** | KSP, Gradle Version Catalogs | Fast code generation and centralized dependencies |

---

## Acknowledgements

PlayTube would not have been possible without the incredible work of the open-source community. Special thanks to:

- **NewPipe**
- **NewPipe Extractor**
- **LibreTube**
- **PipePipe**
- **Flow**

---

## Important Notice

> [!WARNING]
> Publishing this application on the Google Play Store may violate Google's policies and/or the platform's terms of service. Always review the applicable policies and terms before distributing the application.

---

## License and Code Usage

PlayTube is licensed under the **GNU General Public License v3.0 (GPL-3.0)**.

<details>
<summary><b>Summary of permissions and redistribution requirements</b></summary>

<br />

**You are free to:**
- Use the source code
- Study how the application works
- Modify the source code
- Fork the project
- Redistribute copies of the project

**If you modify or redistribute PlayTube, you must comply with GPL-3.0, including:**
- Keeping GPL-covered code under the GPL-3.0 license
- Providing the corresponding source code when required by the license
- Preserving applicable copyright and license notices
- Making GPL-covered source code available to recipients under GPL-3.0
- Clearly documenting significant changes made to the original code

</details>

For the complete license terms, see the [LICENSE](LICENSE) file.

---

## Support PlayTube

<div align="center">

If you enjoy using PlayTube and want to support ongoing development, maintenance, bug fixes, and new features, consider becoming a patron.

<br />

<a href="https://patreon.com/ArslanDaim77">
  <img src="https://img.shields.io/badge/Become%20a%20Patron-Patreon-FF424D?style=for-the-badge&logo=patreon&logoColor=white" height="44" alt="Become a Patron" />
</a>

<br /><br />

### Enjoying PlayTube? Give the project a star!

It helps more people discover the app and supports its continued development.

</div>
