# AeroFiles Privacy Policy

**Effective Date:** December 24, 2026  
**Developer:** Abhinay Kumar  
**Editions Covered:** Google Play (`com.abhinay.aerofiles`), GitHub Full (`com.expressive.files`), and FOSS (`com.expressive.files`)

AeroFiles is an offline-first Android file manager built with privacy in mind. AeroFiles contains **no advertising SDKs, no third-party ad tracking, no behavioral analytics profiles, and no developer-operated telemetry servers**.

---

## 1. Local Storage Access & File Operations

- **Shared Storage (`MANAGE_EXTERNAL_STORAGE` / Legacy Storage Permissions on Android 8–10):** Used solely to browse folders and perform user-initiated file operations (copy, move, rename, archive extraction/creation, document conversion, image editing, duplicate detection, and Bin recovery) directly on your device.
- **On-Device Processing:** File browsing, PDF viewing/merging/splitting/password editing, Office document parsing, image resizing/conversion/EXIF stripping, audio/video playback, and automation rules run locally on your device.
- **User-Initiated Exports & Tool Outputs:** Edited or converted files are saved to the folder you select (or your configured output directory) and indexed via Android `MediaScannerConnection` so you can find them in **Recent Files**.

---

## 2. Local Preferences, History, Bin & Caching

- **Local Preferences & Bookmarks:** Theme, layout, bookmarks, color tags, saved folder tabs, search index caches, and opt-in automation execution logs stay strictly inside sandboxed app-private storage (`DataStore` / `SharedPreferences`) and are never transmitted off your device.
- **Video Playback Positions:** To resume playback where you left off, AeroFiles stores up to 100 playback timestamps under hashed identifiers (`videoBookmarkKey`). Finishing a video clears its saved checkpoint.
- **Thumbnails & Temporary Viewer Cache:** Image, PDF, and video thumbnails are cached locally inside app-private cache storage (`cacheDir`) with strict size limits. Temporary staging files created when opening external `content://` URIs are pruned automatically.
- **Managed Bin & Cleaners:** Cleaning chat media or moving files to the Bin moves selected items into `.trash` and stores local restoration paths until you restore them or empty the Bin permanently.

---

## 3. Encrypted Private Vault

- **Cryptographic Protection:** Files placed in the Private Vault are encrypted on-device using Google Tink (`AES256_GCM_HKDF_1MB` `StreamingAead`) with AEAD-protected metadata sidecars (`vault_meta`) and keys anchored in **Android Keystore**. Vault PIN/password/pattern hashes are protected using `PBKDF2WithHmacSHA256` with random per-credential salts and persistent brute-force cooldowns.
- **Biometric Unlock:** Fingerprint or Face Unlock prompts are handled locally by Android `BiometricPrompt`. AeroFiles never sees or stores raw biometric templates.
- **Preview Safety:** Text and image previews inside the Vault are stream-decrypted into bounded RAM (`15 MB` limit for text; sampled decoding for images) without creating plaintext files in cache. Seekable document/video previews use temporary cache files inside `cacheDir/vault_preview` that are wiped when closing the viewer, locking the Vault, leaving the app, or launching the app. External sharing and external app opening are blocked inside the Vault.
- **Edition Isolation & Permanence:** The Google Play edition (`com.abhinay.aerofiles`) and GitHub/FOSS editions (`com.expressive.files`) store app-private Vault files, secrets, and Keystore keys separately. Auto-backup is disabled (`android:allowBackup="false"`). Resetting the Vault, losing device Keystore keys, clearing app data, or uninstalling an edition permanently removes access to its Vault files—keep separate backups of critical files.

---

## 4. Network Features, Wi-Fi PC Transfer & Transport Security

- **Wi-Fi PC Transfer:** When you explicitly start the Wi-Fi PC Transfer server, AeroFiles serves files over your local Wi-Fi network via **plain HTTP** (`http://...`). HTTP **does not encrypt** files or session credentials in transit. Always enable the session password, use a trusted private network, and stop the server when finished.
- **SMB, FTP & WebDAV Shares:** Connecting to remote shares sends server addresses, credentials, directory listings, and transferred files directly to the server you choose. Saved server credentials are encrypted locally using Tink (`AES256_GCM` anchored in Android Keystore). FTP is unencrypted in transit. The Play edition requires HTTPS for WebDAV. Full and FOSS also allow unencrypted HTTP WebDAV.
- **User-Initiated Sharing:** Sharing or opening files with another app grants temporary read-only URI access only to the specific user-selected file (Vault, metadata, credentials, Bin internals, and crash logs are explicitly blocked).

---

## 5. Document Scanner, OCR & Google ML Kit Disclosures (`Full` and `Google Play` Editions)

- The **Google Play** and **Full** editions include Document Scanning and OCR powered by **Google ML Kit** (`play-services-mlkit-document-scanner` and `play-services-mlkit-text-recognition`).
- **On-Device Image & Text Processing:** Document scans and recognized OCR text are processed on your device and are **not** uploaded to developer servers.
- **ML Kit Operational Telemetry (`DataTransport`):** Per Google's ML Kit Play Data Safety documentation, Google's bundled ML Kit / `com.google.android.datatransport` SDK may automatically send diagnostic and operational telemetry over **HTTPS** (encrypted in transit) to Google, including:
  - App package name and version
  - Device model, OS version, and hardware accelerator metadata
  - Non-identifying per-installation/diagnostic identifiers
  - API latency, image configuration metadata, model initialization/download status, and error codes
- The **FOSS** edition omits Google ML Kit completely (`HAS_GMS_SCANNER = false`).

---

## 6. Edition Updates (`Full` Edition Only)

- In the **Full** GitHub edition (`ENABLE_SELF_UPDATER = true`), update checks contact `https://api.github.com/repos/abhinaykuma/aerofiles/releases/latest` over HTTPS and download verified release APKs when requested. GitHub receives standard HTTP metadata such as your IP address and User-Agent.
- The **Google Play** and **FOSS** editions contain **no** self-updater code and never poll GitHub for app updates. Updates in the Play edition are managed exclusively through Google Play.

---

## 7. App Diagnostics & Crash Logs

- If AeroFiles encounters an unexpected crash, an uncaught-exception handler writes a diagnostic stack trace locally to `cacheDir/last_crash.txt`.
- Crash logs are **never uploaded automatically** to the developer or any third party and remain strictly on your device unless you choose to copy/export them for troubleshooting.

---

## 8. Data Retention, Deletion & Contact

- **Retention & Deletion:** Preferences, Vault data, saved network configs, and caches remain on your device until you delete individual files, shred items from the Bin, reset the Vault, clear app data in Android Settings, or uninstall the app.
- **Privacy & Security Inquiries:** Do **not** share personal files, passwords, or private information in public issue threads. For private security or privacy disclosures, use GitHub Security Advisories (`https://github.com/abhinaykuma/aerofiles/security/advisories/new`) or the private developer contact address published on the Google Play store listing. General bug reports without sensitive personal data may be submitted at `https://github.com/abhinaykuma/aerofiles/issues`.
