import { AMARGUARD_FIREBASE_CONFIG } from "./config.js";
import {
  buildSafeDocId,
  buildWebRuleDocId,
  createGoogleAuthUri,
  firestoreCommitWrite,
  firestoreDelete,
  firestoreGet,
  firestoreList,
  firestoreUpsert,
  refreshFirebaseToken,
  signInWithAuthCallback,
} from "./firebase-rest.js";

const SYNC_ALARM_NAME = "amarguard_cloud_sync";
const SAFE_ASCII_URL_FILTER = /^[\x21-\x7E]{1,200}$/;
const UNINSTALL_PROTECTION_KEY = "uninstallProtection";
const DESKTOP_POLICY_CACHE_KEY = "desktopPolicyAuthority";
const DESKTOP_POLICY_STATUS_URL = "http://127.0.0.1:48156/policy/status";
const DEFAULT_UNINSTALL_PROTECTION = {
  enabled: true,
  cooldownMinutes: 15,
  unlockRequestedAtMs: 0,
  unlockReadyAtMs: 0,
  approvedUntilMs: 0,
};
const EXTENSION_SETTINGS_URL_PATTERNS = [
  /^chrome:\/\/extensions(?:\/|\?|#|$)/i,
  /^edge:\/\/extensions(?:\/|\?|#|$)/i,
  /^brave:\/\/extensions(?:\/|\?|#|$)/i,
  /^opera:\/\/extensions(?:\/|\?|#|$)/i,
  /^vivaldi:\/\/extensions(?:\/|\?|#|$)/i,
  /^chrome:\/\/settings\/extensions(?:\/|\?|#|$)/i,
];

const WHATSAPP_CLEANUP_EMAIL = "harunabdullahrakin@gmail.com";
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
const BUILTIN_SEMI_NUDE_URL_KEYWORDS = [
  "nsfw",
  "onlyfans",
  "bikini-haul",
  "lingerie-try-on",
  "try-on-haul-lingerie",
];

const DEFAULT_SETTINGS = {
  shieldEnabled: true,
  blockYoutubeShorts: true,
  blockFacebookReels: true,
  blockInstagramReels: true,
  blockTiktok: true,
  blockSnapchatSpotlight: false,
  blockSemiNudeContent: true,
  blockNudeContent: true,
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
  streakStartMs: 0,
  bestStreakDays: 0,
  totalBlocksCount: 0,
  scheduleEnabled: false,
  scheduleStartMinutes: 22 * 60,
  scheduleEndMinutes: 6 * 60,
  scheduleDaysMask: 127,
  scheduleTimeZoneId: "",
  scheduleBlockOnlyDuringWindow: true,
};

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
      // Invalid IANA zone — fallback to browser timezone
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
  return { resolvedTz, dayIdx, hour, minute, minuteOfDay: hour * 60 + minute };
}

function isWithinFocusScheduleAt(settings, nowMs = Date.now()) {
  if (!settings || !settings.scheduleEnabled) return false;
  const start = Math.max(0, Math.min(1439, Math.round(Number(settings.scheduleStartMinutes ?? 22 * 60))));
  const end = Math.max(0, Math.min(1439, Math.round(Number(settings.scheduleEndMinutes ?? 6 * 60))));
  const daysMask = Math.max(1, Math.min(127, Math.round(Number(settings.scheduleDaysMask ?? 127))));
  const { dayIdx, minuteOfDay } = getLocalPartsInTimeZone(settings.scheduleTimeZoneId, nowMs);
  const todayBit = 1 << dayIdx;
  const yesterdayBit = 1 << ((dayIdx + 6) % 7);

  if (start === end) return (daysMask & todayBit) !== 0;
  if (start < end) return (daysMask & todayBit) !== 0 && minuteOfDay >= start && minuteOfDay < end;
  if (minuteOfDay >= start) return (daysMask & todayBit) !== 0;
  if (minuteOfDay < end) return (daysMask & yesterdayBit) !== 0;
  return false;
}

function isBlockingActiveNow(settings, nowMs = Date.now()) {
  if (!settings) return true;
  if (Number(settings.lockdownUntilMs || 0) > nowMs) return true;
  if (Boolean(settings.strictModeActive) && Number(settings.masterLockUntilMs || 0) > nowMs) return true;
  if (Boolean(settings.calmModeActive) && Number(settings.calmModeUntilMs || 0) > nowMs) return true;
  if (settings.shieldEnabled === false) return false;
  if (Boolean(settings.scheduleEnabled) && settings.scheduleBlockOnlyDuringWindow !== false) {
    return isWithinFocusScheduleAt(settings, nowMs);
  }
  return true;
}

function getBrowserDeviceName() {
  const ua = String(navigator?.userAgent || "");
  let browser = "Chrome";
  if (ua.includes("Edg/")) browser = "Edge";
  else if (ua.includes("OPR/")) browser = "Opera";
  else if (ua.includes("Brave")) browser = "Brave";
  let osLabel = "Desktop";
  if (ua.includes("Windows")) osLabel = "Windows";
  else if (ua.includes("Mac OS")) osLabel = "macOS";
  else if (ua.includes("CrOS")) osLabel = "ChromeOS";
  else if (ua.includes("Linux")) osLabel = "Linux";
  return `${browser} (${osLabel})`.slice(0, 100);
}

let activeSyncPromise = null;

function isPermanentAuthError(msg) {
  const upper = String(msg || "").toUpperCase();
  return (
    upper.includes("INVALID_REFRESH_TOKEN") ||
    upper.includes("TOKEN_EXPIRED") ||
    upper.includes("USER_DISABLED") ||
    upper.includes("USER_NOT_FOUND")
  );
}

async function getOrCreateDeviceId() {
  const stored = await chrome.storage.local.get(["deviceId"]);
  if (stored.deviceId) return stored.deviceId;
  const id = await buildSafeDocId(`chrome_${crypto.randomUUID()}`, "dev");
  await chrome.storage.local.set({ deviceId: id });
  return id;
}

async function ensureValidSession() {
  const { authSession } = await chrome.storage.local.get(["authSession"]);
  if (!authSession || !authSession.uid || !authSession.refreshToken) {
    return null;
  }
  if (Date.now() < Number(authSession.expiresAtMs || 0) && authSession.idToken) {
    return authSession;
  }
  try {
    const refreshed = await refreshFirebaseToken(
      AMARGUARD_FIREBASE_CONFIG.apiKey,
      authSession.refreshToken
    );
    const updated = { ...authSession, ...refreshed };
    await chrome.storage.local.set({ authSession: updated });
    return updated;
  } catch (err) {
    if (isPermanentAuthError(err?.message)) {
      await signOut();
      return null;
    }
    throw err;
  }
}

const PENDING_AUTH_KEY = "amarguard_pending_auth";
const PENDING_AUTH_TTL_MS = 3 * 60 * 1000;

let activeSignInWaiter = null;
let processingCallbackUrl = null;

function authSessionStorage() {
  return chrome.storage.session || chrome.storage.local;
}

async function getPendingAuth() {
  const res = await authSessionStorage().get([PENDING_AUTH_KEY]);
  const pending = res[PENDING_AUTH_KEY];
  if (!pending) return null;
  if (Date.now() - Number(pending.startedAtMs || 0) > PENDING_AUTH_TTL_MS) {
    await authSessionStorage().remove([PENDING_AUTH_KEY]);
    return null;
  }
  return pending;
}

async function setPendingAuth(data) {
  await authSessionStorage().set({ [PENDING_AUTH_KEY]: data });
}

async function clearPendingAuth() {
  await authSessionStorage().remove([PENDING_AUTH_KEY]);
}

function settleActiveWaiter(err, value) {
  const waiter = activeSignInWaiter;
  activeSignInWaiter = null;
  if (!waiter) return;
  clearTimeout(waiter.timer);
  if (err) waiter.reject(err);
  else waiter.resolve(value);
}

async function finalizeAuthCallback(pending, callbackUrl) {
  if (processingCallbackUrl === callbackUrl) return;
  processingCallbackUrl = callbackUrl;
  await clearPendingAuth();

  if (pending.popupWindowId != null) {
    chrome.windows.remove(pending.popupWindowId).catch(() => {});
  } else if (pending.popupTabId != null) {
    chrome.tabs.remove(pending.popupTabId).catch(() => {});
  }

  try {
    const parsed = new URL(callbackUrl);
    const fragmentParams = new URLSearchParams(parsed.hash.slice(1));
    const oauthError = parsed.searchParams.get("error") || fragmentParams.get("error");
    if (oauthError) {
      throw new Error(
        oauthError === "access_denied"
          ? "Google Sign-In was cancelled."
          : `Google Sign-In error: ${oauthError}`
      );
    }

    const session = await signInWithAuthCallback(
      AMARGUARD_FIREBASE_CONFIG.apiKey,
      callbackUrl,
      pending.sessionId
    );
    await chrome.storage.local.set({ authSession: session });
    await syncFromCloud().catch(() => {});
    settleActiveWaiter(null, session);
  } catch (err) {
    settleActiveWaiter(err instanceof Error ? err : new Error(String(err)));
  } finally {
    processingCallbackUrl = null;
  }
}

async function tryHandoffCallbackToDesktopApp(tabId, candidateUrl) {
  const authHandlerUri = `https://${AMARGUARD_FIREBASE_CONFIG.projectId}.firebaseapp.com/__/auth/handler`;
  if (!candidateUrl.startsWith(authHandlerUri)) return false;
  let parsed;
  try {
    parsed = new URL(candidateUrl);
  } catch {
    return false;
  }
  const returnedState = parsed.searchParams.get("state") || "";
  const hasCodeOrError = Boolean(parsed.searchParams.get("code") || parsed.searchParams.get("error"));
  if (!returnedState || !hasCodeOrError) return false;

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 1200);
  try {
    const res = await fetch("http://127.0.0.1:48155/auth/status", {
      method: "GET",
      signal: controller.signal,
    });
    if (!res.ok) return false;
    const status = await res.json();
    if (
      status?.app === "AmarGuardDesktop" &&
      status?.awaitingCallback === true &&
      typeof status?.expectedState === "string" &&
      status.expectedState.length > 0 &&
      status.expectedState === returnedState
    ) {
      const handoffUrl = `http://127.0.0.1:48155/auth/callback?callbackUrl=${encodeURIComponent(candidateUrl)}`;
      await chrome.tabs.update(tabId, { url: handoffUrl });
      return true;
    }
  } catch {
    // AmarGuard Desktop is not waiting for a sign-in callback right now
  } finally {
    clearTimeout(timer);
  }
  return false;
}

chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  const candidateUrl = changeInfo.url || tab?.url;
  if (!candidateUrl) return;
  const authHandlerUri = `https://${AMARGUARD_FIREBASE_CONFIG.projectId}.firebaseapp.com/__/auth/handler`;
  if (!candidateUrl.startsWith(authHandlerUri)) return;
  const hasParams =
    candidateUrl.includes("code=") ||
    candidateUrl.includes("error=") ||
    candidateUrl.includes("state=");
  if (!hasParams) return;

  getPendingAuth()
    .then(async (pending) => {
      if (pending && pending.authHandlerUri) {
        const matchesTab =
          (pending.popupTabId != null && tabId === pending.popupTabId) ||
          (pending.popupWindowId != null && tab?.windowId === pending.popupWindowId);
        if (matchesTab && candidateUrl.startsWith(pending.authHandlerUri)) {
          return finalizeAuthCallback(pending, candidateUrl);
        }
      }
      return tryHandoffCallbackToDesktopApp(tabId, candidateUrl);
    })
    .catch(() => {});
});

chrome.windows.onRemoved.addListener((windowId) => {
  getPendingAuth()
    .then(async (pending) => {
      if (!pending || pending.popupWindowId !== windowId) return;
      await clearPendingAuth();
      settleActiveWaiter(new Error("Google Sign-In was cancelled."));
    })
    .catch(() => {});
});

async function startGoogleSignIn() {
  const config = AMARGUARD_FIREBASE_CONFIG;
  if (!config.apiKey || !config.projectId) {
    throw new Error("AmarGuard cloud sign-in configuration is unavailable.");
  }

  // Close any stale auth popup before starting a fresh sign-in attempt
  const existing = await getPendingAuth();
  if (existing?.popupWindowId != null) {
    chrome.windows.remove(existing.popupWindowId).catch(() => {});
  }
  await clearPendingAuth();
  settleActiveWaiter(new Error("Replaced by a newer sign-in attempt."));

  const authHandlerUri = `https://${config.projectId}.firebaseapp.com/__/auth/handler`;
  const { authUri, sessionId } = await createGoogleAuthUri(config.apiKey, authHandlerUri);

  let popupWindowId = null;
  let popupTabId = null;
  try {
    const popup = await chrome.windows.create({
      url: authUri,
      type: "popup",
      width: 520,
      height: 680,
      focused: true,
    });
    popupWindowId = popup?.id ?? null;
    popupTabId = popup?.tabs?.[0]?.id ?? null;
  } catch {
    const tab = await chrome.tabs.create({ url: authUri, active: true });
    popupTabId = tab?.id ?? null;
    popupWindowId = tab?.windowId ?? null;
  }

  if (popupTabId == null && popupWindowId == null) {
    throw new Error("Could not open the Google Sign-In window.");
  }

  await setPendingAuth({
    popupWindowId,
    popupTabId,
    sessionId,
    authHandlerUri,
    startedAtMs: Date.now(),
  });

  return new Promise((resolve, reject) => {
    const timer = setTimeout(async () => {
      const stale = await getPendingAuth();
      if (stale?.popupWindowId != null) {
        chrome.windows.remove(stale.popupWindowId).catch(() => {});
      }
      await clearPendingAuth();
      settleActiveWaiter(new Error("Google Sign-In timed out. Please try again."));
    }, PENDING_AUTH_TTL_MS);

    activeSignInWaiter = { resolve, reject, timer };
  });
}

async function signOut() {
  await clearPendingAuth();
  await chrome.storage.local.remove([
    "authSession",
    "syncedProfile",
    "syncedWebRules",
    "syncedDevices",
    "lastSyncedAtMs",
  ]);
  await applyBlockingRules(DEFAULT_SETTINGS, []);
}

async function upsertDeviceHeartbeat(config, session, deviceId, shieldActive) {
  const deviceName = getBrowserDeviceName();
  await firestoreUpsert(
    config,
    session.idToken,
    `users/${session.uid}/devices/${deviceId}`,
    {
      deviceName,
      appVersion: chrome.runtime.getManifest().version,
      shieldActive: Boolean(shieldActive),
      lastSeenMs: Date.now(),
    },
    {
      userId: session.uid,
      platform: "CHROME_EXTENSION",
    }
  );
}

async function runOneTimeWhatsAppCleanupIfNeeded(config, session, webRules) {
  if (String(session?.email || "").trim().toLowerCase() !== WHATSAPP_CLEANUP_EMAIL) {
    return webRules;
  }
  const flagKey = `whatsappCleanupV1_${session.uid}`;
  const stored = await chrome.storage.local.get([flagKey]);
  if (stored[flagKey]) return webRules;

  const isWhatsAppRule = (r) => {
    const p = String(r?.pattern || "").toLowerCase();
    return p.includes("whatsapp") || p === "wa.me" || p.endsWith(".wa.me");
  };
  const matchingRules = (webRules || []).filter(isWhatsAppRule);
  for (const rule of matchingRules) {
    if (rule?._docId) {
      await firestoreDelete(config, session.idToken, `users/${session.uid}/web_rules/${rule._docId}`).catch(() => {});
    }
  }
  try {
    const lockedApps = await firestoreList(config, session.idToken, `users/${session.uid}/locked_apps`);
    for (const appDoc of lockedApps) {
      const id = String(appDoc?.appIdentifier || "").toLowerCase();
      const name = String(appDoc?.appName || "").toLowerCase();
      if ((id.includes("whatsapp") || name.includes("whatsapp")) && appDoc._docId) {
        await firestoreDelete(config, session.idToken, `users/${session.uid}/locked_apps/${appDoc._docId}`).catch(() => {});
      }
    }
  } catch {
    // Non-fatal
  }
  await chrome.storage.local.set({ [flagKey]: true });
  return (webRules || []).filter((r) => !isWhatsAppRule(r));
}

async function performSyncFromCloud() {
  const session = await ensureValidSession();
  if (!session) return { signedIn: false };
  const config = AMARGUARD_FIREBASE_CONFIG;
  const uid = session.uid;
  const deviceId = await getOrCreateDeviceId();
  const deviceName = getBrowserDeviceName();

  // Always send an isolated heartbeat immediately so other devices see this browser online
  const cachedState = await chrome.storage.local.get(["syncedProfile"]);
  const cachedShield = cachedState?.syncedProfile?.shieldEnabled !== false;
  await upsertDeviceHeartbeat(config, session, deviceId, cachedShield).catch(() => {});

  let profile = await firestoreGet(config, session.idToken, `users/${uid}`);
  if (!profile) {
    await firestoreUpsert(
      config,
      session.idToken,
      `users/${uid}`,
      {
        displayName: (session.displayName || "AmarGuard User").slice(0, 120),
        email: session.email ? session.email.slice(0, 200) : undefined,
        ...DEFAULT_SETTINGS,
        streakStartMs: Date.now(),
        lastSyncedDeviceName: deviceName,
        lastSyncedPlatform: "CHROME_EXTENSION",
      },
      { userId: uid }
    );
    profile = await firestoreGet(config, session.idToken, `users/${uid}`);
  }

  const shieldActive = profile?.shieldEnabled !== false;
  if (shieldActive !== cachedShield) {
    await upsertDeviceHeartbeat(config, session, deviceId, shieldActive).catch(() => {});
  }

  const [rawWebRules, devices] = await Promise.all([
    firestoreList(config, session.idToken, `users/${uid}/web_rules`),
    firestoreList(config, session.idToken, `users/${uid}/devices`).catch(() => []),
  ]);

  const webRules = await runOneTimeWhatsAppCleanupIfNeeded(config, session, rawWebRules);
  const sortedDevices = [...devices].sort((a, b) => Number(b.lastSeenMs || 0) - Number(a.lastSeenMs || 0));

  const mergedSettings = { ...DEFAULT_SETTINGS, ...(profile || {}) };
  const syncedAt = Date.now();
  await chrome.storage.local.set({
    syncedProfile: mergedSettings,
    syncedWebRules: webRules,
    syncedDevices: sortedDevices,
    lastSyncedAtMs: syncedAt,
  });

  await applyBlockingRules(mergedSettings, webRules);
  return {
    signedIn: true,
    deviceId,
    profile: mergedSettings,
    webRules,
    devices: sortedDevices,
    lastSyncedAtMs: syncedAt,
  };
}

function syncFromCloud() {
  if (activeSyncPromise) return activeSyncPromise;
  activeSyncPromise = performSyncFromCloud().finally(() => {
    activeSyncPromise = null;
  });
  return activeSyncPromise;
}

async function applyBlockingRules(settings, webRules) {
  const existing = await chrome.declarativeNetRequest.getDynamicRules();
  const removeRuleIds = existing.map((r) => r.id);

  if (!isBlockingActiveNow(settings)) {
    await chrome.declarativeNetRequest.updateDynamicRules({ removeRuleIds, addRules: [] });
    return;
  }

  const blockedUrl = chrome.runtime.getURL("blocked.html");
  const addRules = [];
  const seenFilters = new Set();
  let nextId = 1;

  const pushRule = (urlFilter, reason, priority = 1) => {
    if (!urlFilter || !SAFE_ASCII_URL_FILTER.test(urlFilter)) return;
    if (seenFilters.has(urlFilter)) return;
    seenFilters.add(urlFilter);
    addRules.push({
      id: nextId++,
      priority,
      action: {
        type: "redirect",
        redirect: { url: `${blockedUrl}?reason=${encodeURIComponent(reason)}` },
      },
      condition: {
        urlFilter,
        resourceTypes: ["main_frame"],
      },
    });
  };

  for (const rule of webRules || []) {
    if (!rule?.enabled || !rule?.pattern) continue;
    const type = String(rule.ruleType || "DOMAIN").toUpperCase();
    const pattern = String(rule.pattern).trim().toLowerCase();
    if (!pattern) continue;

    if (type === "DOMAIN" || type === "IP_ADDRESS") {
      pushRule(`||${pattern}`, pattern, 1);
    } else if (type === "KEYWORD") {
      pushRule(pattern, `Keyword: ${pattern}`, 1);
    }
  }

  if (settings.blockYoutubeShorts) {
    pushRule("||youtube.com/shorts", "YouTube Shorts", 2);
  }
  if (settings.blockFacebookReels) {
    pushRule("||facebook.com/reel", "Facebook Reels", 2);
  }
  if (settings.blockInstagramReels) {
    pushRule("||instagram.com/reels", "Instagram Reels", 2);
  }
  if (settings.blockTiktok) {
    pushRule("||tiktok.com", "TikTok", 2);
  }
  if (settings.blockSnapchatSpotlight) {
    pushRule("||snapchat.com/spotlight", "Snapchat Spotlight", 2);
  }

  if (settings.blockNudeContent !== false) {
    for (const domain of BUILTIN_NUDE_DOMAINS) {
      pushRule(`||${domain}`, "Nude Content Shield", 2);
    }
  }

  if (settings.blockSemiNudeContent !== false) {
    for (const kw of BUILTIN_SEMI_NUDE_URL_KEYWORDS) {
      pushRule(kw, "Semi-Nude Content Shield", 1);
    }
  }

  await chrome.declarativeNetRequest.updateDynamicRules({
    removeRuleIds,
    addRules: addRules.slice(0, 4000),
  });
}

async function getLocalState() {
  const stored = await chrome.storage.local.get(["localMode", "syncedProfile", "syncedWebRules"]);
  return {
    localMode: Boolean(stored.localMode),
    profile: { ...DEFAULT_SETTINGS, ...(stored.syncedProfile || {}) },
    webRules: Array.isArray(stored.syncedWebRules) ? stored.syncedWebRules : [],
  };
}

async function setLocalMode(enabled) {
  const state = await getLocalState();
  await chrome.storage.local.set({
    localMode: Boolean(enabled),
    syncedProfile: state.profile,
    syncedWebRules: state.webRules,
  });
  if (enabled) {
    await applyBlockingRules(state.profile, state.webRules);
  }
  return { localMode: Boolean(enabled), profile: state.profile, webRules: state.webRules };
}

async function addCloudWebRule(patternInput, ruleType = "DOMAIN") {
  const normalizedType = ["DOMAIN", "KEYWORD", "IP_ADDRESS"].includes(String(ruleType).toUpperCase())
    ? String(ruleType).toUpperCase()
    : "DOMAIN";
  const cleanPattern = String(patternInput || "")
    .trim()
    .toLowerCase()
    .replace(/^https?:\/\//, "")
    .replace(/^www\./, "")
    .split("/")[0]
    .split("?")[0]
    .split("#")[0];
  if (!cleanPattern || cleanPattern.length > 200) {
    throw new Error("Enter a valid domain, IP, or keyword.");
  }

  const docId = await buildWebRuleDocId(normalizedType, cleanPattern);
  const session = await ensureValidSession();
  if (!session) {
    const local = await getLocalState();
    if (!local.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    const nextRules = local.webRules.filter((r) => r._docId !== docId);
    nextRules.unshift({
      _docId: docId,
      pattern: cleanPattern,
      ruleType: normalizedType,
      category: "Chrome",
      enabled: true,
      lockedUntilMs: 0,
      createdAtMs: Date.now(),
    });
    await chrome.storage.local.set({ syncedWebRules: nextRules });
    await applyBlockingRules(local.profile, nextRules);
    return { signedIn: false, localMode: true, profile: local.profile, webRules: nextRules };
  }

  const config = AMARGUARD_FIREBASE_CONFIG;
  const path = `users/${session.uid}/web_rules/${docId}`;
  const existing = await firestoreGet(config, session.idToken, path);

  if (existing) {
    await firestoreCommitWrite(
      config,
      session.idToken,
      path,
      {
        pattern: cleanPattern,
        ruleType: normalizedType,
        category: "Chrome",
        enabled: true,
        lockedUntilMs: 0,
      },
      { isCreate: false }
    );
  } else {
    await firestoreCommitWrite(
      config,
      session.idToken,
      path,
      {
        userId: session.uid,
        pattern: cleanPattern,
        ruleType: normalizedType,
        category: "Chrome",
        enabled: true,
        lockedUntilMs: 0,
        createdAtMs: Date.now(),
      },
      { isCreate: true, includeCreatedAt: true }
    );
  }
  return syncFromCloud();
}

async function updateCloudToggle(field, value) {
  const allowedFields = new Set([
    "shieldEnabled",
    "blockYoutubeShorts",
    "blockInstagramReels",
    "blockFacebookReels",
    "blockTiktok",
    "blockSnapchatSpotlight",
    "blockNudeContent",
    "blockSemiNudeContent",
  ]);
  if (!allowedFields.has(field)) {
    throw new Error("Unsupported protection setting.");
  }
  const session = await ensureValidSession();
  if (!session) {
    const local = await getLocalState();
    if (!local.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    const nextProfile = { ...local.profile, [field]: Boolean(value) };
    await chrome.storage.local.set({ syncedProfile: nextProfile });
    await applyBlockingRules(nextProfile, local.webRules);
    return { signedIn: false, localMode: true, profile: nextProfile, webRules: local.webRules };
  }
  const config = AMARGUARD_FIREBASE_CONFIG;
  await firestoreCommitWrite(
    config,
    session.idToken,
    `users/${session.uid}`,
    {
      [field]: Boolean(value),
      lastSyncedDeviceName: getBrowserDeviceName(),
      lastSyncedPlatform: "CHROME_EXTENSION",
    },
    { isCreate: false }
  );
  return syncFromCloud();
}

async function updateCloudSchedule(payload = {}) {
  const local = await getLocalState();
  const current = local.profile || DEFAULT_SETTINGS;
  const nextFields = {
    scheduleEnabled:
      payload.scheduleEnabled !== undefined ? Boolean(payload.scheduleEnabled) : Boolean(current.scheduleEnabled),
    scheduleStartMinutes:
      payload.scheduleStartMinutes !== undefined
        ? Math.max(0, Math.min(1439, Math.round(Number(payload.scheduleStartMinutes))))
        : Number(current.scheduleStartMinutes ?? 22 * 60),
    scheduleEndMinutes:
      payload.scheduleEndMinutes !== undefined
        ? Math.max(0, Math.min(1439, Math.round(Number(payload.scheduleEndMinutes))))
        : Number(current.scheduleEndMinutes ?? 6 * 60),
    scheduleDaysMask:
      payload.scheduleDaysMask !== undefined
        ? Math.max(1, Math.min(127, Math.round(Number(payload.scheduleDaysMask))))
        : Number(current.scheduleDaysMask ?? 127),
    scheduleTimeZoneId:
      payload.scheduleTimeZoneId !== undefined
        ? (String(payload.scheduleTimeZoneId || "").trim()
            ? resolveScheduleTimeZone(payload.scheduleTimeZoneId).slice(0, 64)
            : "")
        : String(current.scheduleTimeZoneId || "").trim(),
    scheduleBlockOnlyDuringWindow:
      payload.scheduleBlockOnlyDuringWindow !== undefined
        ? Boolean(payload.scheduleBlockOnlyDuringWindow)
        : current.scheduleBlockOnlyDuringWindow !== false,
  };

  const session = await ensureValidSession();
  if (!session) {
    if (!local.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    const nextProfile = { ...current, ...nextFields };
    await chrome.storage.local.set({ syncedProfile: nextProfile });
    await applyBlockingRules(nextProfile, local.webRules);
    return { signedIn: false, localMode: true, profile: nextProfile, webRules: local.webRules };
  }
  const config = AMARGUARD_FIREBASE_CONFIG;
  await firestoreCommitWrite(
    config,
    session.idToken,
    `users/${session.uid}`,
    {
      ...nextFields,
      lastSyncedDeviceName: getBrowserDeviceName(),
      lastSyncedPlatform: "CHROME_EXTENSION",
    },
    { isCreate: false }
  );
  return syncFromCloud();
}

async function refreshCachedBlockingRules() {
  const local = await getLocalState();
  await applyBlockingRules(local.profile, local.webRules);
}

async function deleteCloudWebRule(docId) {
  if (!docId || typeof docId !== "string") throw new Error("Invalid rule ID.");
  const session = await ensureValidSession();
  if (!session) {
    const local = await getLocalState();
    if (!local.localMode) throw new Error("Sign in with Google or skip to Local Mode first.");
    const nextRules = local.webRules.filter((r) => r._docId !== docId);
    await chrome.storage.local.set({ syncedWebRules: nextRules });
    await applyBlockingRules(local.profile, nextRules);
    return { signedIn: false, localMode: true, profile: local.profile, webRules: nextRules };
  }
  const config = AMARGUARD_FIREBASE_CONFIG;
  await firestoreDelete(config, session.idToken, `users/${session.uid}/web_rules/${docId}`);
  return syncFromCloud();
}

async function getUninstallProtection() {
  const stored = await chrome.storage.local.get([UNINSTALL_PROTECTION_KEY]);
  const raw = stored[UNINSTALL_PROTECTION_KEY] || {};
  return {
    enabled: raw.enabled !== undefined ? Boolean(raw.enabled) : true,
    cooldownMinutes: [15, 60, 360, 1440].includes(Number(raw.cooldownMinutes))
      ? Number(raw.cooldownMinutes)
      : 15,
    unlockRequestedAtMs: Number(raw.unlockRequestedAtMs || 0),
    unlockReadyAtMs: Number(raw.unlockReadyAtMs || 0),
    approvedUntilMs: Number(raw.approvedUntilMs || 0),
  };
}

async function saveUninstallProtection(next) {
  await chrome.storage.local.set({ [UNINSTALL_PROTECTION_KEY]: next });
  return next;
}

async function getManagementSelfInfo() {
  try {
    if (!chrome.management?.getSelf) {
      return { installType: "unknown", mayDisable: true, isAdminManaged: false };
    }
    const info = await chrome.management.getSelf();
    const installType = String(info?.installType || "normal");
    const mayDisable = info?.mayDisable !== false;
    return {
      installType,
      mayDisable,
      isAdminManaged: installType === "admin" || !mayDisable,
    };
  } catch {
    return { installType: "unknown", mayDisable: true, isAdminManaged: false };
  }
}

async function queryDesktopPolicyAuthority() {
  const cached = (await chrome.storage.local.get([DESKTOP_POLICY_CACHE_KEY]))[DESKTOP_POLICY_CACHE_KEY] || null;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 900);
  try {
    const res = await fetch(DESKTOP_POLICY_STATUS_URL, {
      method: "GET",
      signal: controller.signal,
    });
    if (!res.ok) return cached;
    const data = await res.json();
    if (data?.app !== "AmarGuardDesktop") return cached;
    const normalized = {
      reachable: true,
      managedLockEnabled: Boolean(data.managedLockEnabled),
      uninstallAllowed: Boolean(data.uninstallAllowed),
      extensionId: String(data.extensionId || ""),
      unlockReadyAtMs: Number(data.unlockReadyAtMs || 0),
      cooldownMinutes: Number(data.cooldownMinutes || 15),
      policyVerified: Boolean(data.policyVerified),
      checkedAtMs: Date.now(),
    };
    await chrome.storage.local.set({ [DESKTOP_POLICY_CACHE_KEY]: normalized });
    return normalized;
  } catch {
    // Desktop app may be closed; retain last known lock authority so closing Desktop never bypasses the lock
    return cached ? { ...cached, reachable: false } : null;
  } finally {
    clearTimeout(timer);
  }
}

async function getAdminLockStatus() {
  const [mgmt, desktopAuthority] = await Promise.all([
    getManagementSelfInfo(),
    queryDesktopPolicyAuthority(),
  ]);
  const desktopLocked = Boolean(desktopAuthority?.managedLockEnabled);
  const lockedByOrganization = mgmt.isAdminManaged || desktopLocked;
  return {
    extensionId: chrome.runtime.id,
    installType: mgmt.installType,
    mayDisable: mgmt.mayDisable,
    isAdminManaged: mgmt.isAdminManaged,
    desktopLocked,
    lockedByOrganization,
    uninstallAllowedByDesktop: Boolean(desktopAuthority?.uninstallAllowed) && !mgmt.isAdminManaged,
    desktopAuthority,
  };
}

function isUninstallCurrentlyApproved(prot, adminStatus, now = Date.now()) {
  if (adminStatus?.lockedByOrganization) {
    // Organization Admin / Desktop Lock: extension can NEVER self-approve uninstall
    return false;
  }
  if (!prot.enabled) return true;
  return prot.approvedUntilMs > now;
}

function isExtensionManagementUrl(url) {
  if (!url || typeof url !== "string") return false;
  return EXTENSION_SETTINGS_URL_PATTERNS.some((rx) => rx.test(url));
}

async function guardExtensionManagementTab(tabId, url) {
  if (tabId == null || !isExtensionManagementUrl(url)) return;
  const [prot, adminStatus] = await Promise.all([
    getUninstallProtection(),
    getAdminLockStatus(),
  ]);
  if (isUninstallCurrentlyApproved(prot, adminStatus)) return;

  const blockedUrl = new URL(chrome.runtime.getURL("blocked.html"));
  blockedUrl.searchParams.set(
    "reason",
    adminStatus.lockedByOrganization
      ? "Managed by AmarGuard Organization Administrator — Uninstall requires AmarGuard Desktop approval"
      : "Extension Uninstall Protection Active"
  );
  const activeReadyMs = adminStatus.lockedByOrganization
    ? Number(adminStatus.desktopAuthority?.unlockReadyAtMs || 0)
    : prot.unlockReadyAtMs;
  if (activeReadyMs > Date.now()) {
    blockedUrl.searchParams.set("unlockReadyAtMs", String(activeReadyMs));
  }
  chrome.tabs.update(tabId, { url: blockedUrl.toString() }).catch(() => {});
}

async function handleUninstallProtectionAction(message) {
  const [prot, adminStatus] = await Promise.all([
    getUninstallProtection(),
    getAdminLockStatus(),
  ]);
  const now = Date.now();
  const action = String(message?.action || "");

  if (adminStatus.lockedByOrganization && action !== "ENABLE_LOCK") {
    throw new Error(
      "Managed by AmarGuard Organization Administrator. Open the AmarGuard Desktop app to request and approve an uninstall timer."
    );
  }

  if (action === "ENABLE_LOCK") {
    const mins = [15, 60, 360, 1440].includes(Number(message?.cooldownMinutes))
      ? Number(message.cooldownMinutes)
      : prot.cooldownMinutes;
    return saveUninstallProtection({
      enabled: true,
      cooldownMinutes: mins,
      unlockRequestedAtMs: 0,
      unlockReadyAtMs: 0,
      approvedUntilMs: 0,
    });
  }

  if (action === "SET_COOLDOWN") {
    const mins = [15, 60, 360, 1440].includes(Number(message?.cooldownMinutes))
      ? Number(message.cooldownMinutes)
      : 15;
    if (prot.enabled && !isUninstallCurrentlyApproved(prot, adminStatus, now) && mins < prot.cooldownMinutes) {
      throw new Error("Cannot shorten the uninstall timer while protection is locked. Request uninstall first.");
    }
    return saveUninstallProtection({ ...prot, cooldownMinutes: mins });
  }

  if (action === "REQUEST_UNLOCK") {
    if (!prot.enabled) return prot;
    if (prot.unlockReadyAtMs > now) return prot;
    const durationMs = prot.cooldownMinutes * 60 * 1000;
    return saveUninstallProtection({
      ...prot,
      unlockRequestedAtMs: now,
      unlockReadyAtMs: now + durationMs,
      approvedUntilMs: 0,
    });
  }

  if (action === "CANCEL_UNLOCK") {
    return saveUninstallProtection({
      ...prot,
      unlockRequestedAtMs: 0,
      unlockReadyAtMs: 0,
      approvedUntilMs: 0,
    });
  }

  if (action === "APPROVE_UNINSTALL") {
    if (!prot.enabled) return prot;
    if (!prot.unlockReadyAtMs || now < prot.unlockReadyAtMs) {
      const minsLeft = prot.unlockReadyAtMs
        ? Math.max(1, Math.ceil((prot.unlockReadyAtMs - now) / 60000))
        : prot.cooldownMinutes;
      throw new Error(`Uninstall cannot be approved yet. Wait ${minsLeft} min for the timer to complete.`);
    }
    return saveUninstallProtection({
      ...prot,
      unlockRequestedAtMs: 0,
      unlockReadyAtMs: 0,
      approvedUntilMs: now + 10 * 60 * 1000,
    });
  }

  return prot;
}

chrome.tabs.onCreated.addListener((tab) => {
  const candidateUrl = tab?.pendingUrl || tab?.url;
  if (candidateUrl) {
    guardExtensionManagementTab(tab.id, candidateUrl).catch(() => {});
  }
});

chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  const candidateUrl = changeInfo.url || tab?.url;
  if (candidateUrl) {
    guardExtensionManagementTab(tabId, candidateUrl).catch(() => {});
  }
});

chrome.runtime.onInstalled.addListener(() => {
  chrome.alarms.clear("selfguard_cloud_sync").catch(() => {});
  chrome.alarms.create(SYNC_ALARM_NAME, { periodInMinutes: 1 });
  getUninstallProtection().then((prot) => saveUninstallProtection(prot)).catch(() => {});
  queryDesktopPolicyAuthority().catch(() => {});
  syncFromCloud().catch(() => {});
});

chrome.runtime.onStartup.addListener(() => {
  chrome.alarms.create(SYNC_ALARM_NAME, { periodInMinutes: 1 });
  queryDesktopPolicyAuthority().catch(() => {});
  syncFromCloud().catch(() => {});
});

chrome.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === SYNC_ALARM_NAME) {
    queryDesktopPolicyAuthority().catch(() => {});
    syncFromCloud()
      .then((res) => {
        if (!res?.signedIn) return refreshCachedBlockingRules();
        return null;
      })
      .catch(() => refreshCachedBlockingRules().catch(() => {}));
  }
});

chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  (async () => {
    switch (message?.type) {
      case "SIGN_IN":
        sendResponse({ ok: true, data: await startGoogleSignIn() });
        break;
      case "SET_LOCAL_MODE":
        sendResponse({ ok: true, data: await setLocalMode(Boolean(message.enabled)) });
        break;
      case "SIGN_OUT":
        await signOut();
        sendResponse({ ok: true });
        break;
      case "SYNC_NOW":
        sendResponse({ ok: true, data: await syncFromCloud() });
        break;
      case "ADD_WEB_RULE":
        sendResponse({ ok: true, data: await addCloudWebRule(message.pattern, message.ruleType) });
        break;
      case "DELETE_WEB_RULE":
        sendResponse({ ok: true, data: await deleteCloudWebRule(message.docId) });
        break;
      case "UPDATE_TOGGLE":
        sendResponse({ ok: true, data: await updateCloudToggle(message.field, message.value) });
        break;
      case "UPDATE_SCHEDULE":
        sendResponse({ ok: true, data: await updateCloudSchedule(message.payload) });
        break;
      case "UNINSTALL_PROTECTION":
        sendResponse({ ok: true, data: await handleUninstallProtectionAction(message) });
        break;
      case "GET_ADMIN_LOCK_STATUS":
        sendResponse({ ok: true, data: await getAdminLockStatus() });
        break;
      default:
        sendResponse({ ok: false, error: "Unknown message type" });
    }
  })().catch((err) => {
    sendResponse({ ok: false, error: err?.message || String(err) });
  });
  return true;
});
