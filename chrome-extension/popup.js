import { SELFGUARD_FIREBASE_CONFIG } from "./config.js";

const signedOutView = document.getElementById("signedOutView");
const signedInView = document.getElementById("signedInView");
const statusPill = document.getElementById("statusPill");
const syncMeta = document.getElementById("syncMeta");
const apiKeyInput = document.getElementById("apiKeyInput");
const oauthClientInput = document.getElementById("oauthClientInput");
const authError = document.getElementById("authError");
const statusMsg = document.getElementById("statusMsg");
const rulesList = document.getElementById("rulesList");

function sendMessage(payload) {
  return new Promise((resolve) => chrome.runtime.sendMessage(payload, resolve));
}

async function render() {
  const { authSession, syncedProfile, syncedWebRules, lastSyncedAtMs, firebaseConfig } =
    await chrome.storage.local.get([
      "authSession",
      "syncedProfile",
      "syncedWebRules",
      "lastSyncedAtMs",
      "firebaseConfig",
    ]);

  const cfg = { ...SELFGUARD_FIREBASE_CONFIG, ...(firebaseConfig || {}) };
  apiKeyInput.value = cfg.apiKey || "";
  oauthClientInput.value = cfg.oauthClientId || "";

  if (!authSession?.uid) {
    signedOutView.classList.remove("hidden");
    signedInView.classList.add("hidden");
    statusPill.textContent = "SIGN IN";
    statusPill.classList.remove("active");
    syncMeta.textContent = "Google Account Required";
    return;
  }

  signedOutView.classList.add("hidden");
  signedInView.classList.remove("hidden");

  document.getElementById("userName").textContent = authSession.displayName || "AmarGuard User";
  document.getElementById("userEmail").textContent = authSession.email || "";

  const profile = syncedProfile || {};
  const shieldOn = profile.shieldEnabled !== false;
  statusPill.textContent = shieldOn ? "SHIELD ON" : "PAUSED";
  statusPill.classList.toggle("active", shieldOn);
  syncMeta.textContent = lastSyncedAtMs
    ? `Synced ${new Date(lastSyncedAtMs).toLocaleTimeString()}`
    : "Cloud Sync Ready";

  document.getElementById("toggleShield").checked = shieldOn;
  document.getElementById("toggleYtShorts").checked = profile.blockYoutubeShorts !== false;
  document.getElementById("toggleIgReels").checked = profile.blockInstagramReels !== false;
  document.getElementById("toggleFbReels").checked = profile.blockFacebookReels !== false;
  document.getElementById("toggleTiktok").checked = profile.blockTiktok !== false;

  rulesList.innerHTML = "";
  const rules = (syncedWebRules || []).slice(0, 30);
  for (const rule of rules) {
    const li = document.createElement("li");
    const label = document.createElement("span");
    label.textContent = `${rule.pattern} (${rule.ruleType})`;
    const delBtn = document.createElement("button");
    delBtn.className = "btn small danger";
    delBtn.textContent = "Remove";
    delBtn.addEventListener("click", async () => {
      statusMsg.textContent = `Removing ${rule.pattern}...`;
      const res = await sendMessage({ type: "DELETE_WEB_RULE", docId: rule._docId });
      statusMsg.textContent = res?.ok ? "Removed and synced." : res?.error || "Failed";
      await render();
    });
    li.appendChild(label);
    li.appendChild(delBtn);
    rulesList.appendChild(li);
  }
}

document.getElementById("saveConfigBtn").addEventListener("click", async () => {
  await sendMessage({
    type: "SAVE_CONFIG",
    config: {
      apiKey: apiKeyInput.value.trim(),
      oauthClientId: oauthClientInput.value.trim(),
    },
  });
  authError.classList.add("hidden");
  authError.textContent = "";
});

document.getElementById("signInBtn").addEventListener("click", async () => {
  authError.classList.add("hidden");
  await sendMessage({
    type: "SAVE_CONFIG",
    config: {
      apiKey: apiKeyInput.value.trim(),
      oauthClientId: oauthClientInput.value.trim(),
    },
  });
  const res = await sendMessage({ type: "SIGN_IN" });
  if (!res?.ok) {
    authError.textContent = res?.error || "Google Sign-In failed.";
    authError.classList.remove("hidden");
  }
  await render();
});

document.getElementById("signOutBtn").addEventListener("click", async () => {
  await sendMessage({ type: "SIGN_OUT" });
  await render();
});

document.getElementById("syncBtn").addEventListener("click", async () => {
  statusMsg.textContent = "Syncing with Firestore...";
  const res = await sendMessage({ type: "SYNC_NOW" });
  statusMsg.textContent = res?.ok ? "Synced across all AmarGuard devices." : res?.error || "Sync failed";
  await render();
});

const toggleMap = [
  ["toggleShield", "shieldEnabled"],
  ["toggleYtShorts", "blockYoutubeShorts"],
  ["toggleIgReels", "blockInstagramReels"],
  ["toggleFbReels", "blockFacebookReels"],
  ["toggleTiktok", "blockTiktok"],
];

for (const [id, field] of toggleMap) {
  document.getElementById(id).addEventListener("change", async (e) => {
    statusMsg.textContent = "Updating cloud setting...";
    const res = await sendMessage({
      type: "UPDATE_TOGGLE",
      field,
      value: e.target.checked,
    });
    statusMsg.textContent = res?.ok ? "Saved across devices." : res?.error || "Update failed";
    await render();
  });
}

document.getElementById("blockCurrentBtn").addEventListener("click", async () => {
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  if (!tab?.url || !tab.url.startsWith("http")) {
    statusMsg.textContent = "Open a website tab first.";
    return;
  }
  const hostname = new URL(tab.url).hostname.replace(/^www\./, "");
  statusMsg.textContent = `Blocking ${hostname}...`;
  const res = await sendMessage({ type: "ADD_WEB_RULE", pattern: hostname, ruleType: "DOMAIN" });
  statusMsg.textContent = res?.ok ? `Blocked ${hostname} across devices.` : res?.error || "Failed";
  await render();
});

document.getElementById("addRuleBtn").addEventListener("click", async () => {
  const input = document.getElementById("ruleInput");
  const ruleType = document.getElementById("ruleTypeSelect").value;
  if (!input.value.trim()) return;
  statusMsg.textContent = "Syncing rule...";
  const res = await sendMessage({
    type: "ADD_WEB_RULE",
    pattern: input.value.trim(),
    ruleType,
  });
  if (res?.ok) {
    input.value = "";
    statusMsg.textContent = "Rule synced to Android, Chrome & Desktop.";
  } else {
    statusMsg.textContent = res?.error || "Failed to add rule.";
  }
  await render();
});

render();
