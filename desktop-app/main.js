const { app, BrowserWindow, Menu, ipcMain, shell } = require("electron");
const path = require("node:path");
const fs = require("node:fs");
const os = require("node:os");
const http = require("node:http");
const crypto = require("node:crypto");
const { execFile } = require("node:child_process");

// Built-in AmarGuard server configuration (public Firebase client config).
// Self-hosters can override these values via desktop-app/config.json, a local .env file,
// or GitHub Actions secrets/environment variables when building their own release.
const BUILTIN_CONFIG = {
  projectId: "gen-lang-client-0498950922",
  databaseId: "ai-studio-android-selfguar-0ef93a61-639b-4481-9c31-25c5d7b985ea",
  apiKey: "AIzaSyDe1L2RBBzizy5yudbX5Cg-ziSwXGpGJvs",
  oauthClientId: "215267101570-9q18odt4vh0ja57ci5d5tl2cd8aqk9al.apps.googleusercontent.com",
};

function parseDotEnvFile(filePath) {
  const result = {};
  try {
    if (!fs.existsSync(filePath)) return result;
    const content = fs.readFileSync(filePath, "utf8");
    for (const rawLine of content.split(/\r?\n/)) {
      const line = rawLine.trim();
      if (!line || line.startsWith("#")) continue;
      const eq = line.indexOf("=");
      if (eq <= 0) continue;
      const key = line.slice(0, eq).trim();
      let val = line.slice(eq + 1).trim();
      if (
        (val.startsWith('"') && val.endsWith('"')) ||
        (val.startsWith("'") && val.endsWith("'"))
      ) {
        val = val.slice(1, -1);
      }
      if (key && val) result[key] = val;
    }
  } catch {
    // Ignore missing or unreadable .env files
  }
  return result;
}

function loadServerConfig() {
  let fileCfg = {};
  try {
    const cfgPath = path.join(__dirname, "config.json");
    if (fs.existsSync(cfgPath)) {
      fileCfg = JSON.parse(fs.readFileSync(cfgPath, "utf8")) || {};
    }
  } catch (err) {
    console.warn("Could not read config.json, using built-in config:", err.message);
  }

  const rootEnv = parseDotEnvFile(path.join(__dirname, "..", ".env"));
  const localEnv = parseDotEnvFile(path.join(__dirname, ".env"));
  const env = { ...rootEnv, ...localEnv, ...process.env };

  const pick = (envKey, cfgKey) => {
    const fromEnv = String(env[envKey] || "").trim();
    if (fromEnv) return fromEnv;
    const fromFile = String(fileCfg[cfgKey] || "").trim();
    if (fromFile) return fromFile;
    return BUILTIN_CONFIG[cfgKey];
  };

  return {
    projectId: pick("AMARGUARD_FIREBASE_PROJECT_ID", "projectId"),
    databaseId: pick("AMARGUARD_FIRESTORE_DATABASE_ID", "databaseId"),
    apiKey: pick("AMARGUARD_FIREBASE_WEB_API_KEY", "apiKey"),
    oauthClientId: pick("AMARGUARD_GOOGLE_OAUTH_CLIENT_ID", "oauthClientId"),
  };
}

const SERVER_CONFIG = loadServerConfig();

function loadLogoDataUri() {
  try {
    const logoPath = path.join(__dirname, "assets", "icon.png");
    const buf = fs.readFileSync(logoPath);
    return `data:image/png;base64,${buf.toString("base64")}`;
  } catch {
    return "";
  }
}

const LOGO_DATA_URI = loadLogoDataUri();

function resolveCurrentPlatform() {
  if (process.platform === "win32") {
    return {
      code: "WINDOWS",
      label: "Windows",
      hostsPath: path.join(process.env.SystemRoot || "C:\\Windows", "System32", "drivers", "etc", "hosts"),
      elevateHint: "Run AmarGuard as Administrator to enforce system-wide Windows hosts blocking",
      processPlaceholder: "e.g. steam.exe or discord.exe",
    };
  }
  if (process.platform === "darwin") {
    return {
      code: "MACOS",
      label: "macOS",
      hostsPath: "/etc/hosts",
      elevateHint: "Grant write access to /etc/hosts (or launch with elevated privileges) for system-wide website blocking",
      processPlaceholder: "e.g. Discord or Spotify",
    };
  }
  return {
    code: "LINUX",
    label: "Linux",
    hostsPath: "/etc/hosts",
    elevateHint: "Run with sudo/root privileges for system-wide /etc/hosts website blocking",
    processPlaceholder: "e.g. steam or discord",
  };
}

const CURRENT_PLATFORM = resolveCurrentPlatform();
const HOSTS_START = "# BEGIN AMARGUARD SYNCED BLOCKLIST";
const HOSTS_END = "# END AMARGUARD SYNCED BLOCKLIST";
const SAFE_WIN_EXE_REGEX = /^[a-zA-Z0-9._\-]{1,120}\.exe$/i;
const SAFE_UNIX_PROC_REGEX = /^[a-zA-Z0-9._\-]{1,120}$/;
const SAFE_DOMAIN_REGEX = /^[a-z0-9.-]{1,253}$/;
const NETWORK_TIMEOUT_MS = 15_000;
const OAUTH_TIMEOUT_MS = 180_000;
const PREFERRED_OAUTH_PORT = 48155;

let mainWindow = null;
let syncTimer = null;
let processGuardTimer = null;
let activeSyncPromise = null;
let activeOAuthServer = null;
let activeOAuthTimer = null;

// Global crash guards so transient network/FS errors never kill the desktop app
process.on("uncaughtException", (err) => {
  console.error("AmarGuard uncaughtException:", err);
});
process.on("unhandledRejection", (reason) => {
  console.error("AmarGuard unhandledRejection:", reason);
});

// Single-instance lock: prevent duplicate process guards & hosts writers
const gotSingleInstanceLock = app.requestSingleInstanceLock();
if (!gotSingleInstanceLock) {
  app.quit();
} else {
  app.on("second-instance", () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.show();
      mainWindow.focus();
    }
  });
}

function stateFilePath() {
  return path.join(app.getPath("userData"), "amarguard-state.json");
}

function defaultState() {
  return {
    platform: CURRENT_PLATFORM,
    session: null,
    deviceId: buildSafeDocId(`${CURRENT_PLATFORM.code.toLowerCase()}_${os.hostname()}_${crypto.randomUUID()}`, "dev"),
    profile: null,
    webRules: [],
    lockedApps: [],
    devices: [],
    lastSyncedAtMs: 0,
    hostsStatus: "Ready",
    syncError: null,
  };
}

function loadState() {
  try {
    const raw = fs.readFileSync(stateFilePath(), "utf8");
    const parsed = JSON.parse(raw);
    return {
      platform: CURRENT_PLATFORM,
      session: parsed?.session?.uid && parsed?.session?.refreshToken ? parsed.session : null,
      deviceId:
        typeof parsed?.deviceId === "string" && parsed.deviceId.trim()
          ? parsed.deviceId.trim()
          : buildSafeDocId(`${CURRENT_PLATFORM.code.toLowerCase()}_${os.hostname()}_${crypto.randomUUID()}`, "dev"),
      profile: parsed?.profile && typeof parsed.profile === "object" ? parsed.profile : null,
      webRules: Array.isArray(parsed?.webRules) ? parsed.webRules : [],
      lockedApps: Array.isArray(parsed?.lockedApps) ? parsed.lockedApps : [],
      devices: Array.isArray(parsed?.devices) ? parsed.devices : [],
      lastSyncedAtMs: Number(parsed?.lastSyncedAtMs || 0),
      hostsStatus: typeof parsed?.hostsStatus === "string" ? parsed.hostsStatus : "Ready",
      syncError: null,
    };
  } catch {
    const initial = defaultState();
    saveState(initial);
    return initial;
  }
}

function saveState(nextState) {
  try {
    const filePath = stateFilePath();
    fs.mkdirSync(path.dirname(filePath), { recursive: true });
    const tmpPath = `${filePath}.tmp`;
    fs.writeFileSync(tmpPath, JSON.stringify(nextState, null, 2), "utf8");
    fs.renameSync(tmpPath, filePath);
  } catch (err) {
    console.error("Failed to persist AmarGuard state:", err);
  }
}

let appState = null;

function publicState(state = appState) {
  if (!state) return null;
  return {
    platform: state.platform || CURRENT_PLATFORM,
    session: state.session
      ? {
          uid: state.session.uid,
          email: state.session.email || "",
          displayName: state.session.displayName || "AmarGuard User",
        }
      : null,
    deviceId: state.deviceId,
    profile: state.profile || null,
    webRules: Array.isArray(state.webRules) ? state.webRules : [],
    lockedApps: Array.isArray(state.lockedApps) ? state.lockedApps : [],
    devices: Array.isArray(state.devices) ? state.devices : [],
    lastSyncedAtMs: state.lastSyncedAtMs || 0,
    hostsStatus: state.hostsStatus || "Ready",
    syncError: state.syncError || null,
  };
}

function broadcastState() {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send("amarguard:state", publicState());
  }
}

function buildSafeDocId(raw, prefix) {
  const normalized = String(raw || "").trim().toLowerCase();
  const cleaned = normalized
    .replace(/[^a-z0-9_-]/g, "_")
    .replace(/^_+|_+$/g, "")
    .slice(0, 48);
  const hashHex = crypto.createHash("sha256").update(normalized).digest("hex").slice(0, 12);
  const base = cleaned ? `${prefix}_${cleaned}_${hashHex}` : `${prefix}_${hashHex}`;
  return base.slice(0, 120);
}

function firestoreDocsBase() {
  return `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(SERVER_CONFIG.projectId)}/databases/${encodeURIComponent(SERVER_CONFIG.databaseId)}/documents`;
}

async function fetchWithTimeout(url, options = {}, timeoutMs = NETWORK_TIMEOUT_MS) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } catch (err) {
    if (err?.name === "AbortError") {
      throw new Error("Connection timed out. Please check your internet connection.");
    }
    throw new Error("Network unavailable. Please check your internet connection.");
  } finally {
    clearTimeout(timer);
  }
}

async function safeJson(res) {
  try {
    return await res.json();
  } catch {
    return {};
  }
}

function toFirestoreValue(val) {
  if (typeof val === "boolean") return { booleanValue: val };
  if (typeof val === "number") {
    return Number.isInteger(val) ? { integerValue: String(val) } : { doubleValue: val };
  }
  if (typeof val === "string") return { stringValue: val };
  return { nullValue: null };
}

function fromFirestoreValue(v) {
  if (!v || typeof v !== "object") return null;
  if ("booleanValue" in v) return Boolean(v.booleanValue);
  if ("integerValue" in v) return Number(v.integerValue);
  if ("doubleValue" in v) return Number(v.doubleValue);
  if ("stringValue" in v) return v.stringValue;
  if ("timestampValue" in v) return v.timestampValue;
  return null;
}

function decodeDoc(doc) {
  if (!doc || !doc.fields) return null;
  const out = {};
  for (const [k, v] of Object.entries(doc.fields)) {
    out[k] = fromFirestoreValue(v);
  }
  out._docId = doc.name ? doc.name.split("/").pop() : "";
  return out;
}

function isPermanentAuthError(msg) {
  const upper = String(msg || "").toUpperCase();
  return (
    upper.includes("INVALID_REFRESH_TOKEN") ||
    upper.includes("TOKEN_EXPIRED") ||
    upper.includes("USER_DISABLED") ||
    upper.includes("USER_NOT_FOUND")
  );
}

function clearLocalSession(reason = null) {
  appState.session = null;
  appState.profile = null;
  appState.webRules = [];
  appState.lockedApps = [];
  appState.devices = [];
  appState.syncError = reason;
  applySystemHostsBlocklist(false, []);
  saveState(appState);
  broadcastState();
}

async function ensureValidSession() {
  const s = appState?.session;
  if (!s || !s.uid || !s.refreshToken) return null;
  if (Date.now() < Number(s.expiresAtMs || 0) && s.idToken) return s;

  const res = await fetchWithTimeout(
    `https://securetoken.googleapis.com/v1/token?key=${encodeURIComponent(SERVER_CONFIG.apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: `grant_type=refresh_token&refresh_token=${encodeURIComponent(s.refreshToken)}`,
    }
  );
  const data = await safeJson(res);
  if (!res.ok) {
    const errMsg = data?.error?.message || "Session refresh failed";
    if (isPermanentAuthError(errMsg)) {
      clearLocalSession("Your Google session expired. Please sign in again.");
      return null;
    }
    throw new Error(errMsg);
  }
  appState.session = {
    ...s,
    idToken: data.id_token,
    refreshToken: data.refresh_token,
    expiresAtMs: Date.now() + Number(data.expires_in || 3600) * 1000 - 60_000,
  };
  saveState(appState);
  return appState.session;
}

async function fsGet(idToken, docPath) {
  const res = await fetchWithTimeout(`${firestoreDocsBase()}/${docPath}`, {
    headers: { Authorization: `Bearer ${idToken}` },
  });
  if (res.status === 404) return null;
  const data = await safeJson(res);
  if (!res.ok) throw new Error(data?.error?.message || `Cloud read failed (${res.status})`);
  return decodeDoc(data);
}

async function fsList(idToken, collectionPath) {
  const res = await fetchWithTimeout(`${firestoreDocsBase()}/${collectionPath}?pageSize=200`, {
    headers: { Authorization: `Bearer ${idToken}` },
  });
  if (res.status === 404) return [];
  const data = await safeJson(res);
  if (!res.ok) throw new Error(data?.error?.message || `Cloud list failed (${res.status})`);
  return (data.documents || []).map(decodeDoc).filter(Boolean);
}

async function fsCommit(idToken, docPath, fieldsMap, { isCreate = false, includeCreatedAt = false } = {}) {
  const url = `${firestoreDocsBase()}:commit`;
  const fullName = `projects/${SERVER_CONFIG.projectId}/databases/${SERVER_CONFIG.databaseId}/documents/${docPath}`;
  const encodedFields = {};
  const fieldPaths = [];
  for (const [k, v] of Object.entries(fieldsMap)) {
    if (v === undefined || v === null) continue;
    encodedFields[k] = toFirestoreValue(v);
    fieldPaths.push(k);
  }
  const updateTransforms = [{ fieldPath: "updatedAt", setToServerValue: "REQUEST_TIME" }];
  if (includeCreatedAt) {
    updateTransforms.push({ fieldPath: "createdAt", setToServerValue: "REQUEST_TIME" });
  }
  const writeOp = {
    update: { name: fullName, fields: encodedFields },
    updateTransforms,
  };
  if (!isCreate) {
    writeOp.updateMask = { fieldPaths };
    writeOp.currentDocument = { exists: true };
  }
  const res = await fetchWithTimeout(url, {
    method: "POST",
    headers: { Authorization: `Bearer ${idToken}`, "Content-Type": "application/json" },
    body: JSON.stringify({ writes: [writeOp] }),
  });
  const data = await safeJson(res);
  if (!res.ok) throw new Error(data?.error?.message || `Cloud update failed (${res.status})`);
  return data;
}

async function fsDelete(idToken, docPath) {
  const res = await fetchWithTimeout(`${firestoreDocsBase()}/${docPath}`, {
    method: "DELETE",
    headers: { Authorization: `Bearer ${idToken}` },
  });
  if (!res.ok && res.status !== 404) {
    const data = await safeJson(res);
    throw new Error(data?.error?.message || `Cloud delete failed (${res.status})`);
  }
}

function closeActiveOAuthServer() {
  if (activeOAuthTimer) {
    clearTimeout(activeOAuthTimer);
    activeOAuthTimer = null;
  }
  if (activeOAuthServer) {
    try {
      activeOAuthServer.close();
    } catch {
      // ignore
    }
    activeOAuthServer = null;
  }
}

function listenOnLoopback(server, preferredPort) {
  return new Promise((resolve, reject) => {
    const onError = (err) => {
      if (preferredPort !== 0 && (err.code === "EADDRINUSE" || err.code === "EACCES")) {
        server.removeListener("error", onError);
        server.once("error", reject);
        server.listen(0, "127.0.0.1", () => resolve(server.address().port));
      } else {
        reject(err);
      }
    };
    server.once("error", onError);
    server.listen(preferredPort, "127.0.0.1", () => {
      server.removeListener("error", onError);
      resolve(server.address().port);
    });
  });
}

function timingSafeEqualStrings(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const bufA = Buffer.from(a, "utf8");
  const bufB = Buffer.from(b, "utf8");
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

async function verifyFirebaseIdToken(idToken) {
  const res = await fetchWithTimeout(
    `https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=${encodeURIComponent(SERVER_CONFIG.apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ idToken }),
    }
  );
  const data = await safeJson(res);
  const user = Array.isArray(data?.users) ? data.users[0] : null;
  if (!res.ok || !user?.localId) {
    throw new Error(data?.error?.message || "Could not verify Google Sign-In token.");
  }
  return {
    uid: user.localId,
    email: user.email || "",
    displayName: user.displayName || "AmarGuard User",
  };
}

function buildOAuthBridgeHtml(authNonce) {
  const logoHtml = LOGO_DATA_URI
    ? `<img src="${LOGO_DATA_URI}" alt="AmarGuard" style="width:68px;height:68px;border-radius:18px;margin-bottom:14px;box-shadow:0 8px 24px rgba(0,0,0,0.45);" />`
    : "";
  const safeFirebaseConfig = JSON.stringify({
    apiKey: SERVER_CONFIG.apiKey,
    authDomain: `${SERVER_CONFIG.projectId}.firebaseapp.com`,
    projectId: SERVER_CONFIG.projectId,
  }).replace(/</g, "\\u003c");
  const safeNonce = JSON.stringify(authNonce).replace(/</g, "\\u003c");
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <title>AmarGuard — Sign in with Google</title>
  <style>
    body { margin:0; min-height:100vh; display:grid; place-items:center; background:radial-gradient(circle at top, #2a1810, #130d0a 65%); color:#fff7f2; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",system-ui,sans-serif; }
    .card { width:min(420px, 90vw); text-align:center; background:#1b130e; border:1px solid #3a291f; border-radius:22px; padding:32px 26px; box-shadow:0 20px 50px rgba(0,0,0,0.5); }
    h2 { margin:0 0 8px; font-size:21px; }
    p { margin:0 0 20px; color:#b59a8a; font-size:14px; line-height:1.5; }
    button { width:100%; border:none; border-radius:12px; padding:13px 18px; font-size:15px; font-weight:700; cursor:pointer; background:#e86a33; color:#fff; transition:filter 0.15s ease; }
    button:hover { filter:brightness(1.08); }
    button:disabled { opacity:0.65; cursor:default; }
    .error { color:#f87171; font-size:13px; margin-top:12px; min-height:18px; }
  </style>
</head>
<body>
  <div class="card">
    ${logoHtml}
    <h2 id="title">Sign in to AmarGuard</h2>
    <p id="msg">Use the same Google account as your AmarGuard Android app and Chrome Extension to sync your shield rules.</p>
    <button id="googleBtn" type="button">Continue with Google</button>
    <div id="err" class="error"></div>
  </div>
  <script type="module">
    import { initializeApp } from "https://www.gstatic.com/firebasejs/11.6.0/firebase-app.js";
    import { getAuth, GoogleAuthProvider, signInWithPopup, signInWithRedirect, getRedirectResult } from "https://www.gstatic.com/firebasejs/11.6.0/firebase-auth.js";

    const firebaseConfig = ${safeFirebaseConfig};
    const nonce = ${safeNonce};
    const app = initializeApp(firebaseConfig);
    const auth = getAuth(app);
    const provider = new GoogleAuthProvider();
    provider.setCustomParameters({ prompt: "select_account" });

    const btn = document.getElementById("googleBtn");
    const titleEl = document.getElementById("title");
    const msgEl = document.getElementById("msg");
    const errEl = document.getElementById("err");

    async function completeWithUser(user) {
      btn.disabled = true;
      btn.textContent = "Connecting to AmarGuard...";
      errEl.textContent = "";
      const idToken = await user.getIdToken(true);
      const refreshToken = user.refreshToken || "";
      const res = await fetch("/complete", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ nonce, idToken, refreshToken }),
      });
      const text = await res.text();
      if (!res.ok) {
        throw new Error(text || "Could not finish connecting to AmarGuard.");
      }
      titleEl.textContent = "Signed in to AmarGuard!";
      msgEl.textContent = "You can close this browser tab and return to the AmarGuard desktop app.";
      btn.style.display = "none";
    }

    // Complete automatically if returning from a redirect fallback
    getRedirectResult(auth)
      .then((result) => {
        if (result && result.user) {
          return completeWithUser(result.user);
        }
      })
      .catch((e) => {
        errEl.textContent = e?.message || "Google Sign-In failed. Please try again.";
        btn.disabled = false;
        btn.textContent = "Continue with Google";
      });

    btn.addEventListener("click", async () => {
      btn.disabled = true;
      btn.textContent = "Waiting for Google...";
      errEl.textContent = "";
      try {
        const result = await signInWithPopup(auth, provider);
        await completeWithUser(result.user);
      } catch (e) {
        if (e?.code === "auth/popup-blocked") {
          btn.textContent = "Redirecting to Google...";
          await signInWithRedirect(auth, provider);
          return;
        }
        errEl.textContent =
          e?.code === "auth/popup-closed-by-user"
            ? "Sign-in window was closed. Click below to try again."
            : (e?.message || "Google Sign-In failed. Please try again.");
        btn.disabled = false;
        btn.textContent = "Continue with Google";
      }
    });
  </script>
</body>
</html>`;
}

/**
 * Interactive Google Sign-In via a loopback localhost Firebase Auth bridge page.
 * Uses Firebase's pre-authorized auth handler (https://<projectId>.firebaseapp.com/__/auth/handler)
 * in the user's real browser, avoiding both redirect_uri_mismatch and embedded-browser OAuth blocks.
 */
async function startGoogleSignIn() {
  closeActiveOAuthServer();

  if (!SERVER_CONFIG.apiKey || !SERVER_CONFIG.projectId) {
    throw new Error("AmarGuard cloud sign-in configuration is unavailable.");
  }

  const authNonce = crypto.randomBytes(32).toString("hex");

  return new Promise((resolve, reject) => {
    let settled = false;
    const finish = (err, value) => {
      if (settled) return;
      settled = true;
      closeActiveOAuthServer();
      if (err) reject(err);
      else resolve(value);
    };

    const server = http.createServer((req, res) => {
      const reqUrl = new URL(req.url || "/", "http://localhost");

      if (reqUrl.pathname === "/auth" && req.method === "GET") {
        const suppliedNonce = reqUrl.searchParams.get("nonce") || "";
        if (!timingSafeEqualStrings(suppliedNonce, authNonce)) {
          res.writeHead(403, { "Content-Type": "text/plain; charset=utf-8" });
          res.end("Invalid sign-in session. Please click Sign in with Google in AmarGuard again.");
          return;
        }
        res.writeHead(200, {
          "Content-Type": "text/html; charset=utf-8",
          "Cache-Control": "no-store",
        });
        res.end(buildOAuthBridgeHtml(authNonce));
        return;
      }

      if (reqUrl.pathname === "/complete" && req.method === "POST") {
        let body = "";
        req.on("data", (chunk) => {
          body += chunk;
          if (body.length > 32_768) req.destroy();
        });
        req.on("end", async () => {
          try {
            const payload = JSON.parse(body || "{}");
            if (!timingSafeEqualStrings(payload.nonce, authNonce)) {
              res.writeHead(403, { "Content-Type": "text/plain; charset=utf-8" });
              res.end("Invalid sign-in session.");
              return;
            }
            const idToken = typeof payload.idToken === "string" ? payload.idToken.trim() : "";
            const refreshToken = typeof payload.refreshToken === "string" ? payload.refreshToken.trim() : "";
            if (!idToken || !refreshToken) {
              throw new Error("Missing Firebase authentication tokens. Please try again.");
            }

            // Independently verify the Firebase ID token and read authoritative account info
            const verifiedUser = await verifyFirebaseIdToken(idToken);

            appState.session = {
              uid: verifiedUser.uid,
              email: verifiedUser.email,
              displayName: verifiedUser.displayName,
              idToken,
              refreshToken,
              expiresAtMs: Date.now() + 55 * 60 * 1000,
            };
            appState.syncError = null;
            saveState(appState);

            res.writeHead(200, { "Content-Type": "text/plain; charset=utf-8" });
            res.end("OK");

            if (mainWindow && !mainWindow.isDestroyed()) {
              if (mainWindow.isMinimized()) mainWindow.restore();
              mainWindow.show();
              mainWindow.focus();
            }

            try {
              await syncFromCloud();
            } catch (syncErr) {
              appState.syncError = syncErr?.message || "Signed in, waiting for cloud sync.";
              broadcastState();
            }
            finish(null, appState.session);
          } catch (err) {
            const msg = err?.message || "Google Sign-In failed.";
            if (!res.headersSent) {
              res.writeHead(400, { "Content-Type": "text/plain; charset=utf-8" });
              res.end(msg);
            }
            finish(new Error(msg));
          }
        });
        return;
      }

      res.writeHead(404);
      res.end();
    });

    activeOAuthServer = server;
    activeOAuthTimer = setTimeout(() => {
      finish(new Error("Sign-in timed out in browser. Please click Sign in with Google again."));
    }, OAUTH_TIMEOUT_MS);

    listenOnLoopback(server, PREFERRED_OAUTH_PORT)
      .then((port) => {
        const bridgeUrl = `http://localhost:${port}/auth?nonce=${encodeURIComponent(authNonce)}`;
        return shell.openExternal(bridgeUrl);
      })
      .catch((err) => {
        finish(new Error(`Unable to open browser for Google Sign-In: ${err?.message || err}`));
      });
  });
}

function applySystemHostsBlocklist(shieldEnabled, webRules) {
  const hostsPath = CURRENT_PLATFORM.hostsPath;
  if (!hostsPath) {
    appState.hostsStatus = "Hosts blocking unavailable on this OS";
    return;
  }
  const eol = process.platform === "win32" ? "\r\n" : "\n";
  try {
    const existing = fs.readFileSync(hostsPath, "utf8");
    const stripped = existing
      .replace(new RegExp(`${HOSTS_START}[\\s\\S]*?${HOSTS_END}\\r?\\n?`, "g"), "")
      .replace(/# BEGIN SELFGUARD SYNCED BLOCKLIST[\s\S]*?# END SELFGUARD SYNCED BLOCKLIST\r?\n?/g, "")
      .trimEnd();

    let nextContent = stripped + eol;
    const enabledDomainSet = new Set();
    if (shieldEnabled) {
      for (const r of webRules || []) {
        if (!r?.enabled || String(r.ruleType).toUpperCase() !== "DOMAIN") continue;
        const d = String(r.pattern || "").trim().toLowerCase();
        if (SAFE_DOMAIN_REGEX.test(d)) enabledDomainSet.add(d);
      }

      if (enabledDomainSet.size > 0) {
        const lines = [HOSTS_START];
        for (const d of Array.from(enabledDomainSet).sort()) {
          lines.push(`0.0.0.0 ${d}`);
          if (!d.startsWith("www.")) lines.push(`0.0.0.0 www.${d}`);
        }
        lines.push(HOSTS_END);
        nextContent = `${stripped}${eol}${eol}${lines.join(eol)}${eol}`;
      }
    }

    // Only write hosts file if its content actually changed (prevents unnecessary disk/AV churn)
    if (nextContent.replace(/\r\n/g, "\n") !== existing.replace(/\r\n/g, "\n")) {
      fs.writeFileSync(hostsPath, nextContent, "utf8");
    }

    appState.hostsStatus = shieldEnabled
      ? `Synced ${enabledDomainSet.size} website rule${enabledDomainSet.size === 1 ? "" : "s"} to ${CURRENT_PLATFORM.label} hosts`
      : "Shield paused — hosts rules cleared";
  } catch {
    appState.hostsStatus = CURRENT_PLATFORM.elevateHint;
  }
}

function enforceDesktopProcessLocks() {
  if (!appState?.session?.uid) return;
  const shieldOn = appState?.profile?.shieldEnabled !== false;
  if (!shieldOn) return;
  const now = Date.now();
  const activeLocks = (appState.lockedApps || []).filter((a) => {
    if (String(a.platform).toUpperCase() !== CURRENT_PLATFORM.code) return false;
    if (!a.locked) return false;
    if (Number(a.lockedUntilMs || 0) !== 0 && Number(a.lockedUntilMs) <= now) return false;
    const id = String(a.appIdentifier || "");
    return process.platform === "win32" ? SAFE_WIN_EXE_REGEX.test(id) : SAFE_UNIX_PROC_REGEX.test(id);
  });
  if (activeLocks.length === 0) return;

  if (process.platform === "win32") {
    execFile("tasklist", ["/FO", "CSV", "/NH"], { windowsHide: true }, (err, stdout) => {
      if (err || !stdout) return;
      const runningLower = stdout.toLowerCase();
      for (const locked of activeLocks) {
        const exe = String(locked.appIdentifier).toLowerCase();
        if (runningLower.includes(`"${exe}"`)) {
          execFile("taskkill", ["/IM", exe, "/F"], { windowsHide: true }, () => {});
        }
      }
    });
    return;
  }

  for (const locked of activeLocks) {
    const procName = String(locked.appIdentifier).trim();
    execFile("pgrep", ["-ix", procName], (err, stdout) => {
      if (!err && stdout && stdout.trim().length > 0) {
        execFile("pkill", ["-9", "-ix", procName], () => {});
      }
    });
  }
}

async function performSyncFromCloud() {
  const session = await ensureValidSession();
  if (!session) return appState;
  const uid = session.uid;
  const deviceName = `${os.hostname()} (${CURRENT_PLATFORM.label})`.slice(0, 100);

  let profile = await fsGet(session.idToken, `users/${uid}`);
  if (!profile) {
    await fsCommit(
      session.idToken,
      `users/${uid}`,
      {
        userId: uid,
        displayName: (session.displayName || "AmarGuard User").slice(0, 120),
        email: session.email ? session.email.slice(0, 200) : undefined,
        shieldEnabled: true,
        blockYoutubeShorts: true,
        blockFacebookReels: true,
        blockInstagramReels: true,
        blockTiktok: true,
        blockSnapchatSpotlight: false,
        strictModeActive: false,
        masterLockUntilMs: 0,
        calmModeActive: false,
        calmModeUntilMs: 0,
        calmPreventExit: true,
        dnsFilterProfile: "CLEANBROWSING_FAMILY",
        warningThreshold: 3,
        lockdownDurationMinutes: 5,
        streakStartMs: Date.now(),
        bestStreakDays: 0,
        totalBlocksCount: 0,
        lastSyncedDeviceName: deviceName,
        lastSyncedPlatform: CURRENT_PLATFORM.code,
      },
      { isCreate: true, includeCreatedAt: true }
    );
    profile = await fsGet(session.idToken, `users/${uid}`);
  }

  const [webRules, lockedApps, devices] = await Promise.all([
    fsList(session.idToken, `users/${uid}/web_rules`),
    fsList(session.idToken, `users/${uid}/locked_apps`),
    fsList(session.idToken, `users/${uid}/devices`),
  ]);

  const existingDevice = devices.find((d) => d._docId === appState.deviceId);
  const shieldActive = profile?.shieldEnabled !== false;
  if (existingDevice) {
    await fsCommit(
      session.idToken,
      `users/${uid}/devices/${appState.deviceId}`,
      {
        deviceName,
        appVersion: app.getVersion(),
        shieldActive,
        lastSeenMs: Date.now(),
      },
      { isCreate: false }
    );
  } else {
    await fsCommit(
      session.idToken,
      `users/${uid}/devices/${appState.deviceId}`,
      {
        userId: uid,
        deviceName,
        platform: CURRENT_PLATFORM.code,
        appVersion: app.getVersion(),
        shieldActive,
        lastSeenMs: Date.now(),
      },
      { isCreate: true, includeCreatedAt: true }
    );
  }

  const updatedDevices = await fsList(session.idToken, `users/${uid}/devices`);

  appState = {
    ...appState,
    platform: CURRENT_PLATFORM,
    profile,
    webRules,
    lockedApps,
    devices: updatedDevices,
    lastSyncedAtMs: Date.now(),
    syncError: null,
  };
  applySystemHostsBlocklist(shieldActive, webRules);
  saveState(appState);
  broadcastState();
  return appState;
}

function syncFromCloud() {
  if (activeSyncPromise) return activeSyncPromise;
  activeSyncPromise = performSyncFromCloud().finally(() => {
    activeSyncPromise = null;
  });
  return activeSyncPromise;
}

function createWindow() {
  if (process.platform !== "darwin") {
    Menu.setApplicationMenu(null);
  }
  mainWindow = new BrowserWindow({
    width: 1020,
    height: 740,
    minWidth: 760,
    minHeight: 560,
    backgroundColor: "#130d0a",
    title: `AmarGuard for ${CURRENT_PLATFORM.label}`,
    icon: path.join(__dirname, "assets", "icon.png"),
    webPreferences: {
      preload: path.join(__dirname, "preload.js"),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });
  mainWindow.loadFile(path.join(__dirname, "renderer", "index.html"));
  mainWindow.on("closed", () => {
    mainWindow = null;
  });
}

function safeHandle(channel, handler) {
  ipcMain.handle(channel, async (evt, ...args) => {
    try {
      const result = await handler(evt, ...args);
      return { ok: true, state: publicState(result || appState) };
    } catch (err) {
      return {
        ok: false,
        error: err?.message || "Something went wrong. Please try again.",
        state: publicState(appState),
      };
    }
  });
}

if (gotSingleInstanceLock) {
  app.whenReady().then(() => {
    appState = loadState();
    createWindow();

    syncTimer = setInterval(() => {
      if (appState?.session?.uid) {
        syncFromCloud().catch((err) => {
          appState.syncError = err?.message || "Offline — will retry sync automatically.";
          broadcastState();
        });
      }
    }, 20_000);

    processGuardTimer = setInterval(() => {
      enforceDesktopProcessLocks();
    }, 3_000);

    if (appState.session?.uid) {
      syncFromCloud().catch((err) => {
        appState.syncError = err?.message || "Offline — using cached rules.";
        broadcastState();
      });
    }
  });

  app.on("activate", () => {
    if (BrowserWindow.getAllWindows().length === 0) {
      createWindow();
    }
  });

  app.on("window-all-closed", () => {
    closeActiveOAuthServer();
    if (syncTimer) clearInterval(syncTimer);
    if (processGuardTimer) clearInterval(processGuardTimer);
    if (process.platform !== "darwin") {
      app.quit();
    }
  });
}

safeHandle("amarguard:getState", () => appState);

safeHandle("amarguard:signIn", async () => {
  await startGoogleSignIn();
  return appState;
});

safeHandle("amarguard:signOut", () => {
  closeActiveOAuthServer();
  clearLocalSession(null);
  return appState;
});

safeHandle("amarguard:syncNow", async () => {
  if (!appState?.session?.uid) {
    throw new Error("Sign in with Google first.");
  }
  return syncFromCloud();
});

safeHandle("amarguard:toggleField", async (_evt, field, value) => {
  const allowedFields = new Set([
    "shieldEnabled",
    "blockYoutubeShorts",
    "blockInstagramReels",
    "blockFacebookReels",
    "blockTiktok",
    "blockSnapchatSpotlight",
  ]);
  if (!allowedFields.has(field)) {
    throw new Error("Unsupported protection setting.");
  }
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  await fsCommit(
    session.idToken,
    `users/${session.uid}`,
    {
      [field]: Boolean(value),
      lastSyncedDeviceName: `${os.hostname()} (${CURRENT_PLATFORM.label})`.slice(0, 100),
      lastSyncedPlatform: CURRENT_PLATFORM.code,
    },
    { isCreate: false }
  );
  return syncFromCloud();
});

safeHandle("amarguard:addWebRule", async (_evt, patternInput, ruleType = "DOMAIN") => {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  const normalizedType = ["DOMAIN", "KEYWORD", "IP_ADDRESS"].includes(String(ruleType).toUpperCase())
    ? String(ruleType).toUpperCase()
    : "DOMAIN";
  const pattern = String(patternInput || "")
    .trim()
    .toLowerCase()
    .replace(/^https?:\/\//, "")
    .replace(/^www\./, "")
    .split("/")[0]
    .split("?")[0]
    .split("#")[0];
  if (!pattern || pattern.length > 253) {
    throw new Error("Enter a valid domain (e.g. reddit.com).");
  }
  if (normalizedType === "DOMAIN" && !SAFE_DOMAIN_REGEX.test(pattern)) {
    throw new Error("Enter a valid domain name (letters, numbers, dots, and hyphens only).");
  }
  const docId = buildSafeDocId(`${normalizedType}_${pattern}`, "rule");
  const docPath = `users/${session.uid}/web_rules/${docId}`;
  const existing = await fsGet(session.idToken, docPath);
  if (existing) {
    await fsCommit(
      session.idToken,
      docPath,
      { pattern, ruleType: normalizedType, category: CURRENT_PLATFORM.label, enabled: true, lockedUntilMs: 0 },
      { isCreate: false }
    );
  } else {
    await fsCommit(
      session.idToken,
      docPath,
      {
        userId: session.uid,
        pattern,
        ruleType: normalizedType,
        category: CURRENT_PLATFORM.label,
        enabled: true,
        lockedUntilMs: 0,
        createdAtMs: Date.now(),
      },
      { isCreate: true, includeCreatedAt: true }
    );
  }
  return syncFromCloud();
});

safeHandle("amarguard:deleteWebRule", async (_evt, docId) => {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  if (!docId || typeof docId !== "string") throw new Error("Invalid rule ID.");
  await fsDelete(session.idToken, `users/${session.uid}/web_rules/${docId}`);
  return syncFromCloud();
});

safeHandle("amarguard:lockDesktopApp", async (_evt, procInput, appNameInput) => {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");

  let identifier = String(procInput || "").trim();
  if (process.platform === "win32") {
    const lower = identifier.toLowerCase();
    identifier = lower.endsWith(".exe") ? lower : `${lower}.exe`;
    if (!SAFE_WIN_EXE_REGEX.test(identifier)) {
      throw new Error("Enter a valid Windows executable name (e.g. discord.exe).");
    }
  } else {
    identifier = identifier.replace(/\.app$/i, "").trim();
    if (!SAFE_UNIX_PROC_REGEX.test(identifier)) {
      throw new Error(`Enter a valid ${CURRENT_PLATFORM.label} process name (letters, numbers, ., _, -).`);
    }
  }

  const appName = String(appNameInput || identifier.replace(/\.exe$/i, "")).trim().slice(0, 120);
  const docId = buildSafeDocId(`${CURRENT_PLATFORM.code}_${identifier}`, "app");
  const docPath = `users/${session.uid}/locked_apps/${docId}`;
  const existing = await fsGet(session.idToken, docPath);
  if (existing) {
    await fsCommit(
      session.idToken,
      docPath,
      {
        appName,
        locked: true,
        lockedUntilMs: 0,
        strictLocked: true,
        blockReinstall: false,
        unlockCooldownMinutes: 0,
      },
      { isCreate: false }
    );
  } else {
    await fsCommit(
      session.idToken,
      docPath,
      {
        userId: session.uid,
        platform: CURRENT_PLATFORM.code,
        appIdentifier: identifier,
        appName,
        locked: true,
        lockedUntilMs: 0,
        strictLocked: true,
        blockReinstall: false,
        unlockCooldownMinutes: 0,
        createdAtMs: Date.now(),
      },
      { isCreate: true, includeCreatedAt: true }
    );
  }
  return syncFromCloud();
});

safeHandle("amarguard:unlockDesktopApp", async (_evt, docId) => {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  if (!docId || typeof docId !== "string") throw new Error("Invalid app lock ID.");
  await fsDelete(session.idToken, `users/${session.uid}/locked_apps/${docId}`);
  return syncFromCloud();
});
