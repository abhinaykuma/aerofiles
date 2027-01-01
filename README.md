<div align="center">

<img src="fastlane/metadata/android/en-US/images/icon.png" width="88" alt="AeroFiles app icon">

# AeroFiles

**An open-source file manager for Android that can also get your paperwork done.**

Find a document, resize a photo for a form, or send a PDF to your laptop. All from the same app.

[![Download Full APK](https://img.shields.io/badge/Download-Full_APK-AD1645?style=for-the-badge&logo=android&logoColor=white)](https://github.com/abhinaykuma/aerofiles/releases/download/v3.3/aerofiles.v3.3.apk)
[![Download FOSS APK](https://img.shields.io/badge/Download-FOSS_APK-08665C?style=for-the-badge&logo=android&logoColor=white)](https://github.com/abhinaykuma/aerofiles/releases/download/v3.1/foss-aerofiles.v3.1.apk)
[![Star AeroFiles on GitHub](https://img.shields.io/github/stars/abhinaykuma/aerofiles?style=for-the-badge&label=Star%20AeroFiles&logo=github&color=F6C453)](https://github.com/abhinaykuma/aerofiles#top)

Android 8.0+ · [What's new in 3.3](https://github.com/abhinaykuma/aerofiles/releases/tag/v3.3) · [Choose an edition](#install-aerofiles) · [MIT license](LICENSE)

</div>

## Featured on YouTube

[TechReviewBD](https://www.youtube.com/@TechReviewBD) featured AeroFiles in [**7 Open-Source Android Apps You NEED to Try in 2026! 🔥 (Zero Ads!)**](https://youtu.be/71Nt24PYKdQ).

Thanks for sharing AeroFiles! If you found us through the video, [choose your edition](#install-aerofiles) and follow the quick tour below.

## A quick tour

<table>
<tr>
<td width="33%"><img src="docs/screenshots/01_overview.png" alt="Overview showing available space, the Vault, and file categories"></td>
<td width="33%"><img src="docs/screenshots/02_files_browser.png" alt="Files showing the tab bar above Download and Documents"></td>
<td width="33%"><img src="docs/screenshots/03_tools_pdf_docs.png" alt="Tools showing Image to PDF and document conversion options"></td>
</tr>
<tr>
<td><b>Overview</b><br>Jump straight to your PDFs, images or private Vault.</td>
<td><b>Files</b><br>Keep Downloads and Documents open in separate tabs.</td>
<td><b>Tools</b><br>Turn photos into a PDF or pull text out of a document.</td>
</tr>
</table>

### “The upload limit is 200 KB. My photo is 4 MB.”

1. Open **Tools → Image Edit Studio → Target KB Pictures** and choose the photo.
2. Enter **200** in **Exact target size (KB)** and run the compressor.
3. Check the saved image for readability and file size before uploading it.

[See the image tools](docs/screenshots/04_tools_image_studio.png) · If the form asks for pixels instead, choose **Dimension Resizer**.

### “I have three photos of a receipt and need one PDF.”

Open **Tools → Image to PDF**, select the photos in page order and create the PDF. Open it to check the pages. Both editions can do this. If you want to search the text later, use the **Full** edition’s OCR scanner when you capture the receipt.

### “I need that PDF on my laptop.”

On a trusted Wi-Fi network, open **Settings → Wi-Fi PC Transfer**. Turn on **Require password**, set a session password, then tap **Start Wi-Fi Transfer Server**. Open the address shown on your phone in your laptop’s browser. Sign in as `aero` with that password. Download the PDF, then tap **Stop Server** on your phone.

> Use a temporary password. The transfer uses HTTP, which sends both files and credentials without encryption.

[See the network settings](docs/screenshots/08_settings_network_security.jpg) · For shared folders, AeroFiles also supports SMB, FTP and WebDAV.

## What changed in 3.3

- **Pick up where you left off.** Open a category, scroll down and go back. The view closes toward the tile you tapped, and reopening the category restores your place.
- **Less repeated work in large folders.** AeroFiles reuses thumbnail requests across views and avoids rebuilding the same file lists while you browse.
- **A smaller GitHub download.** The Full APK now strips unused code and resources and includes Android startup profiles for frequently used screens.

## What changed in 3.2

- **Two-tab bottom navigation.** **Overview** and **Tools** are now the two primary navigation tabs, keeping **Files** one tap away under Storage Volumes and Categories.
- **Circular category reveal.** Tapping a category tile on Overview expands smoothly into the category list from the tile center without a horizontal page slide, alongside swipe navigation, animated folder tabs, and pull-to-refresh.
- **Theme transitions and startup improvements.** Light and dark themes animate cleanly across the screen, while the Full edition trims cold-start background work and improves search and thumbnail responsiveness.
- **Hold-to-delete Bin safeguard.** Emptying the Bin now uses a 3-second continuous hold so accidental taps cannot permanently shred files.

## What changed in 3.1

- **Move files between folders.** Turn on dual pane in Files. Tap either folder name to pick a location, long-press a file, choose Copy or Move, then tap Paste in the other pane.
- **Find your exports.** In Tools, tap Change to set the folder for new files. AeroFiles remembers your choice and lists completed exports in Recent Files. The default is `Documents/AeroFiles`.
- **Pick up a video where you stopped.** AeroFiles remembers your playback position and caches thumbnails for repeat visits.
- **Connect when you choose.** Android 17 asks for nearby device access when you start Wi-Fi transfer or connect to a network share. You can decline and keep working with local files. Wi-Fi transfer uses HTTP and plain FTP is unencrypted. Use a trusted network.
- **Support AeroFiles** is optional. All features remain free.

## What changed in 3.0

- **Edit a private PDF in place.** Open it in the Vault, choose **Edit PDF** and save. AeroFiles encrypts the changes back into the Vault. External opening and sharing stay disabled there.
- **Keep both uploads.** When a Wi-Fi upload has the same name as an existing file, AeroFiles keeps both copies.
- **Get a clearer warning before a Vault reset.** If Android loses access to the key, AeroFiles asks before resetting the Vault.

<details>
<summary><b>More features and screenshots</b></summary>

| If you want to… | Try… |
| --- | --- |
| Organize a messy folder | Open a destination with **+ Tab**, cut or copy files in the first tab, then paste in the second. |
| Find a file you forgot the name of | Search inside supported PDFs, documents and code files. |
| Read on the go | Open Word, Excel, PowerPoint, EPUB and CSV files, or play music and video. |
| Clean up storage | Review duplicates and large files before deciding what to delete. |
| Automate repetitive work | Create a rule in **Settings → Automation** and review its execution history. |
| Make the layout yours | Adjust density, accent color, animation feel and grid columns. |

<img src="docs/screenshots/05_settings_automation_appearance.jpg" width="30%" alt="Automation and appearance settings"> <img src="docs/screenshots/06_settings_customization.jpg" width="30%" alt="Color, density and animation choices"> <img src="docs/screenshots/07_settings_cleaners.png" width="30%" alt="File visibility and duplicate cleanup">

</details>

## Install AeroFiles

Choose one signed APK for Android 8.0 or later. Open the downloaded file on your phone and follow Android’s installation prompts.

| Edition | Which one should I get? |
| --- | --- |
| [**Full · v3.3**](https://github.com/abhinaykuma/aerofiles/releases/download/v3.3/aerofiles.v3.3.apk) | Includes Google ML Kit document scanning, OCR and in-app GitHub update checks. |
| [**FOSS · v3.1**](https://github.com/abhinaykuma/aerofiles/releases/download/v3.1/foss-aerofiles.v3.1.apk) | Skips Google ML Kit and the built-in updater. You still get Image to PDF, the Vault and Wi-Fi transfer. |

Already using a signed GitHub Full build? Install v3.3 over your current version. The FOSS edition remains at v3.1. **Keep the app installed if you have files in the Vault.** Uninstalling or clearing app data can destroy the keys needed to read them.

[All releases and checksums](https://github.com/abhinaykuma/aerofiles/releases) · [Track releases with Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/abhinaykuma/aerofiles)

## Privacy & security

File browsing, image editing and PDF conversion work locally. AeroFiles has no ads or analytics. Network features include Wi-Fi transfers, remote folders and release checks in the Full edition.

The Vault uses Google Tink streaming encryption and Android Keystore. Keep a separate backup of anything you cannot replace. [Read the security notes](SECURITY.md).

## Build from source

AeroFiles uses Kotlin, Jetpack Compose and Material 3. For this branch, install Android SDK Platform 37.2 and JDK 21. The Gradle wrapper downloads the pinned Gradle version.

```sh
git clone https://github.com/abhinaykuma/aerofiles.git
cd aerofiles
./gradlew assembleFossDebug assembleFullDebug
./gradlew testFossDebugUnitTest testFullDebugUnitTest lintFullDebug lintFossDebug
python scripts/verify_apk_dependencies.py app/build/outputs/apk/full/debug/app-full-debug.apk app/build/outputs/apk/foss/debug/app-foss-debug.apk
```

The Python check reads the compiled APKs to verify that required FTP, PDF and Office classes are present and the unused permissive TLS helpers are absent.

On Windows, replace `./gradlew` with `.\gradlew.bat`. Release builds use the debug signing configuration when `keystore.properties` is absent. A locally signed build cannot update the official APK.

## Help shape the next release

What still makes you switch to another app? [Tell me about it](https://github.com/abhinaykuma/aerofiles/issues/new). For bugs, please include your Android version, your edition and the steps that led to the problem. Leave private files and passwords out of screenshots.

If AeroFiles saved you a few steps, click **Star** at the top of this repository. It helps other Android users find the project.

[![Go to the GitHub Star button](https://img.shields.io/badge/Star_AeroFiles_on_GitHub-F6C453?style=for-the-badge&logo=github&logoColor=181717)](https://github.com/abhinaykuma/aerofiles#top)
