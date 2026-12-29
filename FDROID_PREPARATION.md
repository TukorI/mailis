# F-Droid & IzzyOnDroid Publication Guide for Mailis

Mailis has been prepared for submission to **F-Droid** and **IzzyOnDroid** (IzzyOnDroid F-Droid Repo). Both repositories require strict adherence to free/libre open-source software (FLOSS) guidelines, zero proprietary tracking, and clean build configurations.

## Checklist for F-Droid & IzzyOnDroid Submission:

1. **100% Open Source & No Proprietary Trackers:**
   - Mailis contains zero proprietary analytics, crash reporters, or ad networks.
   - All libraries used (Jetpack Compose, Room, Retrofit, Coroutines) are open-source.

2. **Source Code Repository:**
   - Publish your GitHub/GitLab repository as public.
   - Ensure a `LICENSE` file (e.g., GPL-3.0 or MIT) is present in the root directory.

3. **Fastlane Metadata Structure (Recommended by F-Droid):**
   - Create `fastlane/metadata/android/de-DE/title.txt`: `Mailis`
   - Create `fastlane/metadata/android/de-DE/short_description.txt`: `Datenschutzfreundlicher E-Mail-Client mit PGP`
   - Create `fastlane/metadata/android/de-DE/full_description.txt`: `Mailis ist ein moderner, iOS-inspirierter E-Mail-Client mit vollständiger OpenPGP-Verschlüsselung, eigener Signatur und Fokus auf absolute Privatsphäre.`

4. **F-Droid Recipe (`metadata/com.aistudio.openmail.client.yml`):**
   F-Droid will automatically build the app from source using Gradle:
   ```yaml
   Categories:
     - Internet
   License: GPL-3.0-or-later
   WebSite: https://github.com/yourusername/mailis
   SourceCode: https://github.com/yourusername/mailis
   IssueTracker: https://github.com/yourusername/mailis/issues
   
   Builds:
     - versionName: 1.0
       versionCode: 1
       commit: v1.0
       subdir: app
       gradle:
         - yes
   ```

5. **IzzyOnDroid Submission:**
   - IzzyOnDroid automatically indexes apps from public GitHub repositories that have tags/releases and follow standard Android build structures. Simply submit your GitHub repo via the IzzyOnDroid submission form once tagged!
