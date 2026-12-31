# F-Droid & IzzyOnDroid Publication Guide for Mailis

Mailis (`org.mailis.app`) is prepared for **IzzyOnDroid** and **F-Droid**:
- **100% FLOSS dependencies** (zero Firebase, zero Google Services, zero Google Play Services, zero ads, zero trackers).
- **`dependenciesInfo { includeInApk = false; includeInBundle = false }`** configured in `app/build.gradle.kts` (no Google Play encrypted dependency block).
- **GPL-3.0 `LICENSE`** included in the repository root.
- **Complete Fastlane metadata** (`en-US` + `de-DE`) including `title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/1.txt`, `icon.png` (512×512), `featureGraphic.png` (1024×500), and 4 portrait `phoneScreenshots/`.
- **Zero broad storage permissions** (uses Android SAF `OpenMultipleDocuments`/`CreateDocument` & Android Photo Picker `PickMultipleVisualMedia`; only `INTERNET`, `ACCESS_NETWORK_STATE`, and runtime-requested `POST_NOTIFICATIONS` for optional background sync alerts).
- **`android:allowBackup="false"`** + explicit `backup_rules.xml` & `data_extraction_rules.xml` exclusions.
- **Microsoft OAuth2 Note:** Uses `org.mailis.app://oauth/redirect` (ensure this redirect URI is registered in the Entra ID / Azure App Registration alongside `MicrosoftOAuthManager.CLIENT_ID`).

## Active FLOSS Dependencies (`app/build.gradle.kts`)
- AndroidX (`core-ktx`, `activity-compose`, `lifecycle-runtime-*`, `lifecycle-viewmodel-compose`, `navigation-compose`, `work-runtime-ktx`, `biometric`)
- Jetpack Compose & Material 3 (incl. Material Icons)
- Room Database (`androidx.room.*`) & DataStore Preferences (`androidx.datastore.*`)
- Kotlin Coroutines (`kotlinx-coroutines-core`, `kotlinx-coroutines-android`)
- OkHttp (`com.squareup.okhttp3:okhttp`)
- Standard Android SDK / JDK APIs (`AndroidKeyStore`, `PBKDF2WithHmacSHA256`, `AES/GCM/NoPadding`, `SSLSocket`, `WebView` JS-disabled sandbox, SAF, Photo Picker)

## Fastlane Metadata Included
- `fastlane/metadata/android/en-US/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/1.txt`, `images/icon.png`, `images/featureGraphic.png`, `images/phoneScreenshots/1.png..4.png`)
- `fastlane/metadata/android/de-DE/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/1.txt`, `images/icon.png`, `images/featureGraphic.png`, `images/phoneScreenshots/1.png..4.png`)

## Publishing to IzzyOnDroid (Fastest Route — usually 1–3 days)
1. Push this repository publicly to GitHub (`.gitignore` excludes `*.jks`, `debug.keystore`, `debug.keystore.base64`, `.env`, `.aistudio/`, and build artifacts).
2. Configure GitHub Secrets (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`) for your release upload keystore (`keyAlias = "upload"`).
3. Tag a release (`git tag v1.0 && git push origin v1.0`) to trigger `.github/workflows/release.yml`, which runs tests and attaches the signed APK (`mailis-v1.0.apk`) and `.sha256` checksum.
4. Verify with `apksigner verify --print-certs mailis-v1.0.apk` and confirm no `DEPENDENCY_INFO_BLOCK` exists (`includeInApk = false` guarantees this).
5. Open an inclusion request at **https://gitlab.com/IzzyOnDroid/repo/-/issues/new** referencing your repository URL.

## Publishing to F-Droid (Official Main Repo)
1. Verify `metadata/org.mailis.app.yml` matches your GitHub URL and release tag (`v1.0`, `versionName = "1.0"`, `versionCode = 1`).
2. Confirm F-Droid's build environment supports the pinned Gradle (`9.3.1`) / Android SDK (`37`) / JDK `21` toolchain.
3. Fork `https://gitlab.com/fdroid/fdroiddata`, copy `metadata/org.mailis.app.yml`, run `fdroid lint org.mailis.app`, and open a Merge Request.
