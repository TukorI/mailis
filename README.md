# Mailis ✉️🔒

> **100% Open Source, privacy-focused, minimalist email client for Android — real TLS IMAP & SMTP, Microsoft OAuth2 (PKCE), sandboxed HTML rendering, local AES-256-GCM encryption, and zero tracking.**

[![F-Droid Ready](https://img.shields.io/badge/F-Droid-ready-blue.svg)](FDROID_PREPARATION.md)
[![IzzyOnDroid](https://img.shields.io/badge/IzzyOnDroid-compatible-green.svg)](FDROID_PREPARATION.md)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Kotlin Compose](https://img.shields.io/badge/Jetpack-Compose-orange.svg)](https://developer.android.com/jetpack/compose)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-tukori-FFDD00?logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/tukori)

---

## 📸 Screenshots

| Posteingang (Dark Mode) | HTML-Ansicht & Bildschutz | E-Mail verfassen | Konto- & Profilwechsel |
| :---: | :---: | :---: | :---: |
| ![Inbox](fastlane/metadata/android/de-DE/images/phoneScreenshots/1.png) | ![Detail](fastlane/metadata/android/de-DE/images/phoneScreenshots/2.png) | ![Compose](fastlane/metadata/android/de-DE/images/phoneScreenshots/3.png) | ![Accounts](fastlane/metadata/android/de-DE/images/phoneScreenshots/4.png) |

---

## ✨ Features

Mailis combines a clean, minimalist interface with strict local-first privacy on Android — **without Firebase, without Google Play Services, without ads, and without tracking**.

1. **Real TLS IMAP & SMTP Engine:** Direct TLS (993/465) and STARTTLS (587) connections with strict SNI, TLS certificate hostname verification, and private/loopback IP blocking.
2. **Microsoft / Outlook OAuth2 (PKCE):** Pure-FLOSS OAuth 2.0 Authorization Code + PKCE (`S256`) login via system browser and `XOAUTH2` for both IMAP and SMTP.
3. **Provider Presets:** Quick setup for Outlook (OAuth2), GMX, Gmail & iCloud (via app password), mailbox.org, Posteo, and custom IMAP/SMTP servers (customizable ports 993/465/587).
4. **Sandboxed HTML Mail Viewer:** Renders HTML emails inside a JavaScript-disabled WebView with strict Content Security Policy (CSP) and default blocking of external tracking images (one-tap *"Bilder laden"*).
5. **Local Keystore Encryption:** Encrypts cached message bodies, OAuth tokens, passwords, and private keys locally using Android Keystore (`AES-256-GCM`). Cloud backup & device transfer are disabled (`allowBackup="false"`).
6. **Multi-Account & Unified Inbox:** Fast profile/account switcher, clean folder sidebar, and customizable left/right swipe gestures.
7. **Markdown Composer & Templates:** Formatting toolbar, live preview, reusable templates, toggleable signature, and zero-permission attachments via Storage Access Framework (`OpenMultipleDocuments`) & Android Photo Picker (`PickMultipleVisualMedia`).
8. **PGP Keyring & Encrypted Backups:** Manage PGP keys, fetch public keys via `keys.openpgp.org` or Web Key Directory (WKD), and export/import passphrase-encrypted `.asc` backups (`PBKDF2WithHmacSHA256` + `AES-256-GCM`).
9. **Optional Self-Hosted Translation:** Hidden by default; optionally connect your own HTTPS LibreTranslate server in Settings without needing a paid API key.

---

## 📱 Tech Stack & 100% FLOSS Dependencies

All active dependencies in `app/build.gradle.kts` are open source (Apache 2.0 / FLOSS) with `dependenciesInfo { includeInApk = false; includeInBundle = false }`:

- **Language & Build:** Kotlin, Android Gradle Plugin, KSP
- **UI Framework:** Jetpack Compose, Material Design 3, Navigation Compose
- **Local Storage:** Room Database & DataStore Preferences
- **Async & Networking:** Kotlin Coroutines, OkHttp, Java `SSLSocket`
- **Local Storage Crypto:** Android Keystore `AES-256-GCM` (`CryptoStorage.kt`, `CredentialStore.kt`) and `PBKDF2WithHmacSHA256` + `AES-256-GCM` backups (`PgpBackupCrypto.kt`)
- **OpenPGP Note:** `PgpUtils.kt` currently uses armored local demo blocks for in-app encryption/signing previews; full RFC 4880 support via **PGPainless** + **BouncyCastle** is planned.

See [FDROID_PREPARATION.md](FDROID_PREPARATION.md) for the complete F-Droid & IzzyOnDroid submission guide.

---

## 🚀 Building & Testing

```bash
git clone https://github.com/yourusername/mailis.git
cd mailis
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

---

## ☕ Unterstützen / Support

Mailis ist komplett kostenlos, werbefrei und 100 % Open Source. Wenn dir die App gefällt, kannst du die Weiterentwicklung freiwillig unterstützen:

👉 **[Buy Me a Coffee – buymeacoffee.com/tukori](https://buymeacoffee.com/tukori)**

---

## 📄 License

Distributed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE) for details.
