# Mailis ✉️🔒

**[Deutsch](README.md)** · **[English](README.en.md)**

> **100 % quelloffene, datenschutzfreundliche und schlichte E-Mail-App für Android — echtes TLS-IMAP & SMTP, Microsoft-OAuth2 (PKCE), abgeschottete HTML-Ansicht, lokale AES-256-GCM-Verschlüsselung und null Tracking.**

[![F-Droid bereit](https://img.shields.io/badge/F--Droid-bereit-blue.svg)](FDROID_PREPARATION.md)
[![IzzyOnDroid](https://img.shields.io/badge/IzzyOnDroid-kompatibel-green.svg)](FDROID_PREPARATION.md)
[![Lizenz: GPL v3](https://img.shields.io/badge/Lizenz-GPLv3-blue.svg)](LICENSE)
[![Kotlin Compose](https://img.shields.io/badge/Jetpack-Compose-orange.svg)](https://developer.android.com/jetpack/compose)
[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-tukori-FFDD00?logo=buy-me-a-coffee&logoColor=black)](https://buymeacoffee.com/tukori)

---

## 📸 Bildschirmfotos

| Posteingang (Dunkelmodus) | HTML-Ansicht & Bildschutz | E-Mail verfassen | Postfächer & Navigation |
| :---: | :---: | :---: | :---: |
| ![Posteingang](fastlane/metadata/android/de-DE/images/phoneScreenshots/1.png) | ![Detailansicht](fastlane/metadata/android/de-DE/images/phoneScreenshots/2.png) | ![Verfassen](fastlane/metadata/android/de-DE/images/phoneScreenshots/3.png) | ![Postfächer](fastlane/metadata/android/de-DE/images/phoneScreenshots/4.png) |

---

## ✨ Funktionen

Mailis verbindet eine ruhige, schlichte Oberfläche mit striktem lokalem Datenschutz auf Android — **ohne Firebase, ohne Google Play Services, ohne Werbung und ohne Tracking**. Beide Sprachen (**Deutsch als Hauptsprache** sowie **Englisch**) werden vollständig unterstützt.

1. **Echtes TLS-IMAP & SMTP:** Direkte TLS- (993/465) und STARTTLS-Verbindungen (587) mit strikter SNI- und Zertifikatsprüfung, Blockierung privater/lokaler IP-Adressen sowie vollständiger Ordnersynchronisation (`\Seen`, `\Flagged`, `UID MOVE`/`COPY`+`EXPUNGE`).
2. **Microsoft / Outlook OAuth2 (PKCE):** Rein quelloffene Anmeldung nach OAuth 2.0 Authorization Code + PKCE (`S256`) über den Systembrowser sowie `XOAUTH2` für IMAP und SMTP.
3. **Anbieter-Vorlagen:** Schnelle Einrichtung für Outlook (OAuth2), GMX, Gmail & iCloud (per App-Passwort), mailbox.org, Posteo sowie beliebige eigene IMAP/SMTP-Server (inklusive editierbarer Ports).
4. **Abgeschottete HTML-Ansicht:** Stellt HTML-E-Mails in einer WebView ohne JavaScript mit strenger Content Security Policy (CSP) dar; externe Bilder werden zum Schutz vor Tracking standardmäßig blockiert (Freigabe per Tipp auf *„Bilder laden“*).
5. **Lokale Keystore-Verschlüsselung:** Verschlüsselt zwischengespeicherte Nachrichtentexte, Anmeldesitzungen und Passwörter lokal über den Android Keystore (`AES-256-GCM`). Cloud-Sicherung und Geräteübertragung sind deaktiviert (`allowBackup="false"`).
6. **Mehrere Konten & Gemeinsamer Posteingang:** Schneller Kontowechsel über die Profilansicht, übersichtliche Postfach-Seitenleiste und anpassbare Wischgesten nach links und rechts.
7. **Markdown-Editor, Anhänge & Entwürfe:** Formatierungsleiste mit Live-Vorschau, kombinierter HTML- und Reintext-Versand (`multipart/alternative`), echte MIME-Base64-Anhänge über den Android-Dokument- und Foto-Auswahldialog ohne Speicherberechtigungen, bearbeitbare Entwürfe, wiederverwendbare Vorlagen und umschaltbare Signatur.
8. **Optionale eigene Übersetzung:** Standardmäßig ausgeblendet; in den Einstellungen lässt sich optional ein selbst gehosteter HTTPS-LibreTranslate-Server ohne kostenpflichtigen API-Schlüssel hinterlegen.

---

## 📱 Technik & 100 % quelloffene Bibliotheken

Alle eingebundenen Bibliotheken in `app/build.gradle.kts` sind quelloffen (Apache 2.0 / FLOSS), und Google-Metadaten im Paket sind deaktiviert (`dependenciesInfo { includeInApk = false; includeInBundle = false }`):

- **Sprache & Build:** Kotlin, Android Gradle Plugin, KSP
- **Oberfläche:** Jetpack Compose, Material Design 3, Navigation Compose
- **Lokale Speicherung:** Room-Datenbank & DataStore-Einstellungen
- **Netzwerk & Asynchronität:** Kotlin Coroutines, OkHttp, Java `SSLSocket`
- **Lokale Verschlüsselung:** Android Keystore `AES-256-GCM` (`CryptoStorage.kt`, `CredentialStore.kt`)

Hinweise zur Einreichung bei F-Droid und IzzyOnDroid findest du in [FDROID_PREPARATION.md](FDROID_PREPARATION.md).

---

## 🚀 Bauen & Testen

```bash
git clone https://github.com/TukorI/mailis.git
cd mailis
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

---

## ☕ Unterstützen

Mailis ist komplett kostenlos, werbefrei und zu 100 % Open Source. Wenn dir die App gefällt, kannst du die Weiterentwicklung freiwillig unterstützen:

👉 **[Buy Me a Coffee – buymeacoffee.com/tukori](https://buymeacoffee.com/tukori)**

---

## 📄 Lizenz

Veröffentlicht unter der **GNU General Public License v3.0 (GPL-3.0)**. Details siehe [LICENSE](LICENSE).
