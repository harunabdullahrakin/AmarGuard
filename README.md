# AmarGuard

**AmarGuard** is a multi-device focus shield and distraction blocker that stays synced across **Android**, **Google Chrome**, **Windows**, **macOS**, and **Linux** via **Google Sign-In** and **Firebase Cloud Firestore**.

---

## Features

- **Google Sign-In Multi-Device Sync**: Sign in with the same Google account across your phone, browser, and desktop computers to sync website blocklists, Shorts/Reels filters, Calm Mode, app locks, and clean streaks in real time.
- **Android Focus Shield (`/app`)**:
  - Timed & strict app locks with cooldown challenges and reinstall persistence
  - Short-form feed blocker (YouTube Shorts, Instagram Reels, Facebook Reels, TikTok, Snapchat Spotlight)
  - Local DNS & IP VPN blocker + browser domain/keyword filter
  - Calm Mode distraction-free sessions & home screen widgets
  - Anti-tamper, anti-uninstall (Device Admin), and 4-digit PIN / Password app launch lock
  - Remote desktop app locking for Windows, macOS, and Linux right from your phone
- **Google Chrome Extension (`/chrome-extension`)**:
  - Manifest V3 extension blocking synced domains, IP addresses, keywords, YouTube Shorts, Instagram Reels, Facebook Reels, TikTok, and Snapchat Spotlight
  - Ready for **Chrome Web Store** publishing and unpacked sideloading
- **Desktop Companion App (`/desktop-app` — Windows, macOS & Linux)**:
  - Native process blocker (`taskkill` on Windows; `pgrep`/`pkill` on macOS & Linux) synced with your Google account
  - System-wide hosts file website blocker (`C:\Windows\System32\drivers\etc\hosts` on Windows; `/etc/hosts` on macOS & Linux)

---

## Downloads (GitHub Releases)

Every release automatically builds and attaches installers for all supported platforms on the **Releases** page:

| Platform | Release Asset | Format |
| :--- | :--- | :--- |
| **Android** | `AmarGuard-Android.apk` | Android APK |
| **Google Chrome** | `AmarGuard-Chrome-Extension.zip` | Manifest V3 Extension ZIP |
| **Windows (x64)** | `AmarGuard-Windows-*-x64.exe` | NSIS Installer |
| **macOS (Apple Silicon & Intel)** | `AmarGuard-macOS-*.dmg` / `.zip` | DMG Disk Image & ZIP |
| **Linux (x64)** | `AmarGuard-Linux-*-x64.AppImage` & `.deb` | AppImage & Debian Package |

### Quick Install Guides

- **Android**: Download `AmarGuard-Android.apk`, allow installs from your browser/files app, install, and sign in with Google.
- **Chrome Extension**:
  1. Download and unzip `AmarGuard-Chrome-Extension.zip`.
  2. Open `chrome://extensions`, toggle **Developer mode** ON, and click **Load unpacked** → select the unzipped folder.
  3. Open the AmarGuard toolbar icon and sign in with your Google account.
- **Windows**: Run `AmarGuard-Windows-*-x64.exe`. To enable system-wide `hosts` file website blocking, launch AmarGuard as Administrator.
- **macOS**: Open `AmarGuard-macOS-*.dmg` and drag **AmarGuard** to Applications. (For unsigned GitHub builds, right-click → **Open** on first launch.)
- **Linux**: Make the AppImage executable (`chmod +x AmarGuard-Linux-*.AppImage && ./AmarGuard-Linux-*.AppImage`) or install the `.deb` package (`sudo dpkg -i AmarGuard-Linux-*.deb`).

---

## Publishing to the Chrome Web Store

The Chrome Extension in `/chrome-extension` is configured with Manifest V3 and required store icons (`16x16`, `48x48`, `128x128`), and every GitHub Release packages a store-ready `AmarGuard-Chrome-Extension.zip`.

### Option 1: Manual First Upload (Required Once)
1. Register a [Chrome Web Store Developer Account](https://chrome.google.com/webstore/devconsole) ($5 one-time fee).
2. Click **New Item** and upload `AmarGuard-Chrome-Extension.zip` from your latest GitHub Release.
3. Complete the store listing, screenshots, privacy policy, and permission justifications (`storage`, `tabs`, `alarms`, `declarativeNetRequest`, `identity`), then click **Submit for Review**.

### Option 2: Automated Chrome Web Store Publishing via GitHub Actions
Once your extension item exists in the Chrome Web Store Developer Dashboard, add these 4 secrets in your GitHub repository (**Settings → Secrets and variables → Actions**):

| Secret Name | Description |
| :--- | :--- |
| `CWS_EXTENSION_ID` | Your 32-character Chrome Web Store item ID |
| `CWS_CLIENT_ID` | Google Cloud OAuth 2.0 Client ID with **Chrome Web Store API** enabled |
| `CWS_CLIENT_SECRET` | OAuth 2.0 Client Secret |
| `CWS_REFRESH_TOKEN` | OAuth 2.0 Refresh Token authorized for `https://www.googleapis.com/auth/chromewebstore` |

After adding those secrets, pushing any version tag (e.g., `git tag v1.0.1 && git push origin v1.0.1`) or running the **Build & Release AmarGuard** workflow with **Publish to Chrome Web Store** checked will automatically upload and publish the new extension release.

---

## Repository Structure

```text
.
├── app/                     # AmarGuard Android app (Kotlin + Jetpack Compose + Firebase Auth/Firestore)
├── chrome-extension/        # AmarGuard Chrome Extension (Manifest V3)
├── desktop-app/             # AmarGuard Desktop App for Windows, macOS & Linux (Electron)
├── .github/workflows/       # Multi-platform GitHub Releases + Chrome Web Store CI/CD
├── firestore.rules          # Zero-trust per-user Firestore security rules
├── firestore.test.js        # Local Firestore Emulator security rules test suite
└── firebase-blueprint.json  # Firestore schema blueprint
```

---

## Local Development

### Android App
```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

### Desktop App (Windows / macOS / Linux)
```bash
cd desktop-app
npm install
npm start
```

### Firestore Security Rules Tests
```bash
firebase emulators:start --only firestore --project demo-no-project
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```

---

## Self-Hosting (Using Your Own Firebase Project)

All official AmarGuard builds (Android, Chrome Extension, Windows, macOS, and Linux) ship preconfigured to work out of the box—users just click **Sign in with Google**.

If you fork this repository and want to connect AmarGuard to your **own** Firebase project:

1. **Local builds**: Copy `.env.example` to `.env` and fill in `AMARGUARD_FIREBASE_PROJECT_ID`, `AMARGUARD_FIRESTORE_DATABASE_ID`, `AMARGUARD_FIREBASE_WEB_API_KEY`, and `AMARGUARD_GOOGLE_OAUTH_CLIENT_ID`. For Android, also replace `app/google-services.json` with your Firebase project's file.
2. **GitHub Actions releases**: Add those same 4 keys (plus `GOOGLE_SERVICES_JSON` for Android) under **Settings → Secrets and variables → Actions** and re-run the release workflow.

