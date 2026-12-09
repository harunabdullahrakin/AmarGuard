const signedOutView = document.getElementById("signedOutView");
const signedInView = document.getElementById("signedInView");
const statusPill = document.getElementById("statusPill");
const syncMeta = document.getElementById("syncMeta");
const authError = document.getElementById("authError");
const statusMsg = document.getElementById("statusMsg");
const rulesList = document.getElementById("rulesList");
const signInBtn = document.getElementById("signInBtn");
const skipSignInBtn = document.getElementById("skipSignInBtn");
const openSignInBtn = document.getElementById("openSignInBtn");
const signOutBtn = document.getElementById("signOutBtn");
const syncBtn = document.getElementById("syncBtn");
const blockCurrentBtn = document.getElementById("blockCurrentBtn");
const addRuleBtn = document.getElementById("addRuleBtn");
const ruleInput = document.getElementById("ruleInput");
const ruleTypeSelect = document.getElementById("ruleTypeSelect");
const uninstallStatusText = document.getElementById("uninstallStatusText");
const uninstallTimerSelect = document.getElementById("uninstallTimerSelect");
const requestUninstallBtn = document.getElementById("requestUninstallBtn");
const uninstallActionRow = document.getElementById("uninstallActionRow");
const approveUninstallBtn = document.getElementById("approveUninstallBtn");
const cancelUninstallBtn = document.getElementById("cancelUninstallBtn");
const relockUninstallBtn = document.getElementById("relockUninstallBtn");
const extIdRow = document.getElementById("extIdRow");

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
  const { authSession, localMode, syncedProfile, syncedWebRules, lastSyncedAtMs, uninstallProtection } =
    await chrome.storage.local.get([
      "authSession",
      "localMode",
      "syncedProfile",
      "syncedWebRules",
      "lastSyncedAtMs",
      "uninstallProtection",
    ]);

  const isSignedIn = Boolean(authSession?.uid);
  const isLocalOnly = !isSignedIn && Boolean(localMode);

  if (!isSignedIn && !isLocalOnly) {
    signedOutView.classList.remove("hidden");
    signedInView.classList.add("hidden");
    statusPill.textContent = "SIGN IN";
    statusPill.classList.remove("active");
    syncMeta.textContent = "Sign in or use locally";
    return;
  }

  signedOutView.classList.add("hidden");
  signedInView.classList.remove("hidden");

  openSignInBtn.classList.toggle("hidden", isSignedIn);
  syncBtn.classList.toggle("hidden", !isSignedIn);
  signOutBtn.classList.toggle("hidden", !isSignedIn);

  document.getElementById("userName").textContent = isSignedIn
    ? (authSession.displayName || "AmarGuard User")
    : "Offline Local Mode";
  document.getElementById("userEmail").textContent = isSignedIn
    ? (authSession.email || "")
    : "Rules saved locally in Chrome";

  const profile = syncedProfile || {};
  const shieldOn = profile.shieldEnabled !== false;
  statusPill.textContent = shieldOn ? "SHIELD ON" : "PAUSED";
  statusPill.classList.toggle("active", shieldOn);
  syncMeta.textContent = isSignedIn
    ? (lastSyncedAtMs
        ? `Synced ${new Date(lastSyncedAtMs).toLocaleTimeString()}`
        : "Cloud Sync Ready")
    : "Local Mode";

  document.getElementById("toggleShield").checked = shieldOn;
  document.getElementById("toggleYtShorts").checked = profile.blockYoutubeShorts !== false;
  document.getElementById("toggleIgReels").checked = profile.blockInstagramReels !== false;
  document.getElementById("toggleFbReels").checked = profile.blockFacebookReels !== false;
  document.getElementById("toggleTiktok").checked = profile.blockTiktok !== false;

  const prot = uninstallProtection || {
    enabled: true,
    cooldownMinutes: 15,
    unlockRequestedAtMs: 0,
    unlockReadyAtMs: 0,
    approvedUntilMs: 0,
  };
  const adminRes = await sendMessage({ type: "GET_ADMIN_LOCK_STATUS" });
  const adminStatus = adminRes?.ok ? adminRes.data : null;
  const lockedByOrg = Boolean(adminStatus?.lockedByOrganization);

  const now = Date.now();
  uninstallTimerSelect.value = String(prot.cooldownMinutes || 15);
  extIdRow.textContent = `Extension ID: ${chrome.runtime.id}${
    adminStatus?.isAdminManaged ? " • Installed by Organization Admin" : ""
  }`;

  if (lockedByOrg) {
    const desktopReadyMs = Number(adminStatus?.desktopAuthority?.unlockReadyAtMs || 0);
    if (desktopReadyMs > now) {
      const minsLeft = Math.max(1, Math.ceil((desktopReadyMs - now) / 60000));
      uninstallStatusText.textContent = `Managed by Organization Administrator — Desktop unlock timer running (~${minsLeft} min left). Only AmarGuard Desktop can approve uninstall.`;
    } else if (desktopReadyMs > 0 && desktopReadyMs <= now) {
      uninstallStatusText.textContent =
        "Managed by Organization Administrator — Timer finished. Open AmarGuard Desktop and click Approve Uninstall to release the policy.";
    } else {
      uninstallStatusText.textContent =
        "Managed by Organization Administrator — Removal, disabling, and modification are locked by OS policy. Open AmarGuard Desktop to request uninstall.";
    }
    uninstallTimerSelect.disabled = true;
    requestUninstallBtn.classList.add("hidden");
    uninstallActionRow.classList.add("hidden");
    approveUninstallBtn.classList.add("hidden");
    cancelUninstallBtn.classList.add("hidden");
    relockUninstallBtn.classList.add("hidden");
  } else {
    uninstallTimerSelect.disabled = false;
    const isApproved = !prot.enabled || prot.approvedUntilMs > now;
    const isWaiting = prot.enabled && prot.unlockReadyAtMs > now;
    const isReadyToApprove = prot.enabled && prot.unlockReadyAtMs > 0 && prot.unlockReadyAtMs <= now && !isApproved;

    if (isApproved) {
      const minsLeft = Math.max(1, Math.ceil((prot.approvedUntilMs - now) / 60000));
      uninstallStatusText.textContent = prot.enabled
        ? `Uninstall approved (${minsLeft}m window open). You can now open chrome://extensions.`
        : "Uninstall protection is unlocked.";
      requestUninstallBtn.classList.add("hidden");
      uninstallActionRow.classList.remove("hidden");
      approveUninstallBtn.classList.add("hidden");
      cancelUninstallBtn.classList.add("hidden");
      relockUninstallBtn.classList.remove("hidden");
    } else if (isReadyToApprove) {
      uninstallStatusText.textContent = "Timer complete! Click Approve Uninstall to unlock chrome://extensions for 10 minutes.";
      requestUninstallBtn.classList.add("hidden");
      uninstallActionRow.classList.remove("hidden");
      approveUninstallBtn.classList.remove("hidden");
      cancelUninstallBtn.classList.remove("hidden");
      relockUninstallBtn.classList.add("hidden");
    } else if (isWaiting) {
      const minsLeft = Math.max(1, Math.ceil((prot.unlockReadyAtMs - now) / 60000));
      uninstallStatusText.textContent = `Uninstall locked — approval timer running (~${minsLeft} min remaining).`;
      requestUninstallBtn.classList.add("hidden");
      uninstallActionRow.classList.remove("hidden");
      approveUninstallBtn.classList.add("hidden");
      cancelUninstallBtn.classList.remove("hidden");
      relockUninstallBtn.classList.add("hidden");
    } else {
      uninstallStatusText.textContent = `Locked (${prot.cooldownMinutes}m timer). chrome://extensions is blocked until timer completes and uninstall is approved.`;
      requestUninstallBtn.classList.remove("hidden");
      uninstallActionRow.classList.add("hidden");
      approveUninstallBtn.classList.add("hidden");
      cancelUninstallBtn.classList.add("hidden");
      relockUninstallBtn.classList.add("hidden");
    }
  }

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

skipSignInBtn.addEventListener("click", async () => {
  skipSignInBtn.disabled = true;
  try {
    await sendMessage({ type: "SET_LOCAL_MODE", enabled: true });
    await render();
  } finally {
    skipSignInBtn.disabled = false;
  }
});

openSignInBtn.addEventListener("click", async () => {
  openSignInBtn.disabled = true;
  try {
    await sendMessage({ type: "SET_LOCAL_MODE", enabled: false });
    await render();
  } finally {
    openSignInBtn.disabled = false;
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

uninstallTimerSelect.addEventListener("change", async () => {
  uninstallTimerSelect.disabled = true;
  try {
    const res = await sendMessage({
      type: "UNINSTALL_PROTECTION",
      action: "SET_COOLDOWN",
      cooldownMinutes: Number(uninstallTimerSelect.value),
    });
    statusMsg.textContent = res?.ok
      ? `Uninstall approval timer set to ${uninstallTimerSelect.value} min.`
      : res?.error || "Could not change uninstall timer.";
  } finally {
    uninstallTimerSelect.disabled = false;
    await render();
  }
});

requestUninstallBtn.addEventListener("click", async () => {
  requestUninstallBtn.disabled = true;
  try {
    const res = await sendMessage({
      type: "UNINSTALL_PROTECTION",
      action: "REQUEST_UNLOCK",
    });
    statusMsg.textContent = res?.ok
      ? "Uninstall timer started. Extension stays locked until countdown finishes."
      : res?.error || "Failed to start uninstall timer.";
  } finally {
    requestUninstallBtn.disabled = false;
    await render();
  }
});

approveUninstallBtn.addEventListener("click", async () => {
  approveUninstallBtn.disabled = true;
  try {
    const res = await sendMessage({
      type: "UNINSTALL_PROTECTION",
      action: "APPROVE_UNINSTALL",
    });
    statusMsg.textContent = res?.ok
      ? "Uninstall approved for 10 minutes. You can now open chrome://extensions."
      : res?.error || "Uninstall cannot be approved yet.";
  } finally {
    approveUninstallBtn.disabled = false;
    await render();
  }
});

cancelUninstallBtn.addEventListener("click", async () => {
  cancelUninstallBtn.disabled = true;
  try {
    const res = await sendMessage({
      type: "UNINSTALL_PROTECTION",
      action: "CANCEL_UNLOCK",
    });
    statusMsg.textContent = res?.ok ? "Uninstall request cancelled. Lock remains active." : res?.error || "Cancel failed.";
  } finally {
    cancelUninstallBtn.disabled = false;
    await render();
  }
});

relockUninstallBtn.addEventListener("click", async () => {
  relockUninstallBtn.disabled = true;
  try {
    const res = await sendMessage({
      type: "UNINSTALL_PROTECTION",
      action: "ENABLE_LOCK",
      cooldownMinutes: Number(uninstallTimerSelect.value),
    });
    statusMsg.textContent = res?.ok ? "Uninstall protection re-locked." : res?.error || "Re-lock failed.";
  } finally {
    relockUninstallBtn.disabled = false;
    await render();
  }
});

render();
setInterval(() => {
  render().catch(() => {});
}, 15_000);

