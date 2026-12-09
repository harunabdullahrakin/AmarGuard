# AmarGuard Desktop (Windows, macOS & Linux)

Cross-platform desktop companion for **AmarGuard**. Connects to the same Firebase Auth & Cloud Firestore backend as the AmarGuard Android app and Chrome Extension so your rules stay synced across every device.

## Supported Platforms & Release Downloads

Prebuilt installers are attached automatically to every **GitHub Release**:

- **Windows (x64)**: `AmarGuard-Windows-*-x64.exe` (NSIS installer)
- **macOS (Apple Silicon & Intel)**: `AmarGuard-macOS-*-arm64.dmg`, `AmarGuard-macOS-*-x64.dmg` (plus `.zip` archives)
- **Linux (x64)**: `AmarGuard-Linux-*-x64.AppImage` and `AmarGuard-Linux-*-x64.deb`

## Features

- **Google Sign-In Sync**: Shares your website blocklist, Shorts/Reels switches, Calm Mode, and linked device list across Android, Chrome, Windows, macOS, and Linux.
- **OS-Native Process Blocker**: Automatically terminates locked distraction apps (`taskkill` on Windows; `pgrep`/`pkill` on macOS and Linux) synced from your Android or Desktop app.
- **System-Wide Website Blocking**: Syncs blocked domains into `C:\Windows\System32\drivers\etc\hosts` (Windows) or `/etc/hosts` (macOS & Linux) when run with administrator/sudo privileges.

## Run or Build Locally

```bash
cd desktop-app
npm install
npm start
```

Build platform installers locally:

```bash
# Windows (.exe)
npm run build:win

# macOS (.dmg + .zip)
npm run build:mac

# Linux (.AppImage + .deb)
npm run build:linux
```

## Built-In Cloud Sync & Self-Hosting Overrides

AmarGuard Desktop ships preconfigured with its default cloud server—just launch the app and click **Sign in with Google**.

To build against your own Firebase server, copy the root `.env.example` to `.env` (or set `AMARGUARD_FIREBASE_PROJECT_ID`, `AMARGUARD_FIRESTORE_DATABASE_ID`, `AMARGUARD_FIREBASE_WEB_API_KEY`, and `AMARGUARD_GOOGLE_OAUTH_CLIENT_ID` in GitHub Actions Secrets).

