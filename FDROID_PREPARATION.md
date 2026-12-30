# F-Droid & IzzyOnDroid Publication Guide for Mailis

Mailis (`com.aistudio.openmail.client`) is fully prepared for both **IzzyOnDroid** and **F-Droid**:
- **100% FLOSS dependencies** (zero Firebase, zero Google Services, zero Google Play Services, zero ads, zero trackers).
- **`dependenciesInfo { includeInApk = false; includeInBundle = false }`** configured in `app/build.gradle.kts` (no Google Play encrypted dependency block).
- **GPL-3.0 `LICENSE`** included in the repository root.
- **Complete Fastlane metadata** (`en-US` + `de-DE`) including `title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/1.txt`, `icon.png` (512×512), `featureGraphic.png` (1024×500), and 4 portrait `phoneScreenshots/`.
- **Zero broad storage permissions** (uses Android SAF `OpenMultipleDocuments` & Android Photo Picker `PickMultipleVisualMedia`).
- **`android:allowBackup="false"`** + explicit `backup_rules.xml` & `data_extraction_rules.xml` exclusions.

## Active FLOSS Dependencies (`app/build.gradle.kts`)
- AndroidX (`core-ktx`, `activity-compose`, `lifecycle-runtime-*`, `lifecycle-viewmodel-compose`, `navigation-compose`)
- Jetpack Compose & Material 3 (incl. Material Icons)
- Room Database (`androidx.room.*`) & DataStore Preferences (`androidx.datastore.*`)
- Kotlin Coroutines (`kotlinx-coroutines-core`, `kotlinx-coroutines-android`)
- OkHttp (`com.squareup.okhttp3:okhttp`)
- Standard Android SDK / JDK APIs (`AndroidKeyStore`, `PBKDF2WithHmacSHA256`, `AES/GCM/NoPadding`, `SSLSocket`, `WebView` JS-disabled sandbox, SAF, Photo Picker)

## Fastlane Metadata Included
- `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/1.txt`, `images/icon.png`, `images/featureGraphic.png`, `images/phoneScreenshots/1.png..4.png`)
- `fastlane/metadata/android/de-DE/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/1.txt`, `images/icon.png`, `images/featureGraphic.png`, `images/phoneScreenshots/1.png..4.png`)

## Publishing to IzzyOnDroid (Fastest Route — usually 1–3 days)
1. Push this repository publicly to GitHub/GitLab/Codeberg (ensure `LICENSE` and `fastlane/` are committed; `.gitignore` already excludes `*.jks`, `debug.keystore`, `.env`, and temporary assets).
2. Build a signed release APK locally or via GitHub Actions:
   ```bash
   ./gradlew :app:assembleRelease
   ```
   Verify with `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk` and check that no `DEPENDENCY_INFO_BLOCK` exists (`includeInApk = false` already guarantees this).
3. Create a Git tag `v1.0` and attach the signed APK (e.g., `mailis-v1.0.apk`) to the GitHub Release.
4. Open an inclusion request at **https://gitlab.com/IzzyOnDroid/repo/-/issues/new** referencing your repository URL. IzzyOnDroid automatically ingests `fastlane/metadata/android/*` (including descriptions, icon, feature graphic, changelogs, and screenshots).

## Publishing to F-Droid (Official Main Repo)
1. Update the GitHub/GitLab URLs in `metadata/com.aistudio.openmail.client.yml`.
2. Ensure your tag (`v1.0`) matches `versionName = "1.0"` and `versionCode = 1` in `app/build.gradle.kts`.
3. Note for F-Droid's `fdroid build`: F-Droid builds unsigned release APKs from source (`./gradlew assembleRelease`) and signs them with F-Droid's key (or verifies reproducible builds if you add `Binaries:` pointing to your GitHub Release APK). Ensure your `KEYSTORE_PATH` is not required when running unsigned F-Droid builds if submitting a reproducible build recipe.
4. Fork `https://gitlab.com/fdroid/fdroiddata`, copy `metadata/com.aistudio.openmail.client.yml`, run `fdroid lint com.aistudio.openmail.client`, and open a Merge Request.

## Future FLOSS Upgrades (Optional)
- **Full RFC 4880 OpenPGP:** Replace `PgpUtils.kt` demo armor blocks with **PGPainless** (`org.pgpainless:pgpainless-core`, Apache 2.0) + **BouncyCastle** (`bcprov-jdk18on`, MIT).
- **Decentralized Push:** Add **UnifiedPush** (`org.unifiedpush.android:connector`, Apache 2.0) for ntfy / NextPush / Sunup.
