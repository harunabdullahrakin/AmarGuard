import { AMARGUARD_FIREBASE_CONFIG } from "./config.js";
import {
  buildSafeDocId,
  buildWebRuleDocId,
  firestoreCommitWrite,
  firestoreDelete,
  firestoreGet,
  firestoreList,
  refreshFirebaseToken,
  signInWithGoogleIdToken,
} from "./firebase-rest.js";

const SYNC_ALARM_NAME = "amarguard_cloud_sync";
const SAFE_ASCII_URL_FILTER = /^[\x21-\x7E]{1,200}$/;

const DEFAULT_SETTINGS = {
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
  streakStartMs: 0,
  bestStreakDays: 0,
  totalBlocksCount: 0,
};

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

async function startGoogleSignIn() {
  const config = AMARGUARD_FIREBASE_CONFIG;
  if (!config.apiKey || !config.oauthClientId) {
    throw new Error("AmarGuard cloud sign-in configuration is unavailable.");
  }

  const redirectUri = chrome.identity.getRedirectURL();
  const nonce = crypto.randomUUID();
  const authUrl = new URL("https://accounts.google.com/o/oauth2/v2/auth");
  authUrl.searchParams.set("client_id", config.oauthClientId);
  authUrl.searchParams.set("response_type", "id_token");
  authUrl.searchParams.set("redirect_uri", redirectUri);
  authUrl.searchParams.set("scope", "openid email profile");
  authUrl.searchParams.set("nonce", nonce);
  authUrl.searchParams.set("prompt", "select_account");

  const callbackUrl = await chrome.identity.launchWebAuthFlow({
    url: authUrl.toString(),
    interactive: true,
  });

  if (!callbackUrl) {
    throw new Error("Google Sign-In was cancelled.");
  }

  const parsed = new URL(callbackUrl);
  const fragmentParams = new URLSearchParams(parsed.hash.slice(1));
  const oauthError = fragmentParams.get("error") || parsed.searchParams.get("error");
  if (oauthError) {
    throw new Error(
      oauthError === "access_denied"
        ? "Google Sign-In was cancelled."
        : `Google Sign-In error: ${oauthError}`
    );
  }

  const googleIdToken = fragmentParams.get("id_token") || parsed.searchParams.get("id_token");
  if (!googleIdToken) {
    throw new Error("Google did not return an ID token. Please try signing in again.");
  }

  const session = await signInWithGoogleIdToken(config.apiKey, googleIdToken, redirectUri);
  await chrome.storage.local.set({ authSession: session });
  await syncFromCloud();
  return session;
}

async function signOut() {
  await chrome.storage.local.remove(["authSession", "syncedProfile", "syncedWebRules", "lastSyncedAtMs"]);
  await applyBlockingRules(DEFAULT_SETTINGS, []);
}

async function performSyncFromCloud() {
  const session = await ensureValidSession();
  if (!session) return { signedIn: false };
  const config = AMARGUARD_FIREBASE_CONFIG;
  const uid = session.uid;
  const deviceId = await getOrCreateDeviceId();

  let profile = await firestoreGet(config, session.idToken, `users/${uid}`);
  if (!profile) {
    await firestoreCommitWrite(
      config,
      session.idToken,
      `users/${uid}`,
      {
        userId: uid,
        displayName: (session.displayName || "AmarGuard User").slice(0, 120),
        email: session.email ? session.email.slice(0, 200) : undefined,
        ...DEFAULT_SETTINGS,
        streakStartMs: Date.now(),
        lastSyncedDeviceName: "Chrome Browser",
        lastSyncedPlatform: "CHROME_EXTENSION",
      },
      { isCreate: true, includeCreatedAt: true }
    );
    profile = await firestoreGet(config, session.idToken, `users/${uid}`);
  }

  const webRules = await firestoreList(config, session.idToken, `users/${uid}/web_rules`);

  const existingDevice = await firestoreGet(config, session.idToken, `users/${uid}/devices/${deviceId}`);
  const shieldActive = profile?.shieldEnabled !== false;
  if (existingDevice) {
    await firestoreCommitWrite(
      config,
      session.idToken,
      `users/${uid}/devices/${deviceId}`,
      {
        deviceName: "Chrome Browser",
        appVersion: chrome.runtime.getManifest().version,
        shieldActive,
        lastSeenMs: Date.now(),
      },
      { isCreate: false, includeCreatedAt: false }
    );
  } else {
    await firestoreCommitWrite(
      config,
      session.idToken,
      `users/${uid}/devices/${deviceId}`,
      {
        userId: uid,
        deviceName: "Chrome Browser",
        platform: "CHROME_EXTENSION",
        appVersion: chrome.runtime.getManifest().version,
        shieldActive,
        lastSeenMs: Date.now(),
      },
      { isCreate: true, includeCreatedAt: true }
    );
  }

  const mergedSettings = { ...DEFAULT_SETTINGS, ...(profile || {}) };
  const syncedAt = Date.now();
  await chrome.storage.local.set({
    syncedProfile: mergedSettings,
    syncedWebRules: webRules,
    lastSyncedAtMs: syncedAt,
  });

  await applyBlockingRules(mergedSettings, webRules);
  return {
    signedIn: true,
    profile: mergedSettings,
    webRules,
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

  if (!settings.shieldEnabled) {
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

  await chrome.declarativeNetRequest.updateDynamicRules({
    removeRuleIds,
    addRules: addRules.slice(0, 4000),
  });
}

async function addCloudWebRule(patternInput, ruleType = "DOMAIN") {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  const config = AMARGUARD_FIREBASE_CONFIG;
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
  ]);
  if (!allowedFields.has(field)) {
    throw new Error("Unsupported protection setting.");
  }
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  const config = AMARGUARD_FIREBASE_CONFIG;
  await firestoreCommitWrite(
    config,
    session.idToken,
    `users/${session.uid}`,
    {
      [field]: Boolean(value),
      lastSyncedDeviceName: "Chrome Browser",
      lastSyncedPlatform: "CHROME_EXTENSION",
    },
    { isCreate: false }
  );
  return syncFromCloud();
}

async function deleteCloudWebRule(docId) {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  if (!docId || typeof docId !== "string") throw new Error("Invalid rule ID.");
  const config = AMARGUARD_FIREBASE_CONFIG;
  await firestoreDelete(config, session.idToken, `users/${session.uid}/web_rules/${docId}`);
  return syncFromCloud();
}

chrome.runtime.onInstalled.addListener(() => {
  chrome.alarms.clear("selfguard_cloud_sync").catch(() => {});
  chrome.alarms.create(SYNC_ALARM_NAME, { periodInMinutes: 0.5 });
  syncFromCloud().catch(() => {});
});

chrome.runtime.onStartup.addListener(() => {
  chrome.alarms.create(SYNC_ALARM_NAME, { periodInMinutes: 0.5 });
  syncFromCloud().catch(() => {});
});

chrome.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === SYNC_ALARM_NAME) {
    syncFromCloud().catch(() => {});
  }
});

chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  (async () => {
    switch (message?.type) {
      case "SIGN_IN":
        sendResponse({ ok: true, data: await startGoogleSignIn() });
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
      default:
        sendResponse({ ok: false, error: "Unknown message type" });
    }
  })().catch((err) => {
    sendResponse({ ok: false, error: err?.message || String(err) });
  });
  return true;
});
