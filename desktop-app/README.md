# AmarGuard Desktop (Windows, macOS & Linux)

Cross-platform desktop companion for **AmarGuard**. Connects to the same Firebase project (`gen-lang-client-0498950922`) and named Firestore database (`ai-studio-android-selfguar-0ef93a61-639b-4481-9c31-25c5d7b985ea`) as the AmarGuard Android app and Chrome Extension.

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

> **Google OAuth Setup**: Make sure your Google OAuth Client ID allows loopback `http://127.0.0.1` redirects (standard for Desktop OAuth clients in Google Cloud Console).
