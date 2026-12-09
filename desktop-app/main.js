const { app, BrowserWindow, Menu, ipcMain, shell } = require("electron");
const path = require("node:path");
const fs = require("node:fs");
const os = require("node:os");
const http = require("node:http");
const crypto = require("node:crypto");
const { execFile } = require("node:child_process");
const {
  getOrCreateSigningKeyPem,
  packExtensionToCrx3,
  buildUpdateManifestXml,
} = require("./crx3-packager");
const {
  SAFE_CHROME_EXT_ID_REGEX,
  CHROME_WEB_STORE_UPDATE_URL,
  applyOrganizationExtensionPolicy,
  removeOrganizationExtensionPolicy,
  verifyOrganizationExtensionPolicy,
} = require("./extension-policy");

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
    chromeExtensionId: String(env.CWS_EXTENSION_ID || env.AMARGUARD_CHROME_EXTENSION_ID || fileCfg.chromeExtensionId || "")
      .trim()
      .toLowerCase(),
    chromeExtensionUpdateUrl: String(env.AMARGUARD_CHROME_UPDATE_URL || fileCfg.chromeExtensionUpdateUrl || "").trim(),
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
const ALLOWED_EXT_COOLDOWNS = new Set([15, 60, 360, 1440]);
const NETWORK_TIMEOUT_MS = 15_000;
const OAUTH_TIMEOUT_MS = 180_000;
const PREFERRED_OAUTH_PORT = 48155;
const EXTENSION_AUTHORITY_PORT = 48156;

let mainWindow = null;
let syncTimer = null;
let processGuardTimer = null;
let activeSyncPromise = null;
let activeOAuthServer = null;
let activeOAuthTimer = null;
let pendingExternalAuth = null;
let extensionAuthorityServer = null;
let bundledCrxCache = null;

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

const DEFAULT_LOCAL_PROFILE = {
  shieldEnabled: true,
  blockYoutubeShorts: true,
  blockInstagramReels: true,
  blockFacebookReels: true,
  blockTiktok: true,
  blockSnapchatSpotlight: false,
};

const DEFAULT_EXTENSION_LOCK = {
  enabled: false,
  extensionId: "",
  installSource: "bundled_crx",
  updateUrl: "",
  blockBypassModes: true,
  cooldownMinutes: 15,
  unlockRequestedAtMs: 0,
  unlockReadyAtMs: 0,
  policyVerified: false,
  policyBrowsers: [],
  policyStatus: "Not locked",
};

function sanitizeExtensionLock(raw) {
  if (!raw || typeof raw !== "object") return { ...DEFAULT_EXTENSION_LOCK };
  const extId = String(raw.extensionId || "").trim().toLowerCase();
  const validExtId = SAFE_CHROME_EXT_ID_REGEX.test(extId) ? extId : "";
  const mins = ALLOWED_EXT_COOLDOWNS.has(Number(raw.cooldownMinutes)) ? Number(raw.cooldownMinutes) : 15;
  const source = ["bundled_crx", "chrome_web_store", "custom_url"].includes(String(raw.installSource))
    ? String(raw.installSource)
    : "bundled_crx";
  return {
    enabled: Boolean(raw.enabled) && Boolean(validExtId),
    extensionId: validExtId,
    installSource: source,
    updateUrl: typeof raw.updateUrl === "string" ? raw.updateUrl.trim() : "",
    blockBypassModes: raw.blockBypassModes !== false,
    cooldownMinutes: mins,
    unlockRequestedAtMs: Number(raw.unlockRequestedAtMs || 0),
    unlockReadyAtMs: Number(raw.unlockReadyAtMs || 0),
    policyVerified: Boolean(raw.policyVerified),
    policyBrowsers: Array.isArray(raw.policyBrowsers) ? raw.policyBrowsers.map(String) : [],
    policyStatus: typeof raw.policyStatus === "string" ? raw.policyStatus : "Not locked",
  };
}

function defaultState() {
  return {
    platform: CURRENT_PLATFORM,
    session: null,
    localMode: false,
    deviceId: buildSafeDocId(`${CURRENT_PLATFORM.code.toLowerCase()}_${os.hostname()}_${crypto.randomUUID()}`, "dev"),
    profile: { ...DEFAULT_LOCAL_PROFILE },
    webRules: [],
    lockedApps: [],
    devices: [],
    extensionLock: { ...DEFAULT_EXTENSION_LOCK },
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
      localMode: Boolean(parsed?.localMode),
      deviceId:
        typeof parsed?.deviceId === "string" && parsed.deviceId.trim()
          ? parsed.deviceId.trim()
          : buildSafeDocId(`${CURRENT_PLATFORM.code.toLowerCase()}_${os.hostname()}_${crypto.randomUUID()}`, "dev"),
      profile:
        parsed?.profile && typeof parsed.profile === "object"
          ? { ...DEFAULT_LOCAL_PROFILE, ...parsed.profile }
          : { ...DEFAULT_LOCAL_PROFILE },
      webRules: Array.isArray(parsed?.webRules) ? parsed.webRules : [],
      lockedApps: Array.isArray(parsed?.lockedApps) ? parsed.lockedApps : [],
      devices: Array.isArray(parsed?.devices) ? parsed.devices : [],
      extensionLock: sanitizeExtensionLock(parsed?.extensionLock),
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
    localMode: Boolean(state.localMode),
    session: state.session
      ? {
          uid: state.session.uid,
          email: state.session.email || "",
          displayName: state.session.displayName || "AmarGuard User",
        }
      : null,
    deviceId: state.deviceId,
    profile: state.profile || { ...DEFAULT_LOCAL_PROFILE },
    webRules: Array.isArray(state.webRules) ? state.webRules : [],
    lockedApps: Array.isArray(state.lockedApps) ? state.lockedApps : [],
    devices: Array.isArray(state.devices) ? state.devices : [],
    extensionLock: {
      ...sanitizeExtensionLock(state.extensionLock),
      bundledExtensionAvailable: Boolean(bundledCrxCache?.crxBuffer),
      bundledExtensionId: bundledCrxCache?.extensionId || "",
      bundledUpdateUrl: `http://127.0.0.1:${EXTENSION_AUTHORITY_PORT}/updates.xml`,
      configuredCwsId: SERVER_CONFIG.chromeExtensionId || "",
      configuredCustomUpdateUrl: SERVER_CONFIG.chromeExtensionUpdateUrl || "",
    },
    pendingAuth: pendingExternalAuth
      ? {
          mode: pendingExternalAuth.mode,
          browserOpened: true,
        }
      : null,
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
  pendingExternalAuth = null;
}

function escapeHtml(text) {
  return String(text || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function sendLoopbackHtml(res, statusCode, title, subtitle, isError = false) {
  const accent = isError ? "#ef4444" : "#00d492";
  const safeTitle = escapeHtml(title);
  const safeSubtitle = escapeHtml(subtitle);
  const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>${safeTitle} — AmarGuard</title>
  <style>
    body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#130d0a;color:#fff7f2;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",system-ui,sans-serif;padding:24px;}
    .card{max-width:440px;width:100%;background:#1b130e;border:1px solid #3a291f;border-radius:20px;padding:30px;text-align:center;}
    .badge{display:inline-block;padding:6px 14px;border-radius:999px;font-size:12px;font-weight:700;color:${accent};border:1px solid ${accent};margin-bottom:14px;}
    h1{font-size:21px;margin:0 0 10px;}
    p{color:#b59a8a;font-size:14px;line-height:1.5;margin:0;}
  </style>
</head>
<body>
  <div class="card">
    <div class="badge">${isError ? "SIGN-IN ISSUE" : "AMARGUARD SYNCED"}</div>
    <h1>${safeTitle}</h1>
    <p>${safeSubtitle}</p>
  </div>
</body>
</html>`;
  res.writeHead(statusCode, {
    "Content-Type": "text/html; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'",
  });
  res.end(html);
}

function sendLoopbackJson(res, statusCode, payload) {
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
  });
  res.end(JSON.stringify(payload));
}

function extractOAuthStateFromUrl(rawUrl) {
  try {
    const parsed = new URL(rawUrl);
    return parsed.searchParams.get("state") || new URLSearchParams(parsed.hash.slice(1)).get("state") || "";
  } catch {
    return "";
  }
}

async function createFirebaseGoogleAuthUri(continueUri) {
  const res = await fetchWithTimeout(
    `https://identitytoolkit.googleapis.com/v1/accounts:createAuthUri?key=${encodeURIComponent(SERVER_CONFIG.apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        providerId: "google.com",
        continueUri,
        authFlowType: "CODE_FLOW",
        oauthScope: "openid email profile",
        customParameter: { prompt: "select_account" },
      }),
    }
  );
  const data = await safeJson(res);
  if (!res.ok || !data.authUri || !data.sessionId) {
    const err = new Error(data?.error?.message || "Could not start Google Sign-In.");
    err.firebaseCode = String(data?.error?.message || "");
    throw err;
  }
  const parsed = new URL(data.authUri);
  const host = parsed.hostname.toLowerCase();
  if (
    parsed.protocol !== "https:" ||
    !(host === "accounts.google.com" || host.endsWith(".google.com") || host.endsWith(".firebaseapp.com"))
  ) {
    throw new Error("Received an unexpected Google Sign-In URL.");
  }
  return {
    authUri: data.authUri,
    sessionId: data.sessionId,
    expectedState: extractOAuthStateFromUrl(data.authUri),
  };
}

async function signInWithFirebaseAuthCallback(requestUri, sessionId) {
  const res = await fetchWithTimeout(
    `https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=${encodeURIComponent(SERVER_CONFIG.apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        requestUri,
        sessionId,
        returnIdpCredential: true,
        returnSecureToken: true,
      }),
    }
  );
  const data = await safeJson(res);
  if (!res.ok || !data.localId || !data.idToken || !data.refreshToken) {
    throw new Error(data?.error?.message || "Firebase Google Sign-In failed");
  }
  return {
    uid: data.localId,
    email: data.email || "",
    displayName: data.displayName || data.fullName || "AmarGuard User",
    idToken: data.idToken,
    refreshToken: data.refreshToken,
    expiresAtMs: Date.now() + Number(data.expiresIn || 3600) * 1000 - 60_000,
  };
}

function startLoopbackServer(onRequest) {
  return new Promise((resolve, reject) => {
    const tryListen = (port, allowFallback) => {
      const server = http.createServer(onRequest);
      server.once("error", (err) => {
        if (allowFallback && (err.code === "EADDRINUSE" || err.code === "EACCES")) {
          tryListen(0, false);
          return;
        }
        reject(err);
      });
      server.listen(port, "127.0.0.1", () => {
        const addr = server.address();
        resolve({ server, port: addr.port });
      });
    };
    tryListen(PREFERRED_OAUTH_PORT, true);
  });
}

async function completePendingExternalAuth(candidateCallbackUrl) {
  const pending = pendingExternalAuth;
  if (!pending) {
    throw new Error("No active sign-in session. Click Sign in with Google first.");
  }
  if (pending.completing) {
    throw new Error("Sign-in is already finishing...");
  }

  let parsed;
  try {
    parsed = new URL(String(candidateCallbackUrl || "").trim());
  } catch {
    throw new Error("Paste the complete callback URL from your browser address bar.");
  }

  const allowedPrefix = pending.continueUri;
  if (!parsed.toString().startsWith(allowedPrefix)) {
    throw new Error("Callback URL does not match the active AmarGuard sign-in session.");
  }

  const fragmentParams = new URLSearchParams(parsed.hash.slice(1));
  const oauthError = parsed.searchParams.get("error") || fragmentParams.get("error");
  if (oauthError) {
    const reason =
      oauthError === "access_denied"
        ? "Google Sign-In was cancelled."
        : `Google Sign-In error: ${oauthError}`;
    pending.reject(new Error(reason));
    throw new Error(reason);
  }

  const returnedState = parsed.searchParams.get("state") || fragmentParams.get("state") || "";
  if (pending.expectedState && returnedState !== pending.expectedState) {
    throw new Error("Sign-in state mismatch. Please start a fresh Google Sign-In.");
  }

  const hasAuthCode = Boolean(parsed.searchParams.get("code") || fragmentParams.get("code"));
  if (!hasAuthCode) {
    throw new Error("Callback URL is missing the Google authorization code.");
  }

  pending.completing = true;
  try {
    const session = await signInWithFirebaseAuthCallback(parsed.toString(), pending.sessionId);
    appState.session = session;
    appState.localMode = false;
    appState.syncError = null;
    saveState(appState);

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

    pending.resolve(appState.session);
    return appState;
  } catch (err) {
    pending.completing = false;
    throw err;
  }
}

/**
 * External System Browser Google Sign-In (RFC 8252).
 * Always opens the user's real default browser (Chrome, Edge, Firefox) via shell.openExternal
 * so users never enter Google credentials inside an embedded app window.
 *
 * Tier 1: Direct loopback redirect (127.0.0.1 / localhost) when authorized on Firebase.
 * Tier 2: Firebase hosted auth handler in the user's external browser with automatic
 *         state-verified loopback handoff from the AmarGuard Chrome Extension (or manual URL paste).
 */
async function startGoogleSignIn() {
  closeActiveOAuthServer();

  if (!SERVER_CONFIG.apiKey || !SERVER_CONFIG.projectId) {
    throw new Error("AmarGuard cloud sign-in configuration is unavailable.");
  }

  const { server, port } = await startLoopbackServer(async (req, res) => {
    try {
      const reqUrl = new URL(req.url || "/", `http://127.0.0.1:${port}`);

      if (req.method === "GET" && reqUrl.pathname === "/auth/status") {
        sendLoopbackJson(res, 200, {
          app: "AmarGuardDesktop",
          awaitingCallback: Boolean(pendingExternalAuth && !pendingExternalAuth.completing),
          expectedState: pendingExternalAuth?.expectedState || "",
        });
        return;
      }

      if (req.method === "GET" && reqUrl.pathname === "/auth/callback") {
        if (!pendingExternalAuth) {
          sendLoopbackHtml(
            res,
            400,
            "Sign-In Session Expired",
            "Please return to AmarGuard and click Sign in with Google again.",
            true
          );
          return;
        }

        const forwardedUrl = reqUrl.searchParams.get("callbackUrl");
        const candidateUrl = forwardedUrl
          ? forwardedUrl
          : `${pendingExternalAuth.continueUri}${reqUrl.search || ""}`;

        try {
          await completePendingExternalAuth(candidateUrl);
          sendLoopbackHtml(
            res,
            200,
            "Signed in to AmarGuard",
            "Your Google account is now connected. You can close this browser tab and return to AmarGuard."
          );
        } catch (err) {
          sendLoopbackHtml(
            res,
            400,
            "Could Not Complete Sign-In",
            err?.message || "Please return to AmarGuard and try again.",
            true
          );
        }
        return;
      }

      sendLoopbackHtml(
        res,
        404,
        "AmarGuard Sign-In Listener",
        "Return to AmarGuard to complete Google Sign-In.",
        true
      );
    } catch {
      res.writeHead(500);
      res.end("Internal error");
    }
  });
  activeOAuthServer = server;

  // Always use Firebase's authorized auth handler URI so Google OAuth never rejects
  // with Error 400: redirect_uri_mismatch on unregistered loopback redirect URIs.
  // The user still signs in inside their real external browser, and the AmarGuard
  // Chrome Extension automatically hands the callback back to 127.0.0.1:48155
  // (with a manual copy/paste fallback if the extension isn't installed).
  const firebaseHandler = `https://${SERVER_CONFIG.projectId}.firebaseapp.com/__/auth/handler`;
  let authInit;
  try {
    authInit = await createFirebaseGoogleAuthUri(firebaseHandler);
  } catch (err) {
    closeActiveOAuthServer();
    throw err;
  }
  const continueUri = firebaseHandler;
  const mode = "external_bridge";

  return new Promise((resolve, reject) => {
    let settled = false;
    const safeResolve = (val) => {
      if (settled) return;
      settled = true;
      closeActiveOAuthServer();
      broadcastState();
      resolve(val);
    };
    const safeReject = (err) => {
      if (settled) return;
      settled = true;
      closeActiveOAuthServer();
      broadcastState();
      reject(err);
    };

    pendingExternalAuth = {
      sessionId: authInit.sessionId,
      expectedState: authInit.expectedState,
      continueUri,
      mode,
      completing: false,
      resolve: safeResolve,
      reject: safeReject,
    };
    broadcastState();

    activeOAuthTimer = setTimeout(() => {
      safeReject(new Error("Sign-in timed out. Please click Sign in with Google again."));
    }, OAUTH_TIMEOUT_MS);

    shell.openExternal(authInit.authUri).catch((err) => {
      safeReject(new Error(`Could not open your default browser: ${err?.message || err}`));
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
  if (!appState?.session?.uid && !appState?.localMode) return;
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

function resolveBundledExtensionDir() {
  const candidates = [
    process.resourcesPath ? path.join(process.resourcesPath, "chrome-extension") : "",
    path.join(__dirname, "bundled-extension"),
    path.join(__dirname, "..", "chrome-extension"),
  ].filter(Boolean);
  for (const dir of candidates) {
    try {
      if (fs.existsSync(path.join(dir, "manifest.json"))) {
        return dir;
      }
    } catch {
      // continue
    }
  }
  return null;
}

function ensureBundledCrx3() {
  if (bundledCrxCache?.crxBuffer) return bundledCrxCache;
  const extDir = resolveBundledExtensionDir();
  if (!extDir) return null;
  try {
    const keyPath = path.join(app.getPath("userData"), "amarguard-chrome-signing-key.pem");
    const privateKeyPem = getOrCreateSigningKeyPem(keyPath);
    const packed = packExtensionToCrx3(extDir, privateKeyPem);
    const crxUrl = `http://127.0.0.1:${EXTENSION_AUTHORITY_PORT}/amarguard-extension.crx`;
    const updatesXml = buildUpdateManifestXml(packed.extensionId, crxUrl, packed.version);
    bundledCrxCache = {
      ...packed,
      updatesXml,
      updateUrl: `http://127.0.0.1:${EXTENSION_AUTHORITY_PORT}/updates.xml`,
    };
    return bundledCrxCache;
  } catch (err) {
    console.warn("Could not pack bundled Chrome extension CRX3:", err?.message || err);
    return null;
  }
}

function startExtensionAuthorityServer() {
  if (extensionAuthorityServer) return;
  const server = http.createServer((req, res) => {
    try {
      const reqUrl = new URL(req.url || "/", `http://127.0.0.1:${EXTENSION_AUTHORITY_PORT}`);
      if (req.method === "GET" && reqUrl.pathname === "/policy/status") {
        const lock = sanitizeExtensionLock(appState?.extensionLock);
        const now = Date.now();
        sendLoopbackJson(res, 200, {
          app: "AmarGuardDesktop",
          managedLockEnabled: lock.enabled,
          extensionId: lock.extensionId,
          installSource: lock.installSource,
          uninstallAllowed: !lock.enabled,
          unlockReadyAtMs: lock.unlockReadyAtMs,
          cooldownMinutes: lock.cooldownMinutes,
          policyVerified: lock.policyVerified,
          serverTimeMs: now,
        });
        return;
      }

      if (req.method === "GET" && reqUrl.pathname === "/updates.xml") {
        const packed = ensureBundledCrx3();
        if (!packed) {
          res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
          res.end("Bundled AmarGuard CRX3 package unavailable.");
          return;
        }
        res.writeHead(200, {
          "Content-Type": "application/xml; charset=utf-8",
          "Cache-Control": "no-store",
        });
        res.end(packed.updatesXml);
        return;
      }

      if (req.method === "GET" && reqUrl.pathname === "/amarguard-extension.crx") {
        const packed = ensureBundledCrx3();
        if (!packed) {
          res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
          res.end("Bundled AmarGuard CRX3 binary unavailable.");
          return;
        }
        res.writeHead(200, {
          "Content-Type": "application/x-chrome-extension",
          "Content-Length": packed.crxBuffer.length,
          "Cache-Control": "no-store",
        });
        res.end(packed.crxBuffer);
        return;
      }

      res.writeHead(404, { "Content-Type": "text/plain; charset=utf-8" });
      res.end("Not found");
    } catch {
      res.writeHead(500, { "Content-Type": "text/plain; charset=utf-8" });
      res.end("Internal error");
    }
  });
  server.on("error", (err) => {
    console.warn("Extension authority/update server could not bind:", err?.message || err);
  });
  server.listen(EXTENSION_AUTHORITY_PORT, "127.0.0.1");
  extensionAuthorityServer = server;
}

function closeExtensionAuthorityServer() {
  if (extensionAuthorityServer) {
    try {
      extensionAuthorityServer.close();
    } catch {
      // ignore
    }
    extensionAuthorityServer = null;
  }
}

async function refreshExtensionPolicyVerification() {
  const current = sanitizeExtensionLock(appState?.extensionLock);
  if (!current.extensionId) return current;
  try {
    const check = await verifyOrganizationExtensionPolicy(current.extensionId);
    appState.extensionLock = {
      ...current,
      policyVerified: check.verified,
      policyBrowsers: check.browsers,
      policyStatus: check.verified
        ? check.detail
        : current.enabled
          ? check.detail
          : current.policyStatus,
    };
    saveState(appState);
    broadcastState();
    return appState.extensionLock;
  } catch {
    return current;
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
    ensureBundledCrx3();
    startExtensionAuthorityServer();
    createWindow();

    if (appState.extensionLock?.enabled) {
      refreshExtensionPolicyVerification().catch(() => {});
    }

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
    closeExtensionAuthorityServer();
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

safeHandle("amarguard:completeExternalSignIn", async (_evt, callbackUrl) => {
  await completePendingExternalAuth(callbackUrl);
  return appState;
});

safeHandle("amarguard:cancelSignIn", () => {
  if (pendingExternalAuth) {
    pendingExternalAuth.reject(new Error("Google Sign-In was cancelled."));
  } else {
    closeActiveOAuthServer();
    broadcastState();
  }
  return appState;
});

safeHandle("amarguard:skipSignIn", () => {
  closeActiveOAuthServer();
  appState.localMode = true;
  appState.profile = { ...DEFAULT_LOCAL_PROFILE, ...(appState.profile || {}) };
  appState.syncError = null;
  applySystemHostsBlocklist(appState.profile.shieldEnabled !== false, appState.webRules || []);
  saveState(appState);
  broadcastState();
  return appState;
});

safeHandle("amarguard:openSignIn", () => {
  appState.localMode = false;
  appState.syncError = null;
  saveState(appState);
  broadcastState();
  return appState;
});

safeHandle("amarguard:signOut", () => {
  closeActiveOAuthServer();
  appState.localMode = false;
  clearLocalSession(null);
  return appState;
});

safeHandle("amarguard:syncNow", async () => {
  if (!appState?.session?.uid) {
    throw new Error("Sign in with Google first to sync across devices.");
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
  if (!session) {
    if (!appState.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    appState.profile = { ...DEFAULT_LOCAL_PROFILE, ...(appState.profile || {}), [field]: Boolean(value) };
    applySystemHostsBlocklist(appState.profile.shieldEnabled !== false, appState.webRules || []);
    saveState(appState);
    broadcastState();
    return appState;
  }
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

  const session = await ensureValidSession();
  if (!session) {
    if (!appState.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    const nextRules = (appState.webRules || []).filter((r) => r._docId !== docId);
    nextRules.unshift({
      _docId: docId,
      pattern,
      ruleType: normalizedType,
      category: CURRENT_PLATFORM.label,
      enabled: true,
      lockedUntilMs: 0,
      createdAtMs: Date.now(),
    });
    appState.webRules = nextRules;
    applySystemHostsBlocklist(appState.profile?.shieldEnabled !== false, appState.webRules);
    saveState(appState);
    broadcastState();
    return appState;
  }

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
  if (!docId || typeof docId !== "string") throw new Error("Invalid rule ID.");
  const session = await ensureValidSession();
  if (!session) {
    if (!appState.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    appState.webRules = (appState.webRules || []).filter((r) => r._docId !== docId);
    applySystemHostsBlocklist(appState.profile?.shieldEnabled !== false, appState.webRules);
    saveState(appState);
    broadcastState();
    return appState;
  }
  await fsDelete(session.idToken, `users/${session.uid}/web_rules/${docId}`);
  return syncFromCloud();
});

safeHandle("amarguard:lockDesktopApp", async (_evt, procInput, appNameInput) => {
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

  const session = await ensureValidSession();
  if (!session) {
    if (!appState.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    const nextLocked = (appState.lockedApps || []).filter((a) => a._docId !== docId);
    nextLocked.unshift({
      _docId: docId,
      platform: CURRENT_PLATFORM.code,
      appIdentifier: identifier,
      appName,
      locked: true,
      lockedUntilMs: 0,
      strictLocked: true,
      blockReinstall: false,
      unlockCooldownMinutes: 0,
      createdAtMs: Date.now(),
    });
    appState.lockedApps = nextLocked;
    saveState(appState);
    broadcastState();
    return appState;
  }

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
  if (!docId || typeof docId !== "string") throw new Error("Invalid app lock ID.");
  const session = await ensureValidSession();
  if (!session) {
    if (!appState.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    appState.lockedApps = (appState.lockedApps || []).filter((a) => a._docId !== docId);
    saveState(appState);
    broadcastState();
    return appState;
  }
  await fsDelete(session.idToken, `users/${session.uid}/locked_apps/${docId}`);
  return syncFromCloud();
});

safeHandle("amarguard:lockExtension", async (_evt, extensionIdInput, cooldownMinutesInput, options = {}) => {
  const mins = ALLOWED_EXT_COOLDOWNS.has(Number(cooldownMinutesInput))
    ? Number(cooldownMinutesInput)
    : 15;
  const current = sanitizeExtensionLock(appState.extensionLock);
  if (current.enabled && mins < current.cooldownMinutes) {
    throw new Error("Cannot shorten the uninstall timer while extension lock is active.");
  }

  const blockBypassModes = options?.blockBypassModes !== false;
  const requestedSource = String(options?.installSource || "").trim();
  const customUrlInput = String(options?.customUpdateUrl || "").trim();
  let extId = String(extensionIdInput || "").trim().toLowerCase();
  let installSource = requestedSource;
  let updateUrl = CHROME_WEB_STORE_UPDATE_URL;

  if (installSource === "bundled_crx" || (!installSource && !extId)) {
    const packed = ensureBundledCrx3();
    if (!packed) {
      throw new Error(
        "Bundled Chrome Extension files were not found. Enter a Chrome Web Store Extension ID instead."
      );
    }
    startExtensionAuthorityServer();
    installSource = "bundled_crx";
    extId = packed.extensionId;
    updateUrl = packed.updateUrl;
  } else if (installSource === "custom_url" || customUrlInput) {
    if (!SAFE_CHROME_EXT_ID_REGEX.test(extId)) {
      throw new Error("Enter the 32-character Chrome Extension ID matching your signed CRX3 package.");
    }
    if (!/^https?:\/\//i.test(customUrlInput)) {
      throw new Error("Enter a valid HTTPS (or local HTTP) updates.xml manifest URL.");
    }
    installSource = "custom_url";
    updateUrl = customUrlInput;
  } else {
    installSource = "chrome_web_store";
    if (!extId && SERVER_CONFIG.chromeExtensionId) {
      extId = SERVER_CONFIG.chromeExtensionId;
    }
    if (!SAFE_CHROME_EXT_ID_REGEX.test(extId)) {
      throw new Error(
        "Enter the 32-character Chrome Web Store Extension ID, or choose Bundled Enterprise CRX3."
      );
    }
    updateUrl = CHROME_WEB_STORE_UPDATE_URL;
  }

  const applied = await applyOrganizationExtensionPolicy({
    extensionId: extId,
    updateUrl,
    blockBypassModes,
  });
  const verification = await verifyOrganizationExtensionPolicy(extId);

  appState.extensionLock = {
    enabled: true,
    extensionId: extId,
    installSource,
    updateUrl,
    blockBypassModes,
    cooldownMinutes: mins,
    unlockRequestedAtMs: 0,
    unlockReadyAtMs: 0,
    policyVerified: verification.verified,
    policyBrowsers: verification.browsers,
    policyStatus: applied.message,
  };
  saveState(appState);
  broadcastState();
  return appState;
});

safeHandle("amarguard:repairExtensionPolicy", async () => {
  const current = sanitizeExtensionLock(appState.extensionLock);
  if (!current.enabled || !current.extensionId) {
    throw new Error("Extension organization lock is not active yet.");
  }
  let updateUrl = current.updateUrl || CHROME_WEB_STORE_UPDATE_URL;
  if (current.installSource === "bundled_crx") {
    const packed = ensureBundledCrx3();
    if (packed) {
      startExtensionAuthorityServer();
      updateUrl = packed.updateUrl;
    }
  }
  const applied = await applyOrganizationExtensionPolicy({
    extensionId: current.extensionId,
    updateUrl,
    blockBypassModes: current.blockBypassModes,
  });
  const verification = await verifyOrganizationExtensionPolicy(current.extensionId);
  appState.extensionLock = {
    ...current,
    updateUrl,
    policyVerified: verification.verified,
    policyBrowsers: verification.browsers,
    policyStatus: applied.message,
  };
  saveState(appState);
  broadcastState();
  return appState;
});

safeHandle("amarguard:verifyExtensionPolicy", async () => {
  await refreshExtensionPolicyVerification();
  return appState;
});

safeHandle("amarguard:requestExtensionUnlock", () => {
  const current = sanitizeExtensionLock(appState.extensionLock);
  if (!current.enabled) {
    throw new Error("Chrome extension uninstall lock is not active.");
  }
  const now = Date.now();
  if (current.unlockReadyAtMs > now) {
    return appState;
  }
  const durationMs = current.cooldownMinutes * 60 * 1000;
  appState.extensionLock = {
    ...current,
    unlockRequestedAtMs: now,
    unlockReadyAtMs: now + durationMs,
  };
  saveState(appState);
  broadcastState();
  return appState;
});

safeHandle("amarguard:cancelExtensionUnlock", () => {
  const current = sanitizeExtensionLock(appState.extensionLock);
  appState.extensionLock = {
    ...current,
    unlockRequestedAtMs: 0,
    unlockReadyAtMs: 0,
  };
  saveState(appState);
  broadcastState();
  return appState;
});

safeHandle("amarguard:approveExtensionUninstall", async () => {
  const current = sanitizeExtensionLock(appState.extensionLock);
  if (!current.enabled) {
    return appState;
  }
  const now = Date.now();
  if (!current.unlockReadyAtMs || now < current.unlockReadyAtMs) {
    const minsLeft = current.unlockReadyAtMs
      ? Math.max(1, Math.ceil((current.unlockReadyAtMs - now) / 60000))
      : current.cooldownMinutes;
    throw new Error(`Uninstall cannot be approved yet. Wait ${minsLeft} min for the timer to finish.`);
  }
  const removed = await removeOrganizationExtensionPolicy(current.extensionId);
  const verification = await verifyOrganizationExtensionPolicy(current.extensionId);
  appState.extensionLock = {
    ...current,
    enabled: false,
    unlockRequestedAtMs: 0,
    unlockReadyAtMs: 0,
    policyVerified: verification.verified,
    policyBrowsers: verification.browsers,
    policyStatus: removed.message,
  };
  saveState(appState);
  broadcastState();
  return appState;
});

