# Mailis ✉️🔒

**[Deutsch](README.md)** · **[English](README.en.md)**

> **100% open-source, privacy-focused, minimalist email client for Android — real TLS IMAP & SMTP, Microsoft OAuth2 (PKCE), sandboxed HTML rendering, local AES-256-GCM encryption, and zero tracking.**

[![F-Droid Ready](https://img.shields.io/badge/F--Droid-ready-blue.svg)](FDROID_PREPARATION.md)
[![IzzyOnDroid](https://img.shields.io/badge/IzzyOnDroid-compatible-green.svg)](FDROID_PREPARATION.md)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Kotlin Compose](https://img.shields.io/badge/Jetpack-Compose-orange.svg)](https://developer.android.com/jetpack/compose)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-tukori-FFDD00?logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/tukori)

---

## 📸 Screenshots

| Inbox (Dark Mode) | HTML View & Image Blocking | Compose Email | Mailboxes & Navigation |
| :---: | :---: | :---: | :---: |
| ![Inbox](fastlane/metadata/android/en-US/images/phoneScreenshots/1.png) | ![Detail](fastlane/metadata/android/en-US/images/phoneScreenshots/2.png) | ![Compose](fastlane/metadata/android/en-US/images/phoneScreenshots/3.png) | ![Mailboxes](fastlane/metadata/android/en-US/images/phoneScreenshots/4.png) |

---

## ✨ Features

Mailis combines a clean, minimalist interface with strict local-first privacy on Android — **without Firebase, without Google Play Services, without ads, and without tracking**. Both **German (primary)** and **English** are fully supported.

1. **Real TLS IMAP & SMTP Engine:** Direct TLS (993/465) and STARTTLS (587) connections with strict SNI, TLS certificate hostname verification, private/loopback IP blocking, and full IMAP folder/flag synchronization (`\Seen`, `\Flagged`, `UID MOVE`/`COPY`+`EXPUNGE`).
2. **Microsoft / Outlook OAuth2 (PKCE):** Pure-FLOSS OAuth 2.0 Authorization Code + PKCE (`S256`) login via system browser and `XOAUTH2` for both IMAP and SMTP.
3. **Provider Presets:** Quick setup for Outlook (OAuth2), GMX, Gmail & iCloud (via app password), mailbox.org, Posteo, and custom IMAP/SMTP servers (editable IMAP/SMTP ports).
4. **Sandboxed HTML Viewer & Inline Images:** Renders HTML emails inside a JavaScript-disabled WebView with strict CSP and default tracker-image blocking (*"Load once"* / *"Always trust"*), plus safe local rendering of `cid:` inline images.
5. **Local Keystore Encryption & Privacy:** Encrypts cached bodies, OAuth tokens, and passwords via Android Keystore (`AES-256-GCM`), with biometric/PIN app lock, screenshot protection, `.eml` export, and passphrase-encrypted `AES-GCM` settings backups (`allowBackup="false"`).
6. **Conversation Threads, Search & Custom Folders:** Collapsible thread view, structured search operators (`from:`, `to:`, `folder:`, `has:attachment`, `is:unread`, `is:starred`, `after:`, `before:`), server-side custom IMAP folders, Unified Inbox, and customizable swipe gestures.
7. **Markdown Composer, Send Later & Outbox:** Formatting toolbar with live preview (`multipart/alternative`), scheduled send presets/custom time, outbox queue controls (send now, edit, cancel), undo send, zero-permission SAF & Photo Picker attachments, templates, signatures & out-of-office template.
8. **Optional Background Sync & Translation:** Periodic sync via WorkManager (without Google Push) and optional self-hosted HTTPS LibreTranslate server (hidden by default).

---

## 📱 Tech Stack & 100% FLOSS Dependencies

All active dependencies in `app/build.gradle.kts` are open source (Apache 2.0 / FLOSS) with `dependenciesInfo { includeInApk = false; includeInBundle = false }`:

- **Language & Build:** Kotlin, Android Gradle Plugin, KSP
- **UI Framework:** Jetpack Compose, Material Design 3, Navigation Compose
- **Local Storage & Background:** Room Database, DataStore Preferences, WorkManager & Biometric
- **Async & Networking:** Kotlin Coroutines, OkHttp, Java `SSLSocket`
- **Encryption:** Android Keystore `AES-256-GCM` (`CryptoStorage.kt`, `CredentialStore.kt`) & `PBKDF2WithHmacSHA256` + `AES-GCM` (`SettingsBackupManager.kt`)

See [FDROID_PREPARATION.md](FDROID_PREPARATION.md) for the complete F-Droid & IzzyOnDroid submission guide.

---

## 🚀 Building & Testing

```bash
git clone https://github.com/TukorI/mailis.git
cd mailis
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

---

## ☕ Support

Mailis is completely free, ad-free, and 100% open source. If you enjoy the app, you can support ongoing development voluntarily:

👉 **[Buy Me a Coffee – buymeacoffee.com/tukori](https://buymeacoffee.com/tukori)**

---

## 📄 License

Distributed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE) for details.
