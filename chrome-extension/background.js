import { SELFGUARD_FIREBASE_CONFIG } from "./config.js";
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

const SYNC_ALARM_NAME = "selfguard_cloud_sync";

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

async function getConfig() {
  const stored = await chrome.storage.local.get(["firebaseConfig"]);
  return {
    ...SELFGUARD_FIREBASE_CONFIG,
    ...(stored.firebaseConfig || {}),
  };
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
  const config = await getConfig();
  if (!config.apiKey) return null;

  if (Date.now() < (authSession.expiresAtMs || 0)) {
    return authSession;
  }
  const refreshed = await refreshFirebaseToken(config.apiKey, authSession.refreshToken);
  const updated = { ...authSession, ...refreshed };
  await chrome.storage.local.set({ authSession: updated });
  return updated;
}

async function startGoogleSignIn() {
  const config = await getConfig();
  if (!config.apiKey) {
    throw new Error("Set your Firebase Web API Key in Extension Setup first.");
  }
  if (!config.oauthClientId) {
    throw new Error("Set your Google OAuth Client ID in Extension Setup first.");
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

  const fragment = new URL(callbackUrl).hash.slice(1);
  const params = new URLSearchParams(fragment);
  const googleIdToken = params.get("id_token");
  if (!googleIdToken) {
    throw new Error("Google did not return an ID token. Check OAuth redirect URI setup.");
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

async function syncFromCloud() {
  const session = await ensureValidSession();
  if (!session) return { signedIn: false };
  const config = await getConfig();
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
        displayName: session.displayName.slice(0, 120),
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

  // Upsert Chrome device heartbeat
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
  await chrome.storage.local.set({
    syncedProfile: mergedSettings,
    syncedWebRules: webRules,
    lastSyncedAtMs: Date.now(),
  });

  await applyBlockingRules(mergedSettings, webRules);
  return {
    signedIn: true,
    profile: mergedSettings,
    webRules,
    lastSyncedAtMs: Date.now(),
  };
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
  let nextId = 1;

  for (const rule of webRules || []) {
    if (!rule.enabled || !rule.pattern) continue;
    const type = String(rule.ruleType || "DOMAIN").toUpperCase();
    const pattern = String(rule.pattern).trim().toLowerCase();
    if (!pattern) continue;

    if (type === "DOMAIN" || type === "IP_ADDRESS") {
      addRules.push({
        id: nextId++,
        priority: 1,
        action: {
          type: "redirect",
          redirect: { url: `${blockedUrl}?reason=${encodeURIComponent(pattern)}` },
        },
        condition: {
          urlFilter: `||${pattern}`,
          resourceTypes: ["main_frame"],
        },
      });
    } else if (type === "KEYWORD") {
      addRules.push({
        id: nextId++,
        priority: 1,
        action: {
          type: "redirect",
          redirect: { url: `${blockedUrl}?reason=${encodeURIComponent("Keyword: " + pattern)}` },
        },
        condition: {
          urlFilter: pattern,
          resourceTypes: ["main_frame"],
        },
      });
    }
  }

  if (settings.blockYoutubeShorts) {
    addRules.push({
      id: nextId++,
      priority: 2,
      action: { type: "redirect", redirect: { url: `${blockedUrl}?reason=YouTube+Shorts` } },
      condition: { urlFilter: "||youtube.com/shorts", resourceTypes: ["main_frame"] },
    });
  }
  if (settings.blockFacebookReels) {
    addRules.push({
      id: nextId++,
      priority: 2,
      action: { type: "redirect", redirect: { url: `${blockedUrl}?reason=Facebook+Reels` } },
      condition: { urlFilter: "||facebook.com/reel", resourceTypes: ["main_frame"] },
    });
  }
  if (settings.blockInstagramReels) {
    addRules.push({
      id: nextId++,
      priority: 2,
      action: { type: "redirect", redirect: { url: `${blockedUrl}?reason=Instagram+Reels` } },
      condition: { urlFilter: "||instagram.com/reels", resourceTypes: ["main_frame"] },
    });
  }
  if (settings.blockTiktok) {
    addRules.push({
      id: nextId++,
      priority: 2,
      action: { type: "redirect", redirect: { url: `${blockedUrl}?reason=TikTok` } },
      condition: { urlFilter: "||tiktok.com", resourceTypes: ["main_frame"] },
    });
  }
  if (settings.blockSnapchatSpotlight) {
    addRules.push({
      id: nextId++,
      priority: 2,
      action: { type: "redirect", redirect: { url: `${blockedUrl}?reason=Snapchat+Spotlight` } },
      condition: { urlFilter: "||snapchat.com/spotlight", resourceTypes: ["main_frame"] },
    });
  }

  await chrome.declarativeNetRequest.updateDynamicRules({
    removeRuleIds,
    addRules: addRules.slice(0, 4000),
  });
}

async function addCloudWebRule(patternInput, ruleType = "DOMAIN") {
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  const config = await getConfig();
  const cleanPattern = String(patternInput || "")
    .trim()
    .toLowerCase()
    .replace(/^https?:\/\//, "")
    .replace(/^www\./, "")
    .split("/")[0];
  if (!cleanPattern) throw new Error("Enter a valid domain or keyword.");

  const docId = await buildWebRuleDocId(ruleType, cleanPattern);
  const path = `users/${session.uid}/web_rules/${docId}`;
  const existing = await firestoreGet(config, session.idToken, path);

  if (existing) {
    await firestoreCommitWrite(
      config,
      session.idToken,
      path,
      {
        pattern: cleanPattern,
        ruleType,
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
        ruleType,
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
  const session = await ensureValidSession();
  if (!session) throw new Error("Sign in with Google first.");
  const config = await getConfig();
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
  const config = await getConfig();
  await firestoreDelete(config, session.idToken, `users/${session.uid}/web_rules/${docId}`);
  return syncFromCloud();
}

chrome.runtime.onInstalled.addListener(() => {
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
      case "SAVE_CONFIG":
        await chrome.storage.local.set({ firebaseConfig: message.config });
        sendResponse({ ok: true });
        break;
      default:
        sendResponse({ ok: false, error: "Unknown message type" });
    }
  })().catch((err) => {
    sendResponse({ ok: false, error: err?.message || String(err) });
  });
  return true;
});
