const { app, BrowserWindow, ipcMain, shell } = require("electron");
const path = require("node:path");
const fs = require("node:fs");
const os = require("node:os");
const http = require("node:http");
const crypto = require("node:crypto");
const { execFile } = require("node:child_process");

const DEFAULT_CONFIG = {
  projectId: "gen-lang-client-0498950922",
  databaseId: "ai-studio-android-selfguar-0ef93a61-639b-4481-9c31-25c5d7b985ea",
  apiKey: "",
  oauthClientId: "215267101570-9q18odt4vh0ja57ci5d5tl2cd8aqk9al.apps.googleusercontent.com",
};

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

let mainWindow = null;
let syncTimer = null;
let processGuardTimer = null;

function stateFilePath() {
  return path.join(app.getPath("userData"), "amarguard-state.json");
}

function loadState() {
  try {
    const raw = fs.readFileSync(stateFilePath(), "utf8");
    const parsed = JSON.parse(raw);
    return {
      platform: CURRENT_PLATFORM,
      config: { ...DEFAULT_CONFIG, ...(parsed.config || {}) },
      session: parsed.session || null,
      deviceId:
        parsed.deviceId ||
        buildSafeDocId(`${CURRENT_PLATFORM.code.toLowerCase()}_${os.hostname()}_${crypto.randomUUID()}`, "dev"),
      profile: parsed.profile || null,
      webRules: parsed.webRules || [],
      lockedApps: parsed.lockedApps || [],
      devices: parsed.devices || [],
      lastSyncedAtMs: parsed.lastSyncedAtMs || 0,
      hostsStatus: parsed.hostsStatus || "Ready",
    };
  } catch {
    const initial = {
      platform: CURRENT_PLATFORM,
      config: { ...DEFAULT_CONFIG },
      session: null,
      deviceId: buildSafeDocId(`${CURRENT_PLATFORM.code.toLowerCase()}_${os.hostname()}_${crypto.randomUUID()}`, "dev"),
      profile: null,
      webRules: [],
      lockedApps: [],
      devices: [],
      lastSyncedAtMs: 0,
      hostsStatus: "Ready",
    };
    saveState(initial);
    return initial;
  }
}

function saveState(nextState) {
  try {
    fs.mkdirSync(path.dirname(stateFilePath()), { recursive: true });
    fs.writeFileSync(stateFilePath(), JSON.stringify(nextState, null, 2), "utf8");
  } catch (err) {
    console.error("Failed to persist AmarGuard state:", err);
  }
}

let appState = null;

function broadcastState() {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send("amarguard:state", appState);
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

function firestoreDocsBase(cfg) {
  return `https://firestore.googleapis.com/v1/projects/${encodeURIComponent(cfg.projectId)}/databases/${encodeURIComponent(cfg.databaseId)}/documents`;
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

async function ensureValidSession() {
  const s = appState.session;
  const cfg = appState.config;
  if (!s || !s.uid || !s.refreshToken || !cfg.apiKey) return null;
  if (Date.now() < (s.expiresAtMs || 0)) return s;

  const res = await fetch(
    `https://securetoken.googleapis.com/v1/token?key=${encodeURIComponent(cfg.apiKey)}`,
    {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: `grant_type=refresh_token&refresh_token=${encodeURIComponent(s.refreshToken)}`,
    }
  );
  const data = await res.json();
  if (!res.ok) throw new Error(data?.error?.message || "Session refresh failed");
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
  const res = await fetch(`${firestoreDocsBase(appState.config)}/${docPath}`, {
    headers: { Authorization: `Bearer ${idToken}` },
  });
  if (res.status === 404) return null;
  const data = await res.json();
  if (!res.ok) throw new Error(data?.error?.message || `Firestore GET failed (${res.status})`);
  return decodeDoc(data);
}

async function fsList(idToken, collectionPath) {
  const res = await fetch(`${firestoreDocsBase(appState.config)}/${collectionPath}?pageSize=200`, {
    headers: { Authorization: `Bearer ${idToken}` },
  });
  if (res.status === 404) return [];
  const data = await res.json();
  if (!res.ok) throw new Error(data?.error?.message || `Firestore LIST failed (${res.status})`);
  return (data.documents || []).map(decodeDoc).filter(Boolean);
}

async function fsCommit(idToken, docPath, fieldsMap, { isCreate = false, includeCreatedAt = false } = {}) {
  const cfg = appState.config;
  const url = `${firestoreDocsBase(cfg)}:commit`;
  const fullName = `projects/${cfg.projectId}/databases/${cfg.databaseId}/documents/${docPath}`;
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
  const res = await fetch(url, {
    method: "POST",
    headers: { Authorization: `Bearer ${idToken}`, "Content-Type": "application/json" },
    body: JSON.stringify({ writes: [writeOp] }),
  });
  const data = await res.json();
  if (!res.ok) throw new Error(data?.error?.message || `Firestore commit failed (${res.status})`);
  return data;
}

async function fsDelete(idToken, docPath) {
  const res = await fetch(`${firestoreDocsBase(appState.config)}/${docPath}`, {
    method: "DELETE",
    headers: { Authorization: `Bearer ${idToken}` },
  });
  if (!res.ok && res.status !== 404) {
    const data = await res.json().catch(() => ({}));
    throw new Error(data?.error?.message || `Firestore DELETE failed (${res.status})`);
  }
}

/**
 * Interactive Google Sign-In via loopback HTTP callback server on 127.0.0.1.
 */
async function startGoogleSignIn() {
  const cfg = appState.config;
  if (!cfg.apiKey || !cfg.oauthClientId) {
    throw new Error("Configure Firebase Web API Key and Google OAuth Client ID first.");
  }

  return new Promise((resolve, reject) => {
    const server = http.createServer((req, res) => {
      if (req.url && req.url.startsWith("/callback")) {
        res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
        res.end(`<!doctype html><html><body style="font-family:system-ui,sans-serif;background:#130d0a;color:#fff;display:grid;place-items:center;height:100vh">
          <div><h2>Completing AmarGuard Sign-In...</h2><p>You can close this tab once finished.</p></div>
          <script>
            const params = new URLSearchParams(window.location.hash.slice(1));
            const idToken = params.get("id_token");
            fetch("/token", { method: "POST", headers: {"Content-Type":"application/json"}, body: JSON.stringify({ idToken }) })
              .then(() => { document.body.innerHTML = "<h2>Signed in to AmarGuard! Return to the desktop app.</h2>"; });
          </script></body></html>`);
        return;
      }

      if (req.url === "/token" && req.method === "POST") {
        let body = "";
        req.on("data", (chunk) => (body += chunk));
        req.on("end", async () => {
          try {
            const { idToken: googleIdToken } = JSON.parse(body || "{}");
            if (!googleIdToken) throw new Error("Missing Google ID token.");
            const port = server.address().port;
            const requestUri = `http://127.0.0.1:${port}/callback`;
            const authRes = await fetch(
              `https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=${encodeURIComponent(cfg.apiKey)}`,
              {
                method: "POST",
                headers: { "Content-Type": "application/json" },
                body: JSON.stringify({
                  postBody: `id_token=${encodeURIComponent(googleIdToken)}&providerId=google.com`,
                  requestUri,
                  returnIdpCredential: true,
                  returnSecureToken: true,
                }),
              }
            );
            const data = await authRes.json();
            if (!authRes.ok) throw new Error(data?.error?.message || "Firebase Google Sign-In failed");

            appState.session = {
              uid: data.localId,
              email: data.email || "",
              displayName: data.displayName || data.fullName || "AmarGuard User",
              idToken: data.idToken,
              refreshToken: data.refreshToken,
              expiresAtMs: Date.now() + Number(data.expiresIn || 3600) * 1000 - 60_000,
            };
            saveState(appState);
            res.writeHead(200);
            res.end("OK");
            server.close();
            await syncFromCloud();
            resolve(appState.session);
          } catch (err) {
            res.writeHead(400);
            res.end("Error");
            server.close();
            reject(err);
          }
        });
        return;
      }

      res.writeHead(404);
      res.end();
    });

    server.listen(0, "127.0.0.1", () => {
      const port = server.address().port;
      const redirectUri = `http://127.0.0.1:${port}/callback`;
      const url = new URL("https://accounts.google.com/o/oauth2/v2/auth");
      url.searchParams.set("client_id", cfg.oauthClientId);
      url.searchParams.set("response_type", "id_token");
      url.searchParams.set("redirect_uri", redirectUri);
      url.searchParams.set("scope", "openid email profile");
      url.searchParams.set("nonce", crypto.randomUUID());
      url.searchParams.set("prompt", "select_account");
      shell.openExternal(url.toString());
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
    if (shieldEnabled) {
      const domains = (webRules || [])
        .filter((r) => r.enabled && String(r.ruleType).toUpperCase() === "DOMAIN")
        .map((r) => String(r.pattern || "").trim().toLowerCase())
        .filter((d) => SAFE_DOMAIN_REGEX.test(d));

      if (domains.length > 0) {
        const lines = [HOSTS_START];
        for (const d of domains) {
          lines.push(`0.0.0.0 ${d}`);
          if (!d.startsWith("www.")) lines.push(`0.0.0.0 www.${d}`);
        }
        lines.push(HOSTS_END);
        nextContent = `${stripped}${eol}${eol}${lines.join(eol)}${eol}`;
      }
    }
    fs.writeFileSync(hostsPath, nextContent, "utf8");
    appState.hostsStatus = shieldEnabled
      ? `Synced ${(webRules || []).filter((r) => r.enabled).length} rules to ${CURRENT_PLATFORM.label} hosts`
      : "Shield paused — hosts rules cleared";
  } catch {
    appState.hostsStatus = CURRENT_PLATFORM.elevateHint;
  }
}

function enforceDesktopProcessLocks() {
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
    execFile("tasklist", ["/FO", "CSV", "/NH"], (err, stdout) => {
      if (err || !stdout) return;
      const runningLower = stdout.toLowerCase();
      for (const locked of activeLocks) {
        const exe = String(locked.appIdentifier).toLowerCase();
        if (runningLower.includes(`"${exe}"`)) {
          execFile("taskkill", ["/IM", exe, "/F"], () => {});
        }
      }
    });
    return;
  }

  // macOS & Linux safe process check + termination via pgrep / pkill (no shell)
  for (const locked of activeLocks) {
    const procName = String(locked.appIdentifier).trim();
    execFile("pgrep", ["-ix", procName], (err, stdout) => {
      if (!err && stdout && stdout.trim().length > 0) {
        execFile("pkill", ["-9", "-ix", procName], () => {});
      }
    });
  }
}

async function syncFromCloud() {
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

  appState = {
    ...appState,
    platform: CURRENT_PLATFORM,
    profile,
    webRules,
    lockedApps,
    devices: await fsList(session.idToken, `users/${uid}/devices`),
    lastSyncedAtMs: Date.now(),
  };
  applySystemHostsBlocklist(shieldActive, webRules);
  saveState(appState);
  broadcastState();
  return appState;
}

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1000,
    height: 720,
    minWidth: 760,
    minHeight: 560,
    backgroundColor: "#130d0a",
    title: `AmarGuard for ${CURRENT_PLATFORM.label}`,
    icon: path.join(__dirname, "assets", "icon.png"),
    webPreferences: {
      preload: path.join(__dirname, "preload.js"),
      contextIsolation: true,
      nodeIntegration: false,
    },
  });
  mainWindow.loadFile(path.join(__dirname, "renderer", "index.html"));
}

app.whenReady().then(() => {
  appState = loadState();
  createWindow();

  syncTimer = setInterval(() => {
    syncFromCloud().catch(() => {});
  }, 20_000);

  processGuardTimer = setInterval(() => {
    enforceDesktopProcessLocks();
  }, 3_000);

  if (appState.session) {
    syncFromCloud().catch(() => {});
  }
});

app.on("window-all-closed", () => {
  if (syncTimer) clearInterval(syncTimer);
  if (processGuardTimer) clearInterval(processGuardTimer);
  app.quit();
});

ipcMain.handle("amarguard:getState", () => appState);

ipcMain.handle("amarguard:saveConfig", (_evt, nextCfg) => {
  appState.config = { ...appState.config, ...nextCfg };
  saveState(appState);
  broadcastState();
  return appState;
});

ipcMain.handle("amarguard:signIn", async () => {
  await startGoogleSignIn();
  return appState;
});

ipcMain.handle("amarguard:signOut", () => {
  appState.session = null;
  appState.profile = null;
  appState.webRules = [];
  appState.lockedApps = [];
  appState.devices = [];
  applySystemHostsBlocklist(false, []);
  saveState(appState);
  broadcastState();
  return appState;
});

ipcMain.handle("amarguard:syncNow", () => syncFromCloud());

ipcMain.handle("amarguard:toggleField", async (_evt, field, value) => {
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

ipcMain.handle("amarguard:addWebRule", async (_evt, patternInput, ruleType = "DOMAIN") => {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  const pattern = String(patternInput || "")
    .trim()
    .toLowerCase()
    .replace(/^https?:\/\//, "")
    .replace(/^www\./, "")
    .split("/")[0];
  if (!pattern) throw new Error("Enter a valid domain or keyword.");
  const docId = buildSafeDocId(`${ruleType}_${pattern}`, "rule");
  const docPath = `users/${session.uid}/web_rules/${docId}`;
  const existing = await fsGet(session.idToken, docPath);
  if (existing) {
    await fsCommit(
      session.idToken,
      docPath,
      { pattern, ruleType, category: CURRENT_PLATFORM.label, enabled: true, lockedUntilMs: 0 },
      { isCreate: false }
    );
  } else {
    await fsCommit(
      session.idToken,
      docPath,
      {
        userId: session.uid,
        pattern,
        ruleType,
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

ipcMain.handle("amarguard:deleteWebRule", async (_evt, docId) => {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  await fsDelete(session.idToken, `users/${session.uid}/web_rules/${docId}`);
  return syncFromCloud();
});

ipcMain.handle("amarguard:lockDesktopApp", async (_evt, procInput, appNameInput) => {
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

ipcMain.handle("amarguard:unlockDesktopApp", async (_evt, docId) => {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  await fsDelete(session.idToken, `users/${session.uid}/locked_apps/${docId}`);
  return syncFromCloud();
});
