# AmarGuard Chrome Extension (Manifest V3)

Blocks synced websites, IP addresses, keywords, YouTube Shorts, Instagram Reels, Facebook Reels, TikTok, and Snapchat Spotlight across Chromium browsers (Google Chrome, Brave, Edge, Arc), synced in real time with **AmarGuard** for Android, Windows, macOS, and Linux via Google Sign-In.

## Quick Install (GitHub Releases or Local Folder)

1. Download `AmarGuard-Chrome-Extension.zip` from **GitHub Releases** and extract it (or use this `/chrome-extension` folder directly).
2. Open `chrome://extensions` in Google Chrome.
3. Enable **Developer mode** (top-right toggle).
4. Click **Load unpacked** and select the extracted folder (containing `manifest.json`).
5. Click the **AmarGuard** toolbar icon, enter your Firebase Web API Key (from Firebase Console → Project Settings → General), and click **Sign in with Google** using the same Google account as your Android/Desktop app.

## Google OAuth Redirect URI Setup

1. Open `chrome://extensions` and copy your AmarGuard Extension ID (e.g., `abcdefghijklmnop...`).
2. In **Google Cloud Console → APIs & Services → Credentials**, open your OAuth 2.0 Web Client (`215267101570-9q18odt4vh0ja57ci5d5tl2cd8aqk9al.apps.googleusercontent.com`) and add:
   `https://<YOUR_EXTENSION_ID>.chromiumapp.org/`
   to **Authorized redirect URIs**.

## Publishing to the Chrome Web Store

This extension includes Manifest V3 icons (`icons/icon16.png`, `icons/icon48.png`, `icons/icon128.png`) and is packaged automatically by GitHub Actions as `AmarGuard-Chrome-Extension.zip`.

### Manual Upload
1. Register a [Chrome Web Store Developer Account](https://chrome.google.com/webstore/devconsole) ($5 one-time Google fee).
2. Click **New Item** and upload `AmarGuard-Chrome-Extension.zip` from the latest GitHub Release.
3. Fill in the Store Listing details, privacy policy, and permission justifications (`storage`, `tabs`, `alarms`, `declarativeNetRequest`, `identity`), then submit for review.

### Automated Publishing via GitHub Actions
After creating the item once in the Chrome Web Store Developer Dashboard, configure these 4 GitHub Repository Secrets (Settings → Secrets and variables → Actions):

- `CWS_EXTENSION_ID` — Your 32-character Chrome Web Store item ID
- `CWS_CLIENT_ID` — Google Cloud OAuth 2.0 Client ID with Chrome Web Store API enabled
- `CWS_CLIENT_SECRET` — OAuth 2.0 Client Secret
- `CWS_REFRESH_TOKEN` — OAuth 2.0 Refresh Token authorized with scope `https://www.googleapis.com/auth/chromewebstore`

When you push a release tag (e.g. `git tag v1.0.0 && git push origin v1.0.0`) or manually dispatch the release workflow, GitHub Actions will automatically upload and publish the new extension zip to the Chrome Web Store.
