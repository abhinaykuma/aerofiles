<div align="center">

# AeroFiles

**A modern, offline-first Material You 3 Expressive file manager for Android — built with Jetpack Compose, spring physics, AES-256 Vault security, built-in OCR scanner, Photo Editor, and native Office & Media viewers.**

[![Latest Release](https://img.shields.io/badge/Release-v2.9-6750A4?style=for-the-badge&logo=github)](https://github.com/abhinaykuma/aerofiles/releases/latest)
[![Download APK](https://img.shields.io/badge/Download-aerofiles.v2.9.apk_(Full)-2E7D32?style=for-the-badge&logo=android)](https://github.com/abhinaykuma/aerofiles/releases/download/v2.9/aerofiles.v2.9.apk)
[![Download FOSS APK](https://img.shields.io/badge/Download-FOSS_APK_(Zero_GMS)-00897B?style=for-the-badge&logo=fdroid)](https://github.com/abhinaykuma/aerofiles/releases/download/v2.9/foss-aerofiles.v2.9.apk)
[![Obtainium](https://img.shields.io/badge/Auto--Update-Obtainium-1E88E5?style=for-the-badge&logo=android)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/abhinaykuma/aerofiles)
[![License: MIT](https://img.shields.io/badge/License-MIT-orange?style=for-the-badge)](LICENSE)

[![Android](https://img.shields.io/badge/Android-8.0_–_17_(API_26%2B)-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/abhinaykuma/aerofiles/releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3_Expressive-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://m3.material.io)
[![Privacy](https://img.shields.io/badge/Privacy-100%25_On--Device_•_Zero_Tracking-00897B?style=flat-square)](#privacy--security)

</div>

---

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01_overview.png" alt="AeroFiles Overview" width="200" /><br /><sub><b>Overview</b></sub></td>
    <td align="center"><img src="docs/screenshots/02_files_browser.png" alt="AeroFiles Files Browser" width="200" /><br /><sub><b>Files &amp; Multi-Tab</b></sub></td>
    <td align="center"><img src="docs/screenshots/03_tools_pdf_docs.png" alt="AeroFiles PDF &amp; Docs Tools" width="200" /><br /><sub><b>PDF &amp; Docs Suite</b></sub></td>
    <td align="center"><img src="docs/screenshots/04_tools_image_studio.png" alt="AeroFiles Image Edit Studio" width="200" /><br /><sub><b>Image Edit Studio</b></sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/05_settings_automation_appearance.jpg" alt="AeroFiles Automation &amp; Appearance Studio" width="200" /><br /><sub><b>Automation &amp; Theme</b></sub></td>
    <td align="center"><img src="docs/screenshots/06_settings_customization.jpg" alt="AeroFiles Appearance Customization" width="200" /><br /><sub><b>Appearance Studio</b></sub></td>
    <td align="center"><img src="docs/screenshots/07_settings_cleaners.png" alt="AeroFiles Storage Cleaners" width="200" /><br /><sub><b>Storage Cleaners</b></sub></td>
    <td align="center"><img src="docs/screenshots/08_settings_network_security.jpg" alt="AeroFiles Network Sharing &amp; Vault Security" width="200" /><br /><sub><b>Sharing &amp; Vault Security</b></sub></td>
  </tr>
</table>

---

## Key Features

### Speed, Gestures & Material 3 Expressive UI
- **Cache-First Cold Start:** Renders storage volumes, category counts, and recent files immediately from local persistence while syncing `StatFs` and `MediaStore` asynchronously.
- **Reactive Animation Engine (`ui/reactive/`):** Gesture- & velocity-driven 120Hz GPU `graphicsLayer` physics, scroll-velocity card tilt, 1:1 scroll-linked search bar collapse, swipe-to-Vault/Bin file rows, audio-reactive playback waveforms, and speed-reactive liquid transfer bars.
- **Numbered Multi-Tab Workflow (`0, 1, 2...`):** Open multiple numbered tabs to copy/cut in one tab and paste in another.
- **Customizable Overview:** Reorder Overview sections (`Space Analyzer`, `Storage Volumes`, `Categories`, `Recent Files`) and drag-reorder categories with long-press gestures.
- **Ultra-Fast Universal Deep Search:** MediaStore SQL fast-path + prefix ranking + `60ms` debounce + parallel content indexing (searches inside PDFs, documents, and code).
- **Android 10–17 Stability & OOM Hardening:** Crash-safe atomic file writes, temp-file PDF streaming (OOM prevention), isolated Vault/Network Keystore aliases, and hardened foreground transfer services.

### Built-in Office, PDF, OCR & Photo Editor
- **Unified PDF & Docs Suite:** Convert to/from PDF (`Image / Word / Excel / PPT / TXT / HTML → PDF` and `PDF → Word / PPT / Excel / TXT`), compress documents toward target sizes, and access the **Security & Organize** suite (Lock, Unlock, Edit/Annotate, Split, Merge, and Print PDF) locally.
- **Document Scanner with Built-in OCR:** Capture multi-page scans with on-device ML Kit OCR, embed an invisible searchable text layer directly into the saved PDF, and export `.txt` text.
- **Image Edit Studio (Categorized Grid):** Separate quick-launch cards in Tools for **Target KB Pictures**, **Dimension Resizer**, **Format Converter** (`JPG`, `JPEG`, `PNG`, `WEBP`, `BMP`, `ICO`), and **Pixel Compressor**, plus full photo editing (`-90°/+90°` rotation, flip, crops, Brightness/Contrast/Saturation sliders, filters, watermarks).
- **Native Viewers:** Built-in PDF viewer & ink annotator, Word (`.docx`, `.doc` with tracked-change handling), PowerPoint (`.pptx`, `.ppt` with speaker notes & filmstrip), Excel/CSV spreadsheets (live formula evaluation & multi-sheet switching), EPUB, syntax-highlighted code/text, fonts (`.ttf`, `.otf`), and archive browser (`.zip`, `.tar`, `.7z`).

### Private Vault & Security
- **Google Tink `StreamingAead` (`AES256_GCM_HKDF_1MB`) Vault:** Stream-encrypts arbitrarily large Vault files and AEAD-encrypted metadata with Android Keystore key wrapping, zero-disk in-memory image/text previews, and PBKDF2-HMAC-SHA256 (`100,000` iterations) lock verification (see [SECURITY.md](SECURITY.md)).
- **Auto-Lock Protection:** Automatically locks when you navigate out of the Vault, with lock type editable anytime from Vault or Tools.
- **Managed Recycle Bin:** Safely delete files to the local Bin with 1-tap restore/recovery or permanent shredding.

### Integrated Audio & Video Experience
- **Integrated Music Player:** Smooth spring expand/collapse animations, swipe-down collapse, waveform visualizer, queue management, and automatic `.lrc` device scan / manual `.lrc` lyrics import in sync with playback.
- **Gesture-Driven Video Player:** Swipe left for brightness, right for volume, horizontal scrub preview, double-tap `±10s`, long-press `2.0x` speed boost, audio/subtitle tracks, lock mode, and Picture-in-Picture (PiP).

### Conversational AI Automation & Utilities
- **On-Device AI Automation Chatbox:** Zero rules pre-populated by default—opening Automation launches an offline conversational assistant that asks one clear question at a time to build custom `ON_FILE_CREATED`, daily, or Wi-Fi + charging rules, complete with **Execution History + Undo**.
- **Organized Settings & Appearance Studio:** All power utilities live cleanly in Settings (`Automation`, `APK Inspector`, `Compress Docs`, Wi-Fi PC Transfer, SMB/FTP/WebDAV client, ultra-fast parallel SHA-256 Duplicate Finder, WhatsApp & Telegram cleaner) alongside an expanded Appearance & UI Studio (Theme Presets, AMOLED Black, Dynamic Colors, UI Density, Spring Motion Feel, Grid Columns, Nav Labels, File Extensions, Hidden Files, and built-in GitHub auto-update checker).

---

## Privacy & Security
- **100% On-Device Processing:** All file indexing, OCR, PDF password protection, image editing, AES-256 encryption, and automation run locally on your phone.
- **Zero Tracking:** No analytics, no ads, and no telemetry. Network access is used solely when you check for GitHub releases or connect to your own LAN/SMB/FTP/WebDAV servers.

---

## Installation

1. Download the latest signed APK: [**aerofiles.v2.9.apk (Full)**](https://github.com/abhinaykuma/aerofiles/releases/download/v2.9/aerofiles.v2.9.apk) or [**foss-aerofiles.v2.9.apk (Zero-GMS FOSS)**](https://github.com/abhinaykuma/aerofiles/releases/download/v2.9/foss-aerofiles.v2.9.apk) *(or browse all [**Releases**](https://github.com/abhinaykuma/aerofiles/releases))*.
2. Install the APK on your Android device (Android 8.0+ / optimized for Android 10–17).
3. **In-App Updates & Obtainium:** AeroFiles automatically checks GitHub Releases for newer versions and lets you update directly inside the app—or track releases via [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/abhinaykuma/aerofiles).

---

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material 3 Expressive (`minSdk 26`, `targetSdk 35`)
- **Architecture:** MVVM, `StateFlow`, Kotlin Coroutines, Preferences DataStore, WorkManager
- **Media:** AndroidX Media3 (`ExoPlayer` & `MediaSessionService`)
- **Documents & OCR:** PDFBox Android, Apache POI, ML Kit Document Scanner & Text Recognition (`play-services-mlkit-text-recognition`), Android `PdfRenderer`
- **Networking & Security:** NanoHTTPD (Wi-Fi PC Transfer), SMBJ, Apache Commons Net (FTP), Sardine (WebDAV), Google Tink (`tink-android` AEAD & `StreamingAead`) anchored to Android Keystore, DataStore, & Biometric (`SECURITY.md`)

---

## Building from Source

```bash
git clone https://github.com/abhinaykuma/aerofiles.git
cd aerofiles
./gradlew assembleRelease
```

*(Release signing reads optional `keystore.properties`; without it, Gradle uses your debug signing config.)*

---

## License

This project is licensed under the **MIT License** — see the [LICENSE](LICENSE) file for details.
