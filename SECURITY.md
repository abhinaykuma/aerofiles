# Security Policy & Architecture

AeroFiles is designed as a privacy-first, on-device Android file manager. This document explains our cryptographic architecture, data protection guarantees, threat model, permissions rationale, and vulnerability reporting process.

---

## 1. Cryptographic Architecture

AeroFiles uses **Google Tink (`com.google.crypto.tink:tink-android:1.24.0`)** anchored to **Android Keystore (`android-keystore://`)** with strictly isolated key aliases and preference namespaces so compromise or reset of one domain does not invalidate another:

| Domain | Storage / Format | Tink Primitive / Algorithm | Android Keystore Master Key Alias |
| :--- | :--- | :--- | :--- |
| **Private Vault Files (`v2`)** | App-private `filesDir/vault/*.aes` (`AERO_V2\0` header + chunked stream) | `StreamingAead` — `AES256_GCM_HKDF_1MB` bound with Vault item filename as AAD | `aerofiles_vault_streaming_mk_v2` |
| **Vault Sidecar Metadata (`v2`)** | App-private `filesDir/vault_meta/*.meta` (`AERO_M2\0` header) | `Aead` — `AES256_GCM` bound with metadata filename as AAD | `aerofiles_vault_secrets_mk_v2` |
| **Vault PIN / Password / Pattern Secrets** | Tink-encrypted DataStore `vault_secrets_v2.tink` | `Aead` — `AES256_GCM` (`TinkEncryptedSerializer`) + `PBKDF2WithHmacSHA256` (`100,000` iterations, 16-byte random salt, constant-time `MessageDigest.isEqual`) | `aerofiles_vault_secrets_mk_v2` |
| **SMB / FTP / WebDAV Credentials** | Tink-encrypted DataStore `network_secrets_v2.tink` | `Aead` — `AES256_GCM` (`TinkEncryptedSerializer` with domain AAD) | `aerofiles_network_secrets_mk_v2` |

### Backup Exclusion & Key Separation
- `android:allowBackup="false"` is enforced in [AndroidManifest.xml](app/src/main/AndroidManifest.xml) so encrypted Tink keysets, Keystore-wrapped payloads, and app-private Vault files are not exported to external cloud backups where hardware-bound Keystore keys cannot follow.
- Legacy `androidx.security:security-crypto` (`EncryptedSharedPreferences` / `EncryptedFile` `AES256_GCM_HKDF_4KB`) code is isolated inside `LegacyCredentialReader` solely for one-time, verified lazy migration from v2.6–v2.8 installs without locking users out of existing data.

### Streaming & Preview Temp Hygiene
- **Flat Memory Encryption:** Tink `StreamingAead` (`AES256_GCM_HKDF_1MB`) encrypts and decrypts arbitrarily large Vault videos and archives in bounded buffers without loading full files into RAM or invoking whole-buffer `Cipher.doFinal()`.
- **Zero-Disk In-Memory Previews:** Vault text/code files and Vault images decoded for the built-in viewer are stream-decrypted directly in RAM without creating plaintext temp files in `cacheDir`.
- **Seekable Media Previews:** Seek-dependent viewers (PDF, video player, Office documents, archives) decrypt on demand to `cacheDir/vault_preview` and are wiped on viewer close, Vault lock, activity/app background (`ON_STOP`), `ViewModel.onCleared()`, and next app startup (`AeroFilesApplication.onCreate()`).

---

## 2. Threat Model & Non-Goals

### What AeroFiles Protects Against
- **Casual physical access:** Locking the Private Vault requires biometric authentication (`BiometricPrompt`) and/or your Vault PIN/password/pattern (`PBKDF2WithHmacSHA256`).
- **Other unprivileged Android apps:** Encrypted files, metadata, network passwords, and Tink keysets live in sandboxed app-private storage (`filesDir` / `datastore`), protected by Linux UID isolation and Android Keystore hardware-backed keys.
- **Offline storage / ADB non-root extraction:** Vault files, metadata, Vault credential digests, and network passwords remain ciphertext (`AES-256-GCM`) even if raw files are copied off flash storage, provided the Android Keystore key remains protected.
- **Ciphertext tampering & file swapping:** `StreamingAead` and `Aead` bind filenames/store identifiers via Associated Authenticated Data (AAD); modified headers, truncated streams, or swapped Vault files fail tag verification immediately before returning plaintext.

### Explicit Non-Goals (Out of Scope)
- **Rooted devices / compromised OS or Keystore:** Root privileges or an attacker who can attach a debugger (`ptrace`), inspect live memory while the Vault is unlocked, or call Android Keystore APIs as the AeroFiles UID can access decrypted data.
- **Device factory reset, app uninstall, or Keystore loss:** Hardware-bound keys cannot be recovered after uninstallation or Keystore erasure. When keystore corruption (`AEADBadTagException`, `KeyPermanentlyInvalidatedException`, `UnrecoverableKeyException`) occurs (e.g., after partial OS/device restore), AeroFiles safely resets unreadable keystore entries instead of crashing, which renders previously encrypted Vault items unrecoverable.
- **Third-party viewer leakage:** Explicitly restoring a file out of the Vault or opening an unlocked file in an external app transfers plaintext outside AeroFiles' control.

---

## 3. Zero-Telemetry & Permissions Rationale

AeroFiles contains **zero analytics SDKs, zero ad networks, and zero behavioral telemetry**.
Both **Full** and **FOSS** flavors (`zero GMS` in FOSS) declare only permissions required for core functionality:

- **`MANAGE_EXTERNAL_STORAGE` (and legacy `READ/WRITE_EXTERNAL_STORAGE` / `READ_MEDIA_*`):** Core file manager functionality—browsing folders, batch file operations, archive extraction, duplicate scanning, document conversion, and Recycle Bin management across shared storage.
- **No Shizuku / Root / `Android/data` Bypass:** AeroFiles intentionally does **not** include Shizuku or `Android/data` privilege-escalation bridges; all storage operations use standard Android storage permissions and frameworks.
- **`INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE`:** Used strictly for user-initiated LAN SMB/FTP/WebDAV client connections, the local opt-in Wi-Fi HTTP transfer server, and (in `full` builds only, disabled in `foss`) checking GitHub Releases (`abhinaykuma/aerofiles`) for signed APK updates.
- **`USE_BIOMETRIC`:** Protects unlocking the AES-256 Private Vault via `BiometricPrompt`.
- **`REQUEST_INSTALL_PACKAGES` & `QUERY_ALL_PACKAGES`:** Powers the APK Inspector / App Extractor tool and verifies downloaded GitHub release APKs (size + SHA-256 + signing certificate check in `ApkVerifier`).
- **`FOREGROUND_SERVICE` (`dataSync`, `mediaPlayback`) & `POST_NOTIFICATIONS`:** Keeps long-running file transfers/conversions alive reliably and displays audio playback or opt-in automation status notifications.

---

## 4. Reporting a Vulnerability

Please **do not** disclose unpatched security vulnerabilities in public GitHub issues or pull requests.

1. Open a private report via **GitHub Security Advisories**:
   `https://github.com/abhinaykuma/aerofiles/security/advisories/new`
2. Include the AeroFiles version + flavor (`Full` or `FOSS`), Android OS version, reproduction steps, and affected component(s).
3. We aim to acknowledge reports within **72 hours** and coordinate a fix before public disclosure.
