const signedOutView = document.getElementById("signedOutView");
const signedInView = document.getElementById("signedInView");
const statusPill = document.getElementById("statusPill");
const syncMeta = document.getElementById("syncMeta");
const authError = document.getElementById("authError");
const statusMsg = document.getElementById("statusMsg");
const rulesList = document.getElementById("rulesList");
const signInBtn = document.getElementById("signInBtn");
const signOutBtn = document.getElementById("signOutBtn");
const syncBtn = document.getElementById("syncBtn");
const blockCurrentBtn = document.getElementById("blockCurrentBtn");
const addRuleBtn = document.getElementById("addRuleBtn");
const ruleInput = document.getElementById("ruleInput");
const ruleTypeSelect = document.getElementById("ruleTypeSelect");

function sendMessage(payload) {
  return new Promise((resolve) => {
    try {
      chrome.runtime.sendMessage(payload, (response) => {
        if (chrome.runtime.lastError) {
          resolve({ ok: false, error: chrome.runtime.lastError.message || "Extension busy. Try again." });
          return;
        }
        resolve(response || { ok: false, error: "No response from AmarGuard background worker." });
      });
    } catch (err) {
      resolve({ ok: false, error: err?.message || "Unexpected extension error." });
    }
  });
}

async function render() {
  const { authSession, syncedProfile, syncedWebRules, lastSyncedAtMs } =
    await chrome.storage.local.get([
      "authSession",
      "syncedProfile",
      "syncedWebRules",
      "lastSyncedAtMs",
    ]);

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
  if (rules.length === 0) {
    const empty = document.createElement("li");
    empty.className = "empty-row";
    empty.textContent = "No blocked sites or keywords yet.";
    rulesList.appendChild(empty);
  } else {
    for (const rule of rules) {
      const li = document.createElement("li");
      const label = document.createElement("span");
      label.textContent = `${rule.pattern} (${rule.ruleType})`;
      const delBtn = document.createElement("button");
      delBtn.className = "btn small danger";
      delBtn.textContent = "Remove";
      delBtn.addEventListener("click", async () => {
        delBtn.disabled = true;
        statusMsg.textContent = `Removing ${rule.pattern}...`;
        const res = await sendMessage({ type: "DELETE_WEB_RULE", docId: rule._docId });
        statusMsg.textContent = res?.ok ? "Removed and synced." : res?.error || "Failed to remove rule.";
        await render();
      });
      li.appendChild(label);
      li.appendChild(delBtn);
      rulesList.appendChild(li);
    }
  }
}

signInBtn.addEventListener("click", async () => {
  authError.classList.add("hidden");
  signInBtn.disabled = true;
  signInBtn.textContent = "Signing in...";
  try {
    const res = await sendMessage({ type: "SIGN_IN" });
    if (!res?.ok) {
      authError.textContent = res?.error || "Google Sign-In failed.";
      authError.classList.remove("hidden");
    }
  } finally {
    signInBtn.disabled = false;
    signInBtn.textContent = "Sign in with Google";
    await render();
  }
});

signOutBtn.addEventListener("click", async () => {
  signOutBtn.disabled = true;
  try {
    await sendMessage({ type: "SIGN_OUT" });
  } finally {
    signOutBtn.disabled = false;
    await render();
  }
});

syncBtn.addEventListener("click", async () => {
  syncBtn.disabled = true;
  statusMsg.textContent = "Syncing with AmarGuard Cloud...";
  try {
    const res = await sendMessage({ type: "SYNC_NOW" });
    statusMsg.textContent = res?.ok ? "Synced across all AmarGuard devices." : res?.error || "Sync failed.";
  } finally {
    syncBtn.disabled = false;
    await render();
  }
});

const toggleMap = [
  ["toggleShield", "shieldEnabled"],
  ["toggleYtShorts", "blockYoutubeShorts"],
  ["toggleIgReels", "blockInstagramReels"],
  ["toggleFbReels", "blockFacebookReels"],
  ["toggleTiktok", "blockTiktok"],
];

for (const [id, field] of toggleMap) {
  const input = document.getElementById(id);
  input.addEventListener("change", async (e) => {
    input.disabled = true;
    statusMsg.textContent = "Updating cloud setting...";
    try {
      const res = await sendMessage({
        type: "UPDATE_TOGGLE",
        field,
        value: e.target.checked,
      });
      statusMsg.textContent = res?.ok ? "Saved across devices." : res?.error || "Update failed.";
    } finally {
      input.disabled = false;
      await render();
    }
  });
}

blockCurrentBtn.addEventListener("click", async () => {
  blockCurrentBtn.disabled = true;
  try {
    const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
    if (!tab?.url || !tab.url.startsWith("http")) {
      statusMsg.textContent = "Open a website tab first.";
      return;
    }
    const hostname = new URL(tab.url).hostname.replace(/^www\./, "");
    statusMsg.textContent = `Blocking ${hostname}...`;
    const res = await sendMessage({ type: "ADD_WEB_RULE", pattern: hostname, ruleType: "DOMAIN" });
    statusMsg.textContent = res?.ok ? `Blocked ${hostname} across devices.` : res?.error || "Failed to block site.";
  } catch (err) {
    statusMsg.textContent = err?.message || "Unable to read current tab.";
  } finally {
    blockCurrentBtn.disabled = false;
    await render();
  }
});

async function handleAddRule() {
  const value = ruleInput.value.trim();
  if (!value) return;
  addRuleBtn.disabled = true;
  statusMsg.textContent = "Syncing rule...";
  try {
    const res = await sendMessage({
      type: "ADD_WEB_RULE",
      pattern: value,
      ruleType: ruleTypeSelect.value,
    });
    if (res?.ok) {
      ruleInput.value = "";
      statusMsg.textContent = "Rule synced to Android, Chrome & Desktop.";
    } else {
      statusMsg.textContent = res?.error || "Failed to add rule.";
    }
  } finally {
    addRuleBtn.disabled = false;
    await render();
  }
}

addRuleBtn.addEventListener("click", handleAddRule);
ruleInput.addEventListener("keydown", (e) => {
  if (e.key === "Enter") handleAddRule();
});

render();
