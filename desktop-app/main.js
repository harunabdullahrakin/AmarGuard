const { app, BrowserWindow, Menu, ipcMain, shell, dialog } = require("electron");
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
    resendApiKey: String(env.AMARGUARD_RESEND_API_KEY || fileCfg.resendApiKey || "").trim(),
    emailFrom: String(env.AMARGUARD_EMAIL_FROM || fileCfg.emailFrom || "AmarGuard Emergency <onboarding@resend.dev>").trim(),
    emailWebhookUrl: String(env.AMARGUARD_EMAIL_WEBHOOK_URL || fileCfg.emailWebhookUrl || "").trim(),
    githubRepo: String(env.AMARGUARD_GITHUB_REPO || fileCfg.githubRepo || "harunabdullahrakin/selfguard")
      .trim()
      .replace(/^https?:\/\/github\.com\//i, "")
      .replace(/\.git$/i, "")
      .replace(/^\/+|\/+$/g, ""),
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
const SAFE_IPV4_REGEX = /^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$/;
const SAFE_EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
const ALLOWED_EXT_COOLDOWNS = new Set([15, 60, 360, 1440]);
const ALLOWED_DNS_PROFILES = new Set(["CLEANBROWSING_FAMILY", "CLOUDFLARE_FAMILY", "ADGUARD_FAMILY", "CUSTOM_ONLY"]);
const ALLOWED_VISUAL_MODES = new Set(["BLUR_AND_BLOCK", "BLUR_ONLY", "STRICT_BLOCK"]);
const ALLOWED_VISUAL_SENSITIVITY = new Set(["LOW", "BALANCED", "HIGH"]);
const WHATSAPP_CLEANUP_EMAIL = "harunabdullahrakin@gmail.com";
const EMERGENCY_CODE_TTL_MS = 15 * 60 * 1000;
const EMERGENCY_MAX_ATTEMPTS = 5;
const DEVICE_ONLINE_WINDOW_MS = 180_000;
const BUILTIN_NUDE_DOMAINS = [
  "pornhub.com",
  "xvideos.com",
  "xnxx.com",
  "xhamster.com",
  "redtube.com",
  "youporn.com",
  "spankbang.com",
  "onlyfans.com",
  "chaturbate.com",
  "stripchat.com",
  "bongacams.com",
  "livejasmin.com",
  "rule34.xxx",
  "nhentai.net",
  "eporner.com",
  "tube8.com",
  "beeg.com",
  "brazzers.com",
  "hentaihaven.xxx",
  "hanime.tv",
];
const NETWORK_TIMEOUT_MS = 15_000;
const OAUTH_TIMEOUT_MS = 180_000;
const PREFERRED_OAUTH_PORT = 48155;
const EXTENSION_AUTHORITY_PORT = 48156;

let mainWindow = null;
let syncTimer = null;
let processGuardTimer = null;
let lastAppliedBlockingState = null;
let activeSyncPromise = null;
let activeOAuthServer = null;
let activeOAuthTimer = null;
let pendingExternalAuth = null;
let extensionAuthorityServer = null;
let bundledCrxCache = null;
let updateCheckTimer = null;
let updateState = {
  checking: false,
  available: false,
  currentVersion: app.getVersion(),
  latestVersion: "",
  releaseName: "",
  releaseNotes: "",
  releaseUrl: "",
  assetName: "",
  assetUrl: "",
  assetSize: 0,
  downloading: false,
  downloadProgress: 0,
  downloadedPath: "",
  downloadedVersion: "",
  readyToInstall: false,
  promptedVersion: "",
  error: "",
  lastCheckedAtMs: 0,
  dismissedVersion: "",
};
let activeUpdateDownloadPromise = null;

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
  blockNudeContent: true,
  blockSemiNudeContent: true,
  visualShieldMode: "BLUR_AND_BLOCK",
  visualSensitivity: "BALANCED",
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
  accountabilityPartnerName: "",
  accountabilityPartnerContact: "",
  parentEmergencyEmail: "",
  parentEmergencyEmailLocked: false,
  emergencyUnlockCodeHash: "",
  emergencyUnlockSalt: "",
  emergencyUnlockExpiresAtMs: 0,
  emergencyUnlockAttempts: 0,
  scheduleEnabled: false,
  scheduleStartMinutes: 22 * 60,
  scheduleEndMinutes: 6 * 60,
  scheduleDaysMask: 127,
  scheduleTimeZoneId: "",
  scheduleBlockOnlyDuringWindow: true,
};

function maskEmailAddress(email) {
  const clean = String(email || "").trim();
  const at = clean.indexOf("@");
  if (at <= 0 || at === clean.length - 1) return "";
  const local = clean.slice(0, at);
  const domain = clean.slice(at + 1);
  const visible = local.slice(0, Math.min(2, local.length));
  return `${visible}${"*".repeat(Math.max(3, local.length - visible.length))}@${domain}`;
}

function hashEmergencyCode(saltHex, code) {
  return crypto.createHash("sha256").update(`${saltHex}:${code}`, "utf8").digest("hex");
}

function verifyEmergencyCodeHash(saltHex, code, expectedHex) {
  if (!saltHex || !expectedHex || !/^\d{6}$/.test(code)) return false;
  const actualHex = hashEmergencyCode(saltHex, code);
  try {
    const a = Buffer.from(actualHex, "hex");
    const b = Buffer.from(expectedHex, "hex");
    return a.length === b.length && crypto.timingSafeEqual(a, b);
  } catch {
    return false;
  }
}

function isStrictLockActive(profile = appState?.profile, now = Date.now()) {
  if (!profile) return false;
  return Boolean(profile.strictModeActive) && Number(profile.masterLockUntilMs || 0) > now;
}

function isCalmLockActive(profile = appState?.profile, now = Date.now()) {
  if (!profile) return false;
  return Boolean(profile.calmModeActive) && Number(profile.calmModeUntilMs || 0) > now;
}

const WEEKDAY_SHORT_TO_INDEX = {
  Sun: 0,
  Mon: 1,
  Tue: 2,
  Wed: 3,
  Thu: 4,
  Fri: 5,
  Sat: 6,
};

function getSystemTimeZoneId() {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
  } catch {
    return "UTC";
  }
}

function resolveScheduleTimeZone(tzId) {
  const candidate = String(tzId || "").trim();
  if (candidate) {
    try {
      new Intl.DateTimeFormat("en-US", { timeZone: candidate }).format(new Date());
      return candidate;
    } catch {
      // Invalid IANA zone — fall back to system timezone
    }
  }
  return getSystemTimeZoneId();
}

function getLocalPartsInTimeZone(tzId, nowMs = Date.now()) {
  const resolvedTz = resolveScheduleTimeZone(tzId);
  const date = new Date(nowMs);
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: resolvedTz,
    weekday: "short",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).formatToParts(date);
  let weekday = "Sun";
  let hour = 0;
  let minute = 0;
  for (const p of parts) {
    if (p.type === "weekday") weekday = p.value;
    else if (p.type === "hour") hour = Number(p.value) % 24;
    else if (p.type === "minute") minute = Number(p.value) % 60;
  }
  const dayIdx = WEEKDAY_SHORT_TO_INDEX[weekday] ?? date.getDay();
  const minuteOfDay = hour * 60 + minute;
  let tzOffsetLabel = "";
  try {
    const offsetPart = new Intl.DateTimeFormat("en-US", {
      timeZone: resolvedTz,
      timeZoneName: "shortOffset",
    })
      .formatToParts(date)
      .find((p) => p.type === "timeZoneName");
    tzOffsetLabel = offsetPart?.value || "";
  } catch {
    tzOffsetLabel = "";
  }
  const clock24 = `${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`;
  return { resolvedTz, dayIdx, hour, minute, minuteOfDay, clock24, tzOffsetLabel };
}

function isWithinFocusScheduleAt(profile, nowMs = Date.now()) {
  if (!profile || !profile.scheduleEnabled) return false;
  const start = Math.max(0, Math.min(1439, Math.round(Number(profile.scheduleStartMinutes ?? 22 * 60))));
  const end = Math.max(0, Math.min(1439, Math.round(Number(profile.scheduleEndMinutes ?? 6 * 60))));
  const daysMask = Math.max(1, Math.min(127, Math.round(Number(profile.scheduleDaysMask ?? 127))));
  const { dayIdx, minuteOfDay } = getLocalPartsInTimeZone(profile.scheduleTimeZoneId, nowMs);
  const todayBit = 1 << dayIdx;
  const yesterdayBit = 1 << ((dayIdx + 6) % 7);

  if (start === end) {
    return (daysMask & todayBit) !== 0;
  }
  if (start < end) {
    return (daysMask & todayBit) !== 0 && minuteOfDay >= start && minuteOfDay < end;
  }
  if (minuteOfDay >= start) {
    return (daysMask & todayBit) !== 0;
  }
  if (minuteOfDay < end) {
    return (daysMask & yesterdayBit) !== 0;
  }
  return false;
}

function isBlockingActiveNow(profile = appState?.profile, nowMs = Date.now()) {
  if (!profile) return true;
  if (Number(profile.lockdownUntilMs || 0) > nowMs) return true;
  if (isStrictLockActive(profile, nowMs)) return true;
  if (isCalmLockActive(profile, nowMs)) return true;
  if (profile.shieldEnabled === false) return false;
  if (Boolean(profile.scheduleEnabled) && profile.scheduleBlockOnlyDuringWindow !== false) {
    return isWithinFocusScheduleAt(profile, nowMs);
  }
  return true;
}

function buildScheduleRuntimeStatus(profile = appState?.profile, nowMs = Date.now()) {
  const merged = { ...DEFAULT_LOCAL_PROFILE, ...(profile || {}) };
  const parts = getLocalPartsInTimeZone(merged.scheduleTimeZoneId, nowMs);
  const inWindow = isWithinFocusScheduleAt(merged, nowMs);
  const blockingNow = isBlockingActiveNow(merged, nowMs);
  return {
    resolvedTimeZoneId: parts.resolvedTz,
    systemTimeZoneId: getSystemTimeZoneId(),
    tzOffsetLabel: parts.tzOffsetLabel,
    localClock24: parts.clock24,
    inScheduleWindow: inWindow,
    blockingActiveNow: blockingNow,
    pausedOutsideSchedule:
      merged.shieldEnabled !== false &&
      Boolean(merged.scheduleEnabled) &&
      merged.scheduleBlockOnlyDuringWindow !== false &&
      !blockingNow,
  };
}

function sanitizeProfileForRenderer(profile) {
  const merged = { ...DEFAULT_LOCAL_PROFILE, ...(profile || {}) };
  const rawParentEmail = String(merged.parentEmergencyEmail || "").trim();
  const out = {
    ...merged,
    // Never leak raw parent email or secret hashes to the renderer UI (anti-urge privacy)
    parentEmergencyEmail: "",
    parentEmergencyEmailMasked: rawParentEmail ? maskEmailAddress(rawParentEmail) : "",
    hasParentEmergencyEmail: Boolean(rawParentEmail),
    emergencyUnlockCodeHash: "",
    emergencyUnlockSalt: "",
    emailDeliveryConfigured: Boolean(SERVER_CONFIG.resendApiKey || SERVER_CONFIG.emailWebhookUrl),
  };
  return out;
}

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
    events: [],
    whatsappCleanupDoneByUid: {},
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
      events: Array.isArray(parsed?.events) ? parsed.events : [],
      whatsappCleanupDoneByUid:
        parsed?.whatsappCleanupDoneByUid && typeof parsed.whatsappCleanupDoneByUid === "object"
          ? parsed.whatsappCleanupDoneByUid
          : {},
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
  const now = Date.now();
  const devices = (Array.isArray(state.devices) ? state.devices : []).map((d) => ({
    ...d,
    isOnline:
      d._docId === state.deviceId || now - Number(d.lastSeenMs || 0) <= DEVICE_ONLINE_WINDOW_MS,
  }));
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
    profile: sanitizeProfileForRenderer(state.profile),
    scheduleStatus: buildScheduleRuntimeStatus(state.profile, now),
    webRules: Array.isArray(state.webRules) ? state.webRules : [],
    lockedApps: Array.isArray(state.lockedApps) ? state.lockedApps : [],
    devices,
    events: Array.isArray(state.events) ? state.events : [],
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
    appVersion: app.getVersion(),
    githubRepo: SERVER_CONFIG.githubRepo,
    update: { ...updateState, currentVersion: app.getVersion() },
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
  appState.profile = { ...DEFAULT_LOCAL_PROFILE };
  appState.webRules = [];
  appState.lockedApps = [];
  appState.devices = [];
  appState.events = [];
  appState.syncError = reason;
  applySystemHostsBlocklist(false, [], false);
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
  const results = [];
  let pageToken = "";
  for (let page = 0; page < 10; page++) {
    const query = pageToken
      ? `?pageSize=200&pageToken=${encodeURIComponent(pageToken)}`
      : "?pageSize=200";
    const res = await fetchWithTimeout(`${firestoreDocsBase()}/${collectionPath}${query}`, {
      headers: { Authorization: `Bearer ${idToken}` },
    });
    if (res.status === 404) return results;
    const data = await safeJson(res);
    if (!res.ok) throw new Error(data?.error?.message || `Cloud list failed (${res.status})`);
    results.push(...(data.documents || []).map(decodeDoc).filter(Boolean));
    if (!data.nextPageToken) break;
    pageToken = data.nextPageToken;
  }
  return results;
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
  if (!res.ok) {
    const err = new Error(data?.error?.message || `Cloud update failed (${res.status})`);
    err.status = res.status;
    throw err;
  }
  return data;
}

async function fsUpsert(idToken, docPath, updateFields, createOnlyFields = {}) {
  const existing = await fsGet(idToken, docPath);
  if (existing) {
    return fsCommit(idToken, docPath, updateFields, { isCreate: false, includeCreatedAt: false });
  }
  try {
    return await fsCommit(
      idToken,
      docPath,
      { ...createOnlyFields, ...updateFields },
      { isCreate: true, includeCreatedAt: true }
    );
  } catch (err) {
    const msg = String(err?.message || "").toUpperCase();
    if (
      err?.status === 403 ||
      err?.status === 409 ||
      msg.includes("ALREADY_EXISTS") ||
      msg.includes("PERMISSION_DENIED")
    ) {
      return fsCommit(idToken, docPath, updateFields, { isCreate: false, includeCreatedAt: false });
    }
    throw err;
  }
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

async function sendParentEmergencyEmail(parentEmail, sixDigitCode, requesterLabel) {
  const subject = "AmarGuard Emergency Unlock Code";
  const textBody = [
    `An emergency unlock was requested for AmarGuard (${requesterLabel}).`,
    "",
    `Your 6-digit unlock code is: ${sixDigitCode}`,
    "",
    "This one-time code expires in 15 minutes. Only share it if this unlock is truly urgent.",
  ].join("\n");

  if (SERVER_CONFIG.emailWebhookUrl) {
    const res = await fetchWithTimeout(SERVER_CONFIG.emailWebhookUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        to: parentEmail,
        subject,
        code: sixDigitCode,
        text: textBody,
        requester: requesterLabel,
        expiresInMinutes: 15,
      }),
    });
    if (!res.ok) {
      const detail = await res.text().catch(() => "");
      throw new Error(`Parent email webhook rejected request (${res.status}): ${detail.slice(0, 140)}`);
    }
    return;
  }

  if (SERVER_CONFIG.resendApiKey) {
    const res = await fetchWithTimeout("https://api.resend.com/emails", {
      method: "POST",
      headers: {
        Authorization: `Bearer ${SERVER_CONFIG.resendApiKey}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        from: SERVER_CONFIG.emailFrom || "AmarGuard Emergency <onboarding@resend.dev>",
        to: [parentEmail],
        subject,
        text: textBody,
      }),
    });
    const data = await safeJson(res);
    if (!res.ok) {
      throw new Error(data?.message || data?.error?.message || `Email provider failed (${res.status})`);
    }
    return;
  }

  throw new Error(
    "Email delivery is not configured on this computer. Set AMARGUARD_RESEND_API_KEY (or AMARGUARD_EMAIL_WEBHOOK_URL) in .env to send real parent unlock emails."
  );
}

async function logCloudEvent(session, eventType, target, detail) {
  const now = Date.now();
  const localEvt = {
    _docId: `evt_${now}_${crypto.randomBytes(3).toString("hex")}`,
    eventType,
    target: String(target || "").slice(0, 200),
    detail: String(detail || "").slice(0, 500),
    platform: CURRENT_PLATFORM.code,
    deviceName: `${os.hostname()} (${CURRENT_PLATFORM.label})`.slice(0, 100),
    timestampMs: now,
  };
  appState.events = [localEvt, ...(appState.events || [])].slice(0, 40);
  if (!session?.uid) return;
  try {
    await fsCommit(
      session.idToken,
      `users/${session.uid}/events/${localEvt._docId}`,
      {
        userId: session.uid,
        eventType: localEvt.eventType,
        target: localEvt.target,
        detail: localEvt.detail,
        platform: localEvt.platform,
        deviceName: localEvt.deviceName,
        timestampMs: localEvt.timestampMs,
      },
      { isCreate: true, includeCreatedAt: true }
    );
  } catch {
    // Non-fatal event log error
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

function applySystemHostsBlocklist(shieldEnabled, webRules, blockNudeContent = true) {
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
      if (blockNudeContent !== false) {
        for (const d of BUILTIN_NUDE_DOMAINS) {
          enabledDomainSet.add(d);
        }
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

    if (nextContent.replace(/\r\n/g, "\n") !== existing.replace(/\r\n/g, "\n")) {
      fs.writeFileSync(hostsPath, nextContent, "utf8");
    }

    lastAppliedBlockingState = Boolean(shieldEnabled);
    const schedInfo = buildScheduleRuntimeStatus(appState?.profile);
    appState.hostsStatus = shieldEnabled
      ? `Synced ${enabledDomainSet.size} domain rule${enabledDomainSet.size === 1 ? "" : "s"} to ${CURRENT_PLATFORM.label} hosts`
      : schedInfo.pausedOutsideSchedule
        ? `Outside scheduled block time (${schedInfo.localClock24} ${schedInfo.resolvedTimeZoneId}) — hosts paused`
        : "Shield paused — hosts rules cleared";
  } catch {
    appState.hostsStatus = CURRENT_PLATFORM.elevateHint;
  }
}

function enforceDesktopProcessLocks() {
  if (!appState?.session?.uid && !appState?.localMode) return;
  const now = Date.now();
  const blockingNow = isBlockingActiveNow(appState?.profile, now);
  if (lastAppliedBlockingState !== null && lastAppliedBlockingState !== blockingNow) {
    applySystemHostsBlocklist(
      blockingNow,
      appState.webRules || [],
      appState.profile?.blockNudeContent !== false
    );
    broadcastState();
  }
  if (!blockingNow) return;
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

async function upsertDesktopDeviceHeartbeat(session, shieldActive) {
  if (!session?.uid) return;
  const deviceName = `${os.hostname()} (${CURRENT_PLATFORM.label})`.slice(0, 100);
  await fsUpsert(
    session.idToken,
    `users/${session.uid}/devices/${appState.deviceId}`,
    {
      deviceName,
      appVersion: app.getVersion(),
      shieldActive: Boolean(shieldActive),
      lastSeenMs: Date.now(),
    },
    {
      userId: session.uid,
      platform: CURRENT_PLATFORM.code,
    }
  );
}

async function runDesktopOneTimeWhatsAppCleanup(session, webRules, lockedApps) {
  if (String(session?.email || "").trim().toLowerCase() !== WHATSAPP_CLEANUP_EMAIL) {
    return { webRules, lockedApps };
  }
  const doneMap = appState.whatsappCleanupDoneByUid || {};
  if (doneMap[session.uid]) {
    return { webRules, lockedApps };
  }

  const isWaRule = (r) => {
    const p = String(r?.pattern || "").toLowerCase();
    return p.includes("whatsapp") || p === "wa.me" || p.endsWith(".wa.me");
  };
  const isWaApp = (a) => {
    const id = String(a?.appIdentifier || "").toLowerCase();
    const name = String(a?.appName || "").toLowerCase();
    return id.includes("whatsapp") || name.includes("whatsapp");
  };

  for (const r of (webRules || []).filter(isWaRule)) {
    if (r?._docId) {
      await fsDelete(session.idToken, `users/${session.uid}/web_rules/${r._docId}`).catch(() => {});
    }
  }
  for (const a of (lockedApps || []).filter(isWaApp)) {
    if (a?._docId) {
      await fsDelete(session.idToken, `users/${session.uid}/locked_apps/${a._docId}`).catch(() => {});
    }
  }

  appState.whatsappCleanupDoneByUid = { ...doneMap, [session.uid]: true };
  return {
    webRules: (webRules || []).filter((r) => !isWaRule(r)),
    lockedApps: (lockedApps || []).filter((a) => !isWaApp(a)),
  };
}

async function performSyncFromCloud() {
  const session = await ensureValidSession();
  if (!session) return appState;
  const uid = session.uid;
  const deviceName = `${os.hostname()} (${CURRENT_PLATFORM.label})`.slice(0, 100);

  // Send immediate isolated heartbeat first so other devices always see this desktop online
  const initialShield = appState?.profile?.shieldEnabled !== false;
  await upsertDesktopDeviceHeartbeat(session, initialShield).catch(() => {});

  let profile = await fsGet(session.idToken, `users/${uid}`);
  if (!profile) {
    await fsUpsert(
      session.idToken,
      `users/${uid}`,
      {
        displayName: (session.displayName || "AmarGuard User").slice(0, 120),
        email: session.email ? session.email.slice(0, 200) : undefined,
        ...DEFAULT_LOCAL_PROFILE,
        streakStartMs: Date.now(),
        lastSyncedDeviceName: deviceName,
        lastSyncedPlatform: CURRENT_PLATFORM.code,
      },
      { userId: uid }
    );
    profile = await fsGet(session.idToken, `users/${uid}`);
  }

  const mergedProfile = { ...DEFAULT_LOCAL_PROFILE, ...(profile || {}) };
  const shieldActive = mergedProfile.shieldEnabled !== false;
  if (shieldActive !== initialShield) {
    await upsertDesktopDeviceHeartbeat(session, shieldActive).catch(() => {});
  }

  const [rawWebRules, rawLockedApps, devices, rawEvents] = await Promise.all([
    fsList(session.idToken, `users/${uid}/web_rules`),
    fsList(session.idToken, `users/${uid}/locked_apps`),
    fsList(session.idToken, `users/${uid}/devices`).catch(() => []),
    fsList(session.idToken, `users/${uid}/events`).catch(() => []),
  ]);

  const cleaned = await runDesktopOneTimeWhatsAppCleanup(session, rawWebRules, rawLockedApps);
  const sortedDevices = [...devices].sort((a, b) => Number(b.lastSeenMs || 0) - Number(a.lastSeenMs || 0));
  const sortedEvents = [...rawEvents]
    .sort((a, b) => Number(b.timestampMs || 0) - Number(a.timestampMs || 0))
    .slice(0, 40);

  appState = {
    ...appState,
    platform: CURRENT_PLATFORM,
    profile: mergedProfile,
    webRules: cleaned.webRules,
    lockedApps: cleaned.lockedApps,
    devices: sortedDevices,
    events: sortedEvents,
    lastSyncedAtMs: Date.now(),
    syncError: null,
  };
  applySystemHostsBlocklist(
    isBlockingActiveNow(mergedProfile),
    cleaned.webRules,
    mergedProfile.blockNudeContent !== false
  );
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
  mainWindow.on("focus", () => {
    if (appState?.session?.uid) {
      syncFromCloud().catch(() => {});
    }
  });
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
    }, 15_000);

    processGuardTimer = setInterval(() => {
      enforceDesktopProcessLocks();
    }, 3_000);

    // Check GitHub Releases automatically on launch & every 6 hours
    setTimeout(() => {
      checkForAppUpdate({ silent: true }).catch(() => {});
    }, 4_000);
    updateCheckTimer = setInterval(() => {
      checkForAppUpdate({ silent: true }).catch(() => {});
    }, 6 * 60 * 60 * 1000);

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
    if (updateCheckTimer) clearInterval(updateCheckTimer);
    if (process.platform !== "darwin") {
      app.quit();
    }
  });
}

function parseSemverParts(versionStr) {
  const clean = String(versionStr || "")
    .trim()
    .replace(/^v/i, "")
    .split("-")[0];
  return clean
    .split(".")
    .map((p) => {
      const n = Number.parseInt(p.replace(/\D/g, ""), 10);
      return Number.isFinite(n) ? n : 0;
    });
}

function compareSemver(latest, current) {
  const a = parseSemverParts(latest);
  const b = parseSemverParts(current);
  const len = Math.max(a.length, b.length, 3);
  for (let i = 0; i < len; i++) {
    const av = a[i] || 0;
    const bv = b[i] || 0;
    if (av !== bv) return av > bv ? 1 : -1;
  }
  return 0;
}

function isSafeGitHubAssetUrl(rawUrl) {
  try {
    const parsed = new URL(String(rawUrl || ""));
    if (parsed.protocol !== "https:") return false;
    const host = parsed.hostname.toLowerCase();
    return (
      host === "github.com" ||
      host.endsWith(".github.com") ||
      host === "objects.githubusercontent.com" ||
      host === "release-assets.githubusercontent.com" ||
      host.endsWith(".githubusercontent.com")
    );
  } catch {
    return false;
  }
}

function pickDesktopReleaseAsset(assets) {
  const list = Array.isArray(assets) ? assets : [];
  const arch = process.arch === "arm64" ? "arm64" : "x64";
  if (process.platform === "win32") {
    return (
      list.find((a) => /\.exe$/i.test(a.name || "") && /windows/i.test(a.name || "")) ||
      list.find((a) => /\.exe$/i.test(a.name || "")) ||
      null
    );
  }
  if (process.platform === "darwin") {
    return (
      list.find((a) => /\.dmg$/i.test(a.name || "") && String(a.name || "").toLowerCase().includes(arch)) ||
      list.find((a) => /\.dmg$/i.test(a.name || "")) ||
      list.find((a) => /\.zip$/i.test(a.name || "") && /mac/i.test(a.name || "")) ||
      null
    );
  }
  return (
    list.find((a) => /\.AppImage$/i.test(a.name || "")) ||
    list.find((a) => /\.deb$/i.test(a.name || "")) ||
    null
  );
}

function getCachedUpdateInstallerPath(versionStr, assetName) {
  const safeVersion = String(versionStr || "latest").replace(/[^a-zA-Z0-9._-]/g, "_");
  const safeName = path.basename(assetName || `AmarGuard-Update-v${safeVersion}.bin`);
  const dir = path.join(app.getPath("userData"), "updates", `v${safeVersion}`);
  return { dir, filePath: path.join(dir, safeName) };
}

function cleanupOldUpdateFolders(keepVersionStr) {
  try {
    const keepDir = `v${String(keepVersionStr || "").replace(/[^a-zA-Z0-9._-]/g, "_")}`;
    const updatesRoot = path.join(app.getPath("userData"), "updates");
    if (!fs.existsSync(updatesRoot)) return;
    for (const entry of fs.readdirSync(updatesRoot)) {
      if (entry !== keepDir) {
        fs.rmSync(path.join(updatesRoot, entry), { recursive: true, force: true });
      }
    }
  } catch {
    // Non-fatal cache cleanup error
  }
}

function isInstallerAlreadyDownloaded(filePath, expectedSize) {
  try {
    if (!filePath || !fs.existsSync(filePath)) return false;
    const stat = fs.statSync(filePath);
    if (!stat.isFile() || stat.size <= 0) return false;
    if (expectedSize > 0 && stat.size < Math.floor(expectedSize * 0.98)) return false;
    return true;
  } catch {
    return false;
  }
}

async function promptPermissionToDownloadUpdate() {
  if (!updateState.available || !updateState.latestVersion) return;
  if (updateState.readyToInstall) {
    return promptInstallReadyUpdate();
  }
  if (updateState.promptedVersion === updateState.latestVersion) return;
  if (updateState.dismissedVersion === updateState.latestVersion) return;

  updateState = {
    ...updateState,
    promptedVersion: updateState.latestVersion,
  };
  broadcastState();

  if (!mainWindow || mainWindow.isDestroyed()) return;
  try {
    const sizeLabel =
      updateState.assetSize > 0
        ? ` (${(updateState.assetSize / (1024 * 1024)).toFixed(1)} MB)`
        : "";
    const result = await dialog.showMessageBox(mainWindow, {
      type: "question",
      title: "AmarGuard Update Available",
      message: `AmarGuard v${updateState.latestVersion} is available.`,
      detail: `Installed: v${updateState.currentVersion}\nPackage: ${updateState.assetName || "GitHub Release"}${sizeLabel}\n\nDo you allow AmarGuard to download this update now? You will be prompted to click Install when it finishes.`,
      buttons: ["Allow & Download", "Later"],
      defaultId: 0,
      cancelId: 1,
      noLink: true,
    });
    if (result.response === 0) {
      await downloadAppUpdateInBackground({ autoPrompt: true });
    }
  } catch {
    // User can still approve and download from the top banner or Security & Updates tab
  }
}

async function promptInstallReadyUpdate() {
  if (!updateState.readyToInstall || !updateState.latestVersion) return;
  if (updateState.dismissedVersion === updateState.latestVersion) return;

  if (!mainWindow || mainWindow.isDestroyed()) return;
  try {
    const result = await dialog.showMessageBox(mainWindow, {
      type: "info",
      title: "AmarGuard Update Ready",
      message: `AmarGuard v${updateState.latestVersion} is ready to install.`,
      detail: `Installed: v${updateState.currentVersion}\nInstaller: ${updateState.assetName || "Update package"}\n\nClick Install Now to launch the installer and upgrade.`,
      buttons: ["Install Now", "Later"],
      defaultId: 0,
      cancelId: 1,
      noLink: true,
    });
    if (result.response === 0) {
      await installDownloadedAppUpdate();
    }
  } catch {
    // User can still click Install Now from the top banner or Security & Updates tab
  }
}

async function downloadAppUpdateInBackground({ autoPrompt = true } = {}) {
  if (!updateState.available || !updateState.latestVersion) return updateState;
  if (!updateState.assetUrl) return updateState;
  if (!isSafeGitHubAssetUrl(updateState.assetUrl)) {
    throw new Error("Blocked untrusted update download URL.");
  }

  const { dir, filePath: destPath } = getCachedUpdateInstallerPath(
    updateState.latestVersion,
    updateState.assetName
  );

  if (isInstallerAlreadyDownloaded(destPath, updateState.assetSize)) {
    updateState = {
      ...updateState,
      downloading: false,
      downloadProgress: 100,
      downloadedPath: destPath,
      downloadedVersion: updateState.latestVersion,
      readyToInstall: true,
      error: "",
    };
    broadcastState();
    if (autoPrompt) {
      promptInstallReadyUpdate().catch(() => {});
    }
    return updateState;
  }

  if (activeUpdateDownloadPromise) {
    await activeUpdateDownloadPromise;
    if (autoPrompt && updateState.readyToInstall) {
      promptInstallReadyUpdate().catch(() => {});
    }
    return updateState;
  }

  const targetVersion = updateState.latestVersion;
  const targetUrl = updateState.assetUrl;
  const targetSize = updateState.assetSize;
  const tmpPath = `${destPath}.part`;

  activeUpdateDownloadPromise = (async () => {
    fs.mkdirSync(dir, { recursive: true });
    cleanupOldUpdateFolders(targetVersion);

    updateState = {
      ...updateState,
      downloading: true,
      downloadProgress: 1,
      readyToInstall: false,
      error: "",
    };
    broadcastState();

    try {
      const res = await fetchWithTimeout(
        targetUrl,
        {
          headers: { "User-Agent": `AmarGuard-Desktop/${app.getVersion()}` },
          redirect: "follow",
        },
        240_000
      );
      if (!res.ok || !res.body) {
        throw new Error(`Failed to download update installer (${res.status})`);
      }
      if (res.url && !isSafeGitHubAssetUrl(res.url)) {
        throw new Error("Redirected update download URL is not a verified GitHub host.");
      }

      const totalBytes = Number(res.headers.get("content-length") || targetSize || 0);
      let receivedBytes = 0;
      let lastEmitPct = 0;
      const outStream = fs.createWriteStream(tmpPath);
      const reader = res.body.getReader();

      try {
        while (true) {
          const { done, value } = await reader.read();
          if (done) break;
          if (value) {
            receivedBytes += value.byteLength;
            outStream.write(Buffer.from(value));
            if (totalBytes > 0) {
              const pct = Math.min(99, Math.max(1, Math.round((receivedBytes / totalBytes) * 100)));
              if (pct - lastEmitPct >= 3) {
                lastEmitPct = pct;
                updateState = { ...updateState, downloadProgress: pct };
                broadcastState();
              }
            }
          }
        }
      } finally {
        await new Promise((resolve, reject) => {
          outStream.end((err) => (err ? reject(err) : resolve()));
        });
      }

      fs.renameSync(tmpPath, destPath);
      if (process.platform === "linux" && /\.AppImage$/i.test(destPath)) {
        fs.chmodSync(destPath, 0o755);
      }

      updateState = {
        ...updateState,
        downloading: false,
        downloadProgress: 100,
        downloadedPath: destPath,
        downloadedVersion: targetVersion,
        readyToInstall: true,
        error: "",
      };
      broadcastState();
    } catch (err) {
      try {
        if (fs.existsSync(tmpPath)) fs.unlinkSync(tmpPath);
      } catch {
        // ignore
      }
      updateState = {
        ...updateState,
        downloading: false,
        downloadProgress: 0,
        readyToInstall: false,
        error: err?.message || "Automatic update download failed.",
      };
      broadcastState();
      throw err;
    } finally {
      activeUpdateDownloadPromise = null;
    }
  })();

  await activeUpdateDownloadPromise;
  if (autoPrompt && updateState.readyToInstall) {
    promptInstallReadyUpdate().catch(() => {});
  }
  return updateState;
}

async function checkForAppUpdate({ silent = false } = {}) {
  const repo = SERVER_CONFIG.githubRepo;
  if (!repo || !repo.includes("/")) {
    if (!silent) throw new Error("GitHub repository is not configured for updates.");
    return updateState;
  }
  if (updateState.checking) return updateState;
  updateState = {
    ...updateState,
    checking: true,
    error: "",
    currentVersion: app.getVersion(),
  };
  broadcastState();

  try {
    const res = await fetchWithTimeout(
      `https://api.github.com/repos/${repo}/releases/latest`,
      {
        headers: {
          Accept: "application/vnd.github+json",
          "User-Agent": `AmarGuard-Desktop/${app.getVersion()}`,
        },
      },
      12_000
    );
    const data = await safeJson(res);
    if (!res.ok) {
      if (res.status === 404) {
        updateState = {
          ...updateState,
          checking: false,
          available: false,
          readyToInstall: false,
          lastCheckedAtMs: Date.now(),
          error: silent ? "" : "No published GitHub Releases found yet.",
        };
        broadcastState();
        return updateState;
      }
      throw new Error(data?.message || `GitHub update check failed (${res.status})`);
    }

    const latestTag = String(data.tag_name || "").trim();
    const latestVersion = latestTag.replace(/^v/i, "");
    const currentVersion = app.getVersion();
    const isNewer = Boolean(latestVersion) && compareSemver(latestVersion, currentVersion) > 0;
    const asset = pickDesktopReleaseAsset(data.assets);
    const assetName = asset?.name || "";
    const assetUrl = asset?.browser_download_url || "";
    const assetSize = Number(asset?.size || 0);

    const cached = isNewer && assetName
      ? getCachedUpdateInstallerPath(latestVersion, assetName)
      : null;
    const alreadyDownloaded = Boolean(
      cached && isInstallerAlreadyDownloaded(cached.filePath, assetSize)
    );

    updateState = {
      ...updateState,
      checking: false,
      available: isNewer,
      currentVersion,
      latestVersion: latestVersion || currentVersion,
      releaseName: String(data.name || latestTag || `v${latestVersion}`).slice(0, 120),
      releaseNotes: String(data.body || "").slice(0, 1200),
      releaseUrl: String(data.html_url || `https://github.com/${repo}/releases/latest`),
      assetName,
      assetUrl,
      assetSize,
      downloadedPath: alreadyDownloaded ? cached.filePath : "",
      downloadedVersion: alreadyDownloaded ? latestVersion : "",
      readyToInstall: alreadyDownloaded,
      downloadProgress: alreadyDownloaded ? 100 : updateState.downloading ? updateState.downloadProgress : 0,
      error: "",
      lastCheckedAtMs: Date.now(),
      dismissedVersion:
        updateState.dismissedVersion === latestVersion && silent ? updateState.dismissedVersion : "",
      promptedVersion:
        updateState.promptedVersion === latestVersion && silent ? updateState.promptedVersion : "",
    };
    broadcastState();

    if (isNewer && assetUrl) {
      // Never download silently — ask the user for permission before downloading
      promptPermissionToDownloadUpdate().catch(() => {});
    }

    return updateState;
  } catch (err) {
    updateState = {
      ...updateState,
      checking: false,
      lastCheckedAtMs: Date.now(),
      error: silent ? "" : err?.message || "Could not check for updates right now.",
    };
    broadcastState();
    if (!silent) throw err;
    return updateState;
  }
}

async function installDownloadedAppUpdate() {
  if (!updateState.assetUrl) {
    if (updateState.releaseUrl && isSafeGitHubAssetUrl(updateState.releaseUrl)) {
      await shell.openExternal(updateState.releaseUrl);
      return updateState;
    }
    throw new Error("No downloadable installer found for this OS in the latest release.");
  }

  if (
    !updateState.readyToInstall ||
    !updateState.downloadedPath ||
    !fs.existsSync(updateState.downloadedPath)
  ) {
    await downloadAppUpdateInBackground({ autoPrompt: false });
  }

  const destPath = updateState.downloadedPath;
  if (!destPath || !fs.existsSync(destPath)) {
    throw new Error("Update installer was not found after download.");
  }

  const openErr = await shell.openPath(destPath);
  if (openErr) {
    shell.showItemInFolder(destPath);
    throw new Error(`Downloaded to ${destPath}, but could not auto-launch: ${openErr}`);
  }

  if (process.platform === "win32") {
    // Allow NSIS installer to start cleanly, then exit so files can be updated smoothly
    setTimeout(() => {
      app.quit();
    }, 1500);
  }
  return updateState;
}

safeHandle("amarguard:checkForUpdate", async () => {
  await checkForAppUpdate({ silent: false });
  return appState;
});

safeHandle("amarguard:downloadAndInstallUpdate", async () => {
  await installDownloadedAppUpdate();
  return appState;
});

safeHandle("amarguard:openReleasePage", async () => {
  const target = updateState.releaseUrl || `https://github.com/${SERVER_CONFIG.githubRepo}/releases/latest`;
  if (!isSafeGitHubAssetUrl(target)) {
    throw new Error("Invalid GitHub Releases URL.");
  }
  await shell.openExternal(target);
  return appState;
});

safeHandle("amarguard:dismissUpdate", () => {
  updateState = {
    ...updateState,
    dismissedVersion: updateState.latestVersion || "",
  };
  broadcastState();
  return appState;
});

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
  applySystemHostsBlocklist(
    isBlockingActiveNow(appState.profile),
    appState.webRules || [],
    appState.profile.blockNudeContent !== false
  );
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

async function updateProfileFields(fields) {
  const session = await ensureValidSession();
  const deviceName = `${os.hostname()} (${CURRENT_PLATFORM.label})`.slice(0, 100);
  if (!session) {
    if (!appState.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    appState.profile = { ...DEFAULT_LOCAL_PROFILE, ...(appState.profile || {}), ...fields };
    applySystemHostsBlocklist(
      isBlockingActiveNow(appState.profile),
      appState.webRules || [],
      appState.profile.blockNudeContent !== false
    );
    saveState(appState);
    broadcastState();
    return appState;
  }
  await fsCommit(
    session.idToken,
    `users/${session.uid}`,
    {
      ...fields,
      lastSyncedDeviceName: deviceName,
      lastSyncedPlatform: CURRENT_PLATFORM.code,
    },
    { isCreate: false }
  );
  return syncFromCloud();
}

safeHandle("amarguard:toggleField", async (_evt, field, value) => {
  const allowedFields = new Set([
    "shieldEnabled",
    "blockYoutubeShorts",
    "blockInstagramReels",
    "blockFacebookReels",
    "blockTiktok",
    "blockSnapchatSpotlight",
    "blockNudeContent",
    "blockSemiNudeContent",
    "calmPreventExit",
  ]);
  if (!allowedFields.has(field)) {
    throw new Error("Unsupported protection setting.");
  }
  const nextVal = Boolean(value);
  if (!nextVal && isStrictLockActive()) {
    throw new Error("Strict Commitment Lock is active. Use Parent Emergency Unlock to disable protections early.");
  }
  return updateProfileFields({ [field]: nextVal });
});

safeHandle("amarguard:setVisualSettings", async (_evt, mode, sensitivity) => {
  const cleanMode = ALLOWED_VISUAL_MODES.has(String(mode)) ? String(mode) : "BLUR_AND_BLOCK";
  const cleanSens = ALLOWED_VISUAL_SENSITIVITY.has(String(sensitivity)) ? String(sensitivity) : "BALANCED";
  return updateProfileFields({
    visualShieldMode: cleanMode,
    visualSensitivity: cleanSens,
  });
});

safeHandle("amarguard:setDnsProfile", async (_evt, profileName) => {
  const clean = String(profileName || "").trim().toUpperCase();
  if (!ALLOWED_DNS_PROFILES.has(clean)) {
    throw new Error("Unsupported DNS profile.");
  }
  if (clean === "CUSTOM_ONLY" && isStrictLockActive()) {
    throw new Error("Cannot lower DNS protection while Strict Commitment Lock is active.");
  }
  return updateProfileFields({ dnsFilterProfile: clean });
});

safeHandle("amarguard:setWarningSettings", async (_evt, warningThreshold, lockdownDurationMinutes) => {
  const threshold = Math.max(1, Math.min(20, Math.round(Number(warningThreshold) || 3)));
  const minutes = Math.max(1, Math.min(180, Math.round(Number(lockdownDurationMinutes) || 5)));
  return updateProfileFields({
    warningThreshold: threshold,
    lockdownDurationMinutes: minutes,
  });
});

safeHandle("amarguard:setScheduleSettings", async (_evt, payload = {}) => {
  const current = { ...DEFAULT_LOCAL_PROFILE, ...(appState?.profile || {}) };
  const nextEnabled =
    payload.scheduleEnabled !== undefined ? Boolean(payload.scheduleEnabled) : Boolean(current.scheduleEnabled);
  const nextStart =
    payload.scheduleStartMinutes !== undefined
      ? Math.max(0, Math.min(1439, Math.round(Number(payload.scheduleStartMinutes))))
      : Number(current.scheduleStartMinutes ?? 22 * 60);
  const nextEnd =
    payload.scheduleEndMinutes !== undefined
      ? Math.max(0, Math.min(1439, Math.round(Number(payload.scheduleEndMinutes))))
      : Number(current.scheduleEndMinutes ?? 6 * 60);
  const nextMask =
    payload.scheduleDaysMask !== undefined
      ? Math.max(1, Math.min(127, Math.round(Number(payload.scheduleDaysMask))))
      : Number(current.scheduleDaysMask ?? 127);
  const rawTz =
    payload.scheduleTimeZoneId !== undefined
      ? String(payload.scheduleTimeZoneId || "").trim()
      : String(current.scheduleTimeZoneId || "").trim();
  const nextTz = rawTz ? resolveScheduleTimeZone(rawTz).slice(0, 64) : "";
  const nextOnlyDuringWindow =
    payload.scheduleBlockOnlyDuringWindow !== undefined
      ? Boolean(payload.scheduleBlockOnlyDuringWindow)
      : current.scheduleBlockOnlyDuringWindow !== false;

  if (isStrictLockActive()) {
    const turningOffSchedule = Boolean(current.scheduleEnabled) && !nextEnabled;
    const weakeningToWindowOnly = !current.scheduleBlockOnlyDuringWindow && nextOnlyDuringWindow && nextEnabled;
    if (turningOffSchedule || weakeningToWindowOnly) {
      throw new Error("Strict Commitment Lock is active. Wait for the timer or use Parent Emergency Unlock.");
    }
  }

  return updateProfileFields({
    scheduleEnabled: nextEnabled,
    scheduleStartMinutes: nextStart,
    scheduleEndMinutes: nextEnd,
    scheduleDaysMask: nextMask,
    scheduleTimeZoneId: nextTz,
    scheduleBlockOnlyDuringWindow: nextOnlyDuringWindow,
  });
});

safeHandle("amarguard:engageStrictCommitment", async (_evt, durationMinutes) => {
  const mins = Math.max(15, Math.min(365 * 24 * 60, Math.round(Number(durationMinutes) || 60)));
  const now = Date.now();
  const requestedUntil = now + mins * 60 * 1000;
  const currentUntil = Number(appState?.profile?.masterLockUntilMs || 0);
  const nextUntil = Math.max(currentUntil, requestedUntil);
  return updateProfileFields({
    shieldEnabled: true,
    strictModeActive: true,
    masterLockUntilMs: nextUntil,
  });
});

safeHandle("amarguard:startCalmMode", async (_evt, durationMinutes, preventExit = true) => {
  const mins = Math.max(5, Math.min(720, Math.round(Number(durationMinutes) || 30)));
  const untilMs = Date.now() + mins * 60 * 1000;
  return updateProfileFields({
    calmModeActive: true,
    calmModeUntilMs: untilMs,
    calmPreventExit: Boolean(preventExit),
  });
});

safeHandle("amarguard:stopCalmMode", async () => {
  const profile = appState?.profile || {};
  if (isCalmLockActive(profile) && profile.calmPreventExit) {
    throw new Error("Calm Mode Prevent Exit is active. Wait for the timer or use Parent Emergency Unlock.");
  }
  return updateProfileFields({
    calmModeActive: false,
    calmModeUntilMs: 0,
  });
});

safeHandle("amarguard:checkInStreak", async () => {
  const profile = appState?.profile || {};
  const now = Date.now();
  const startMs = Number(profile.streakStartMs || 0) || now;
  const days = Math.max(1, Math.floor((now - startMs) / 86_400_000) + 1);
  const best = Math.max(Number(profile.bestStreakDays || 0), days);
  return updateProfileFields({
    streakStartMs: startMs,
    bestStreakDays: best,
  });
});

safeHandle("amarguard:resetStreak", async () => {
  return updateProfileFields({
    streakStartMs: Date.now(),
  });
});

safeHandle("amarguard:saveAccountabilityPartner", async (_evt, name, contact) => {
  const cleanName = String(name || "").trim().slice(0, 100);
  const cleanContact = String(contact || "").trim().slice(0, 120);
  return updateProfileFields({
    accountabilityPartnerName: cleanName,
    accountabilityPartnerContact: cleanContact,
  });
});

safeHandle("amarguard:setParentEmergencyEmail", async (_evt, emailInput, lockImmediately = true) => {
  const profile = appState?.profile || {};
  if (profile.parentEmergencyEmailLocked || isStrictLockActive(profile) || isCalmLockActive(profile)) {
    throw new Error("Parent Emergency Email is locked and cannot be viewed or changed during active locks.");
  }
  const clean = String(emailInput || "").trim().toLowerCase();
  if (!SAFE_EMAIL_REGEX.test(clean) || clean.length > 200) {
    throw new Error("Enter a valid parent email address.");
  }
  return updateProfileFields({
    parentEmergencyEmail: clean,
    parentEmergencyEmailLocked: Boolean(lockImmediately),
  });
});

safeHandle("amarguard:lockParentEmergencyEmail", async () => {
  const profile = appState?.profile || {};
  if (!String(profile.parentEmergencyEmail || "").trim()) {
    throw new Error("Save a parent email address first before locking it.");
  }
  return updateProfileFields({ parentEmergencyEmailLocked: true });
});

safeHandle("amarguard:sendParentEmergencyCode", async () => {
  const profile = appState?.profile || {};
  const parentEmail = String(profile.parentEmergencyEmail || "").trim();
  if (!parentEmail) {
    throw new Error("No parent emergency email is configured yet.");
  }
  const code = String(crypto.randomInt(100000, 1000000));
  const saltHex = crypto.randomBytes(16).toString("hex");
  const codeHash = hashEmergencyCode(saltHex, code);
  const expiresAtMs = Date.now() + EMERGENCY_CODE_TTL_MS;
  const requesterLabel =
    appState?.session?.email || appState?.session?.displayName || `${os.hostname()} (${CURRENT_PLATFORM.label})`;

  // Send real email first — never store or reveal the plaintext code
  await sendParentEmergencyEmail(parentEmail, code, requesterLabel);

  return updateProfileFields({
    emergencyUnlockCodeHash: codeHash,
    emergencyUnlockSalt: saltHex,
    emergencyUnlockExpiresAtMs: expiresAtMs,
    emergencyUnlockAttempts: 0,
  });
});

safeHandle("amarguard:verifyParentEmergencyCode", async (_evt, codeInput) => {
  const profile = appState?.profile || {};
  const cleanCode = String(codeInput || "").replace(/\D/g, "");
  if (cleanCode.length !== 6) {
    throw new Error("Enter the 6-digit code sent to your parent's email.");
  }
  const now = Date.now();
  const expiresAt = Number(profile.emergencyUnlockExpiresAtMs || 0);
  const attempts = Number(profile.emergencyUnlockAttempts || 0);
  if (!profile.emergencyUnlockCodeHash || !profile.emergencyUnlockSalt || expiresAt <= now) {
    throw new Error("No active emergency code (or it expired). Request a fresh code to your parent's email.");
  }
  if (attempts >= EMERGENCY_MAX_ATTEMPTS) {
    throw new Error("Too many invalid code attempts. Request a fresh 6-digit code.");
  }

  const matched = verifyEmergencyCodeHash(
    profile.emergencyUnlockSalt,
    cleanCode,
    profile.emergencyUnlockCodeHash
  );
  if (!matched) {
    const nextAttempts = attempts + 1;
    await updateProfileFields({
      emergencyUnlockAttempts: nextAttempts,
      ...(nextAttempts >= EMERGENCY_MAX_ATTEMPTS
        ? {
            emergencyUnlockCodeHash: "",
            emergencyUnlockSalt: "",
            emergencyUnlockExpiresAtMs: 0,
          }
        : {}),
    });
    const remaining = Math.max(0, EMERGENCY_MAX_ATTEMPTS - nextAttempts);
    throw new Error(
      remaining > 0
        ? `Invalid 6-digit code (${remaining} attempt${remaining === 1 ? "" : "s"} left).`
        : "Code invalidated after 5 wrong attempts. Request a new code."
    );
  }

  const session = await ensureValidSession();
  await logCloudEvent(
    session,
    "PARENT_EMERGENCY_UNLOCK",
    "Emergency Unlock",
    "Unlocked Strict Commitment & Calm Mode via parent 6-digit email code"
  );
  return updateProfileFields({
    strictModeActive: false,
    masterLockUntilMs: 0,
    calmModeActive: false,
    calmModeUntilMs: 0,
    emergencyUnlockCodeHash: "",
    emergencyUnlockSalt: "",
    emergencyUnlockExpiresAtMs: 0,
    emergencyUnlockAttempts: 0,
  });
});

safeHandle("amarguard:addWebRule", async (_evt, patternInput, ruleType = "DOMAIN") => {
  const normalizedType = ["DOMAIN", "KEYWORD", "IP_ADDRESS"].includes(String(ruleType).toUpperCase())
    ? String(ruleType).toUpperCase()
    : "DOMAIN";
  let pattern = String(patternInput || "").trim().toLowerCase();
  if (normalizedType === "DOMAIN") {
    pattern = pattern
      .replace(/^https?:\/\//, "")
      .replace(/^www\./, "")
      .split("/")[0]
      .split("?")[0]
      .split("#")[0]
      .split(":")[0];
    if (!pattern || !pattern.includes(".") || !SAFE_DOMAIN_REGEX.test(pattern)) {
      throw new Error("Enter a valid domain (e.g. reddit.com).");
    }
  } else if (normalizedType === "IP_ADDRESS") {
    pattern = pattern.replace(/^https?:\/\//, "").split("/")[0].split(":")[0];
    if (!SAFE_IPV4_REGEX.test(pattern) || pattern.startsWith("127.") || pattern === "0.0.0.0") {
      throw new Error("Enter a valid public IPv4 address (e.g. 1.2.3.4).");
    }
  } else {
    if (!pattern || pattern.length < 2 || pattern.length > 200) {
      throw new Error("Enter a keyword (2–200 characters).");
    }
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
    applySystemHostsBlocklist(
      isBlockingActiveNow(appState.profile),
      appState.webRules,
      appState.profile?.blockNudeContent !== false
    );
    saveState(appState);
    broadcastState();
    return appState;
  }

  const docPath = `users/${session.uid}/web_rules/${docId}`;
  await fsUpsert(
    session.idToken,
    docPath,
    {
      pattern,
      ruleType: normalizedType,
      category: CURRENT_PLATFORM.label,
      enabled: true,
      lockedUntilMs: 0,
    },
    {
      userId: session.uid,
      createdAtMs: Date.now(),
    }
  );
  return syncFromCloud();
});

safeHandle("amarguard:toggleWebRule", async (_evt, docId, enabled) => {
  if (!docId || typeof docId !== "string") throw new Error("Invalid rule ID.");
  const nextEnabled = Boolean(enabled);
  if (!nextEnabled && isStrictLockActive()) {
    throw new Error("Cannot disable blocklist rules while Strict Commitment Lock is active.");
  }
  const session = await ensureValidSession();
  if (!session) {
    if (!appState.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    appState.webRules = (appState.webRules || []).map((r) =>
      r._docId === docId ? { ...r, enabled: nextEnabled } : r
    );
    applySystemHostsBlocklist(
      isBlockingActiveNow(appState.profile),
      appState.webRules,
      appState.profile?.blockNudeContent !== false
    );
    saveState(appState);
    broadcastState();
    return appState;
  }
  await fsCommit(
    session.idToken,
    `users/${session.uid}/web_rules/${docId}`,
    { enabled: nextEnabled },
    { isCreate: false }
  );
  return syncFromCloud();
});

safeHandle("amarguard:deleteWebRule", async (_evt, docId) => {
  if (!docId || typeof docId !== "string") throw new Error("Invalid rule ID.");
  if (isStrictLockActive()) {
    throw new Error("Cannot remove blocklist rules while Strict Commitment Lock is active.");
  }
  const session = await ensureValidSession();
  if (!session) {
    if (!appState.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    appState.webRules = (appState.webRules || []).filter((r) => r._docId !== docId);
    applySystemHostsBlocklist(
      isBlockingActiveNow(appState.profile),
      appState.webRules,
      appState.profile?.blockNudeContent !== false
    );
    saveState(appState);
    broadcastState();
    return appState;
  }
  await fsDelete(session.idToken, `users/${session.uid}/web_rules/${docId}`);
  return syncFromCloud();
});

safeHandle("amarguard:lockDesktopApp", async (_evt, procInput, appNameInput, durationMinutes = 0) => {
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

  const mins = Math.max(0, Math.round(Number(durationMinutes) || 0));
  const lockedUntilMs = mins > 0 ? Date.now() + mins * 60 * 1000 : 0;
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
      lockedUntilMs,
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
  await fsUpsert(
    session.idToken,
    docPath,
    {
      appName,
      locked: true,
      lockedUntilMs,
      strictLocked: true,
      blockReinstall: false,
      unlockCooldownMinutes: 0,
    },
    {
      userId: session.uid,
      platform: CURRENT_PLATFORM.code,
      appIdentifier: identifier,
      createdAtMs: Date.now(),
    }
  );
  return syncFromCloud();
});

safeHandle("amarguard:unlockDesktopApp", async (_evt, docId) => {
  if (!docId || typeof docId !== "string") throw new Error("Invalid app lock ID.");
  if (isStrictLockActive()) {
    throw new Error("Cannot unlock apps while Strict Commitment Lock is active.");
  }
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

safeHandle("amarguard:removeDevice", async (_evt, docId) => {
  if (!docId || typeof docId !== "string") throw new Error("Invalid device ID.");
  if (docId === appState.deviceId) {
    throw new Error("Cannot remove the currently active device.");
  }
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  await fsDelete(session.idToken, `users/${session.uid}/devices/${docId}`);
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

