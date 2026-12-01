# AeroFiles

**AeroFiles** is a modern, high-performance Android file manager built with **Kotlin** and **Jetpack Compose**, designed around **Material You (Material 3 Expressive)** aesthetics, fluid 120Hz animations, and comprehensive built-in media and Office document viewers.

---

## ✨ Key Features

### ⚡ Speed & Architecture
* **Instant Cache-First Cold Starts:** Renders storage analytics, category breakdowns, and recent files immediately on launch using local persistence while syncing `StatFs` and `MediaStore` updates asynchronously in the background.
* **120Hz Smooth UI:** Engineered with `@Immutable` state models, phase-deferred `graphicsLayer` spring physics, and zero main-thread disk I/O for jitter-free scrolling across massive directories.
* **Smart Storage Analyzer & Category Browser:** One-tap access to Images, Videos, Audio, Documents, APKs, Archives, and Downloads with live storage volume metrics.

### 📄 Built-In Office & Document Suite
Open documents directly inside AeroFiles without needing external viewer apps:
* **Word (`.docx`, `.doc`):** Full-layout document rendering with preserved tables, headings, lists, formatting, and embedded images.
* **PowerPoint (`.pptx`, `.ppt`):** Interactive slide deck viewer with `16:9` / `4:3` slide stage, pinch-to-zoom, slide navigation, and speaker notes.
* **Excel & Spreadsheets (`.xlsx`, `.xls`, `.csv`):** Multi-sheet workbook viewer with interactive sheet tabs and horizontal/vertical scrolling.
* **PDF & Markdown (`.pdf`, `.md`):** Hardware-accelerated native `PdfRenderer` with pinch-to-zoom alongside formatted Markdown rendering.

### 🎬 VLC-Style Media Player
* **Gesture-Driven Playback:** Vertical swipe controls for screen brightness (left) and media volume (right), horizontal swipe scrubbing with live timestamp previews, double-tap `±10s` seek, and long-press `2.0x` speed boost.
* **Full Playback Controls:** Variable playback speeds (`0.5x`–`2.0x`), aspect ratio / crop modes (`Best Fit`, `Fill`, `Stretch`, `16:9`, `4:3`), audio/subtitle track selection, screen lock, Picture-in-Picture (PiP), and background audio playback.

---

## 🛠️ Tech Stack

* **Language & UI:** Kotlin, Jetpack Compose, Material 3 Expressive
* **Architecture:** MVVM, StateFlow, Coroutines (`Dispatchers.IO` / `Dispatchers.Default`), Room & DataStore
* **Media Engine:** AndroidX Media3 (`ExoPlayer`)
* **Document Rendering:** Sandboxed `WebViewAssetLoader` + offline JS layout engines (`docx-preview`, `SheetJS`, `PPTXjs`), Apache POI Scratchpad (legacy binary Office support), Android `PdfRenderer`
* **Image Loading:** Coil 3 with bounded memory/disk caching

---

## 📥 Installation

1. Go to the [**Releases**](https://github.com/abhinaykuma/aerofiles/releases) section of this repository.
2. Download the latest `AeroFiles.apk` under **Assets**.
3. Open the downloaded `.apk` on your Android device and allow installation from your browser or file manager if prompted.

---

## 🔧 Building from Source

```bash
git clone [https://github.com/abhinaykuma/aerofiles.git](https://github.com/abhinaykuma/aerofiles.git)
