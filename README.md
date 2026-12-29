# Mailis ✉️🔒

> **100% Open Source, privacy-focused, iOS-style email client for Android with native PGP encryption, custom signatures, and zero tracking.**

[![F-Droid Ready](https://img.shields.io/badge/F-Droid-ready-blue.svg)](https://f-droid.org)
[![IzzyOnDroid](https://img.shields.io/badge/IzzyOnDroid-supported-green.svg)](https://apt.izzysoft.de)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Kotlin Compose](https://img.shields.io/badge/Jetpack-Compose-orange.svg)](https://developer.android.com/jetpack/compose)

---

## ✨ Features

Mailis is built from the ground up to respect your privacy. It combines the sleek, minimalist aesthetics of iOS (Cupertino design) with powerful cryptographic security on Android.

1. **Universal Provider Support:** Works seamlessly with Gmail, Outlook, GMX, Web.de, iCloud, and custom IMAP/SMTP servers.
2. **End-to-End PGP Support:** Full OpenPGP key ring management, key generation, encryption, decryption, signing, and QR code / `.asc` key import.
3. **Custom Signatures:** Automatically append your personal HTML/text signature to every outgoing email.
4. **Biometric App-Lock:** Secure your emails and keys with fingerprint or device biometric authentication.
5. **Unified Inbox & Search:** Manage multiple accounts in one unified inbox with fast local full-text search.
6. **AI Email Summaries:** Optional local/cloud AI summaries (powered by Gemini via Firebase AI Logic).
7. **HTML View & Attachments:** Clean rendering of HTML emails and secure attachment handling.
8. **100% Open Source & Zero Tracking:** No analytics, no telemetry, no ad networks. Your data belongs exclusively to you.
9. **UnifiedPush Ready:** Prioritizes decentralized, battery-efficient push notification providers (like ntfy or NextPush) over Google Play Services.
10. **Cupertino Aesthetic:** Smooth rounded cards, iOS segmented controls, and light/dark mode support.

---

## 📱 Tech Stack

- **Language:** Kotlin
- **UI Framework:** Jetpack Compose & Material Design 3 (Cupertino inspired)
- **Local Database:** Room Database & Flow reactive state management
- **Cryptography:** OpenPGP simulation & security layers
- **Architecture:** MVVM (Model-View-ViewModel) with Clean Architecture principles

---

## 🚀 Building & Development

Clone the repository and build using Android Studio or Gradle:

```bash
git clone https://github.com/yourusername/mailis.git
cd mailis
./gradlew assembleDebug
```

---

## 📦 F-Droid & IzzyOnDroid

Mailis is fully prepared for FLOSS distribution on F-Droid and IzzyOnDroid. All dependencies are open-source and free of proprietary trackers.

---

## 📄 License

Distributed under the **GPL-3.0 License**. See [LICENSE](LICENSE) for more information.
