const authView = document.getElementById("authView");
const dashboardView = document.getElementById("dashboardView");
const shieldPill = document.getElementById("shieldPill");
const syncMeta = document.getElementById("syncMeta");
const syncNowBtn = document.getElementById("syncNowBtn");
const signOutBtn = document.getElementById("signOutBtn");
const headerSignInBtn = document.getElementById("headerSignInBtn");
const signInBtn = document.getElementById("signInBtn");
const skipSignInBtn = document.getElementById("skipSignInBtn");
const externalAuthBox = document.getElementById("externalAuthBox");
const externalAuthHint = document.getElementById("externalAuthHint");
const externalPasteRow = document.getElementById("externalPasteRow");
const externalCallbackInput = document.getElementById("externalCallbackInput");
const completeExternalAuthBtn = document.getElementById("completeExternalAuthBtn");
const cancelSignInBtn = document.getElementById("cancelSignInBtn");
const authError = document.getElementById("authError");
const actionError = document.getElementById("actionError");
const webRuleError = document.getElementById("webRuleError");
const globalNotice = document.getElementById("globalNotice");
const appHeading = document.getElementById("appHeading");
const appBlockerTitle = document.getElementById("appBlockerTitle");
const procInput = document.getElementById("procInput");
const domainInput = document.getElementById("domainInput");
const lockProcBtn = document.getElementById("lockProcBtn");
const addDomainBtn = document.getElementById("addDomainBtn");
const extSourceSelect = document.getElementById("extSourceSelect");
const extIdRow = document.getElementById("extIdRow");
const extIdInput = document.getElementById("extIdInput");
const extUpdateUrlRow = document.getElementById("extUpdateUrlRow");
const extUpdateUrlInput = document.getElementById("extUpdateUrlInput");
const extBlockBypassToggle = document.getElementById("extBlockBypassToggle");
const extCooldownSelect = document.getElementById("extCooldownSelect");
const extLockStatus = document.getElementById("extLockStatus");
const extPolicyStatus = document.getElementById("extPolicyStatus");
const extSourceHint = document.getElementById("extSourceHint");
const extLockError = document.getElementById("extLockError");
const lockExtBtn = document.getElementById("lockExtBtn");
const requestExtUnlockBtn = document.getElementById("requestExtUnlockBtn");
const approveExtUninstallBtn = document.getElementById("approveExtUninstallBtn");
const cancelExtUnlockBtn = document.getElementById("cancelExtUnlockBtn");
const repairExtPolicyBtn = document.getElementById("repairExtPolicyBtn");
const verifyExtPolicyBtn = document.getElementById("verifyExtPolicyBtn");
let latestState = null;

function cleanError(err) {
  const raw = typeof err === "string" ? err : err?.message || String(err || "Unexpected error");
  return raw.replace(/^Error invoking remote method '[^']+':\s*(Error:\s*)?/i, "").trim();
}

function showError(el, msg) {
  if (!msg) {
    el.textContent = "";
    el.classList.add("hidden");
    return;
  }
  el.textContent = cleanError(msg);
  el.classList.remove("hidden");
}

function showNotice(msg) {
  if (!msg) {
    globalNotice.textContent = "";
    globalNotice.classList.add("hidden");
    return;
  }
  globalNotice.textContent = cleanError(msg);
  globalNotice.classList.remove("hidden");
}

function unwrapResponse(res, errorTarget = null) {
  if (!res) return null;
  if (res.state) renderState(res.state);
  if (res.ok === false) {
    const message = res.error || "Action failed. Please try again.";
    if (errorTarget) showError(errorTarget, message);
    else showNotice(message);
    return null;
  }
  if (errorTarget) showError(errorTarget, "");
  return res.state || res;
}

function createEmptyRow(text) {
  const li = document.createElement("li");
  li.className = "empty-row";
  li.textContent = text;
  return li;
}

function renderState(state) {
  if (!state) return;
  latestState = state;

  const platform = state.platform || {
    code: "WINDOWS",
    label: "Desktop",
    processPlaceholder: "e.g. discord",
  };

  appHeading.textContent = `AmarGuard for ${platform.label}`;
  document.title = `AmarGuard for ${platform.label}`;
  appBlockerTitle.textContent = `${platform.label} App Blocker`;
  procInput.placeholder = platform.processPlaceholder || "e.g. discord";

  showNotice(state.syncError || "");

  const isSignedIn = Boolean(state.session?.uid);
  const isLocalMode = !isSignedIn && Boolean(state.localMode);

  if (!isSignedIn && !isLocalMode) {
    authView.classList.remove("hidden");
    dashboardView.classList.add("hidden");
    headerSignInBtn.classList.add("hidden");
    syncNowBtn.classList.add("hidden");
    signOutBtn.classList.add("hidden");
    shieldPill.textContent = "SIGN IN";
    shieldPill.classList.remove("active");
    syncMeta.textContent = "Sign in with Google or continue locally";
    if (state.pendingAuth?.browserOpened) {
      externalAuthBox.classList.remove("hidden");
      if (state.pendingAuth.mode === "loopback") {
        externalAuthHint.textContent =
          "Finish signing in inside your default browser. It will redirect back to AmarGuard automatically.";
        externalPasteRow.classList.add("hidden");
      } else {
        externalAuthHint.textContent =
          "Opened Google Sign-In in your default browser. If you have the AmarGuard Chrome Extension installed, it will redirect back automatically. Otherwise, copy the final address bar URL after signing in and paste it below.";
        externalPasteRow.classList.remove("hidden");
      }
    } else {
      externalAuthBox.classList.add("hidden");
      externalPasteRow.classList.add("hidden");
      externalCallbackInput.value = "";
    }
    return;
  }

  externalAuthBox.classList.add("hidden");
  externalPasteRow.classList.add("hidden");
  externalCallbackInput.value = "";

  authView.classList.add("hidden");
  dashboardView.classList.remove("hidden");
  headerSignInBtn.classList.toggle("hidden", isSignedIn);
  syncNowBtn.classList.toggle("hidden", !isSignedIn);
  signOutBtn.classList.toggle("hidden", !isSignedIn);

  const profile = state.profile || {};
  const shieldOn = profile.shieldEnabled !== false;
  shieldPill.textContent = shieldOn ? "SHIELD ACTIVE" : "SHIELD PAUSED";
  shieldPill.classList.toggle("active", shieldOn);
  syncMeta.textContent = isSignedIn
    ? (state.lastSyncedAtMs
        ? `Synced ${new Date(state.lastSyncedAtMs).toLocaleTimeString()}`
        : "Connected to AmarGuard Cloud")
    : "Offline Local Mode (not synced)";

  document.getElementById("accountBanner").textContent = isSignedIn
    ? `${state.session.displayName || "User"}${state.session.email ? ` (${state.session.email})` : ""}`
    : "Offline Local Mode — Sign in with Google anytime to sync across devices";
  document.getElementById("hostsStatus").textContent = state.hostsStatus || "";

  document.getElementById("tShield").checked = shieldOn;
  document.getElementById("tYt").checked = profile.blockYoutubeShorts !== false;
  document.getElementById("tIg").checked = profile.blockInstagramReels !== false;
  document.getElementById("tFb").checked = profile.blockFacebookReels !== false;
  document.getElementById("tTiktok").checked = profile.blockTiktok !== false;

  // Render locked apps for the active desktop OS
  const desktopAppsList = document.getElementById("desktopAppsList");
  desktopAppsList.innerHTML = "";
  const desktopApps = (state.lockedApps || []).filter(
    (a) => String(a.platform).toUpperCase() === String(platform.code).toUpperCase()
  );
  if (desktopApps.length === 0) {
    desktopAppsList.appendChild(createEmptyRow(`No locked ${platform.label} apps yet.`));
  } else {
    for (const item of desktopApps) {
      const li = document.createElement("li");
      const txt = document.createElement("span");
      txt.textContent = `${item.appName} (${item.appIdentifier})`;
      const btn = document.createElement("button");
      btn.className = "btn danger";
      btn.textContent = "Unlock";
      btn.onclick = async () => {
        btn.disabled = true;
        btn.textContent = "...";
        try {
          const res = await window.amarGuardApi.unlockDesktopApp(item._docId);
          unwrapResponse(res, actionError);
        } catch (err) {
          showError(actionError, err);
        } finally {
          btn.disabled = false;
          btn.textContent = "Unlock";
        }
      };
      li.append(txt, btn);
      desktopAppsList.appendChild(li);
    }
  }

  // Render synced web rules
  const webRulesList = document.getElementById("webRulesList");
  webRulesList.innerHTML = "";
  const rules = (state.webRules || []).slice(0, 40);
  if (rules.length === 0) {
    webRulesList.appendChild(createEmptyRow("No blocked websites yet."));
  } else {
    for (const rule of rules) {
      const li = document.createElement("li");
      const txt = document.createElement("span");
      txt.textContent = `${rule.pattern} [${rule.ruleType}]`;
      const btn = document.createElement("button");
      btn.className = "btn danger";
      btn.textContent = "Remove";
      btn.onclick = async () => {
        btn.disabled = true;
        btn.textContent = "...";
        try {
          const res = await window.amarGuardApi.deleteWebRule(rule._docId);
          unwrapResponse(res, webRuleError);
        } catch (err) {
          showError(webRuleError, err);
        } finally {
          btn.disabled = false;
          btn.textContent = "Remove";
        }
      };
      li.append(txt, btn);
      webRulesList.appendChild(li);
    }
  }

  // Render linked devices
  const devicesList = document.getElementById("devicesList");
  devicesList.innerHTML = "";
  const devices = state.devices || [];
  if (devices.length === 0) {
    devicesList.appendChild(createEmptyRow("No linked devices found yet."));
  } else {
    for (const dev of devices) {
      const li = document.createElement("li");
      const txt = document.createElement("span");
      txt.textContent = `${dev.deviceName} • ${dev.platform}`;
      const pill = document.createElement("span");
      pill.className = `pill ${dev.shieldActive ? "active" : ""}`;
      pill.textContent = dev.shieldActive ? "ON" : "OFF";
      li.append(txt, pill);
      devicesList.appendChild(li);
    }
  }

  // Render Chrome Extension Organization Administrator Lock state
  const extLock = state.extensionLock || {
    enabled: false,
    extensionId: "",
    installSource: "chrome_web_store",
    updateUrl: "",
    blockBypassModes: true,
    cooldownMinutes: 15,
    unlockReadyAtMs: 0,
    policyVerified: false,
    policyBrowsers: [],
    policyStatus: "Not locked",
    bundledExtensionAvailable: false,
    bundledExtensionId: "",
    configuredCwsId: "",
  };

  if (document.activeElement !== extSourceSelect) {
    if (extLock.enabled) {
      extSourceSelect.value = extLock.installSource || "chrome_web_store";
    } else if (!extSourceSelect.dataset.userChanged) {
      extSourceSelect.value = extLock.configuredCwsId
        ? "chrome_web_store"
        : extLock.bundledExtensionAvailable
          ? "bundled_crx"
          : "chrome_web_store";
    }
  }

  const selectedSource = extSourceSelect.value;
  extIdRow.classList.toggle("hidden", selectedSource === "bundled_crx" && !extLock.enabled);
  extUpdateUrlRow.classList.toggle("hidden", selectedSource !== "custom_url");

  if (document.activeElement !== extIdInput) {
    if (extLock.extensionId) {
      extIdInput.value = extLock.extensionId;
    } else if (selectedSource === "chrome_web_store" && extLock.configuredCwsId) {
      extIdInput.value = extLock.configuredCwsId;
    }
  }
  if (document.activeElement !== extUpdateUrlInput && extLock.updateUrl && selectedSource === "custom_url") {
    extUpdateUrlInput.value = extLock.updateUrl;
  }
  if (document.activeElement !== extCooldownSelect) {
    extCooldownSelect.value = String(extLock.cooldownMinutes || 15);
  }
  if (document.activeElement !== extBlockBypassToggle) {
    extBlockBypassToggle.checked = extLock.blockBypassModes !== false;
  }

  const verifyBadge = extLock.enabled
    ? extLock.policyVerified
      ? `VERIFIED ACTIVE (${(extLock.policyBrowsers || []).join(", ") || "OS Policy"})`
      : "NOT VERIFIED IN OS POLICY — Click Repair Policy"
    : "";
  extPolicyStatus.textContent = verifyBadge
    ? `${verifyBadge} — ${extLock.policyStatus || ""}`
    : extLock.policyStatus || "";

  if (selectedSource === "bundled_crx") {
    const idLabel = extLock.bundledExtensionId ? ` (Auto ID: ${extLock.bundledExtensionId})` : "";
    extSourceHint.textContent =
      platform.code === "WINDOWS"
        ? `Signs & serves the bundled CRX3 package locally${idLabel}. Works on Edge/Brave/Chromium & managed/Enterprise Core Windows PCs. On standalone Windows Home Chrome, use a Chrome Web Store ID (even Unlisted) so Chrome never ignores off-store URLs.`
        : `Signs & serves the bundled CRX3 package locally${idLabel} for Organization Administrator force-install.`;
  } else if (selectedSource === "chrome_web_store") {
    extSourceHint.textContent =
      "Forces Chrome, Edge & Brave to install directly from Chrome Web Store as Organization Administrator (works on every Windows, macOS & Linux PC).";
  } else {
    extSourceHint.textContent =
      "Points Enterprise Policy to your hosted CRX3 updates.xml manifest URL (e.g. GitHub Releases).";
  }

  const now = Date.now();
  const isWaiting = extLock.enabled && extLock.unlockReadyAtMs > now;
  const isReadyToApprove = extLock.enabled && extLock.unlockReadyAtMs > 0 && extLock.unlockReadyAtMs <= now;

  if (!extLock.enabled) {
    extLockStatus.textContent =
      "Unlocked — click Install & Lock as Org Admin to force-install and lock the extension (requires Admin/UAC approval).";
    lockExtBtn.classList.remove("hidden");
    requestExtUnlockBtn.classList.add("hidden");
    approveExtUninstallBtn.classList.add("hidden");
    cancelExtUnlockBtn.classList.add("hidden");
    repairExtPolicyBtn.classList.add("hidden");
    verifyExtPolicyBtn.classList.add("hidden");
    extSourceSelect.disabled = false;
    extIdInput.disabled = false;
    extUpdateUrlInput.disabled = false;
    extBlockBypassToggle.disabled = false;
  } else if (isReadyToApprove) {
    extLockStatus.textContent =
      "Approval timer finished! Click Approve Uninstall to remove the Organization Administrator policy and release the extension.";
    lockExtBtn.classList.add("hidden");
    requestExtUnlockBtn.classList.add("hidden");
    approveExtUninstallBtn.classList.remove("hidden");
    cancelExtUnlockBtn.classList.remove("hidden");
    repairExtPolicyBtn.classList.add("hidden");
    verifyExtPolicyBtn.classList.remove("hidden");
    extSourceSelect.disabled = true;
    extIdInput.disabled = true;
    extUpdateUrlInput.disabled = true;
    extBlockBypassToggle.disabled = true;
  } else if (isWaiting) {
    const minsLeft = Math.max(1, Math.ceil((extLock.unlockReadyAtMs - now) / 60000));
    extLockStatus.textContent = `Organization Admin Lock active — approval timer running (~${minsLeft} min remaining).`;
    lockExtBtn.classList.add("hidden");
    requestExtUnlockBtn.classList.add("hidden");
    approveExtUninstallBtn.classList.add("hidden");
    cancelExtUnlockBtn.classList.remove("hidden");
    repairExtPolicyBtn.classList.remove("hidden");
    verifyExtPolicyBtn.classList.remove("hidden");
    extSourceSelect.disabled = true;
    extIdInput.disabled = true;
    extUpdateUrlInput.disabled = true;
    extBlockBypassToggle.disabled = true;
  } else {
    extLockStatus.textContent = `Locked by Organization Administrator (${extLock.cooldownMinutes}m timer) — uninstall, disable, Developer Mode & extension DevTools are blocked until approved here.`;
    lockExtBtn.classList.add("hidden");
    requestExtUnlockBtn.classList.remove("hidden");
    approveExtUninstallBtn.classList.add("hidden");
    cancelExtUnlockBtn.classList.add("hidden");
    repairExtPolicyBtn.classList.remove("hidden");
    verifyExtPolicyBtn.classList.remove("hidden");
    extSourceSelect.disabled = true;
    extIdInput.disabled = true;
    extUpdateUrlInput.disabled = true;
    extBlockBypassToggle.disabled = true;
  }
}

signInBtn.onclick = async () => {
  showError(authError, "");
  signInBtn.disabled = true;
  signInBtn.textContent = "Waiting for your browser...";
  try {
    const res = await window.amarGuardApi.signIn();
    unwrapResponse(res, authError);
  } catch (err) {
    showError(authError, err);
  } finally {
    signInBtn.disabled = false;
    signInBtn.textContent = "Sign in with Google";
  }
};

completeExternalAuthBtn.onclick = async () => {
  showError(authError, "");
  const pasted = externalCallbackInput.value.trim();
  if (!pasted) return;
  completeExternalAuthBtn.disabled = true;
  try {
    const res = await window.amarGuardApi.completeExternalSignIn(pasted);
    if (unwrapResponse(res, authError)) {
      externalCallbackInput.value = "";
    }
  } catch (err) {
    showError(authError, err);
  } finally {
    completeExternalAuthBtn.disabled = false;
  }
};

cancelSignInBtn.onclick = async () => {
  cancelSignInBtn.disabled = true;
  try {
    const res = await window.amarGuardApi.cancelSignIn();
    unwrapResponse(res);
  } catch (err) {
    showError(authError, err);
  } finally {
    cancelSignInBtn.disabled = false;
  }
};

skipSignInBtn.onclick = async () => {
  showError(authError, "");
  skipSignInBtn.disabled = true;
  try {
    const res = await window.amarGuardApi.skipSignIn();
    unwrapResponse(res, authError);
  } catch (err) {
    showError(authError, err);
  } finally {
    skipSignInBtn.disabled = false;
  }
};

headerSignInBtn.onclick = async () => {
  headerSignInBtn.disabled = true;
  try {
    const res = await window.amarGuardApi.openSignIn();
    unwrapResponse(res);
  } catch (err) {
    showNotice(err);
  } finally {
    headerSignInBtn.disabled = false;
  }
};

signOutBtn.onclick = async () => {
  signOutBtn.disabled = true;
  try {
    const res = await window.amarGuardApi.signOut();
    unwrapResponse(res);
  } catch (err) {
    showNotice(err);
  } finally {
    signOutBtn.disabled = false;
  }
};

syncNowBtn.onclick = async () => {
  syncNowBtn.disabled = true;
  syncNowBtn.textContent = "Syncing...";
  try {
    const res = await window.amarGuardApi.syncNow();
    unwrapResponse(res);
  } catch (err) {
    showNotice(err);
  } finally {
    syncNowBtn.disabled = false;
    syncNowBtn.textContent = "Sync Now";
  }
};

for (const [id, field] of [
  ["tShield", "shieldEnabled"],
  ["tYt", "blockYoutubeShorts"],
  ["tIg", "blockInstagramReels"],
  ["tFb", "blockFacebookReels"],
  ["tTiktok", "blockTiktok"],
]) {
  const input = document.getElementById(id);
  input.onchange = async (e) => {
    input.disabled = true;
    try {
      const res = await window.amarGuardApi.toggleField(field, e.target.checked);
      unwrapResponse(res);
    } catch (err) {
      showNotice(err);
    } finally {
      input.disabled = false;
    }
  };
}

async function handleLockProc() {
  showError(actionError, "");
  const val = procInput.value.trim();
  if (!val) return;
  lockProcBtn.disabled = true;
  lockProcBtn.textContent = "Locking...";
  try {
    const res = await window.amarGuardApi.lockDesktopApp(val, "");
    if (unwrapResponse(res, actionError)) {
      procInput.value = "";
    }
  } catch (err) {
    showError(actionError, err);
  } finally {
    lockProcBtn.disabled = false;
    lockProcBtn.textContent = "Lock App";
  }
}

lockProcBtn.onclick = handleLockProc;
procInput.addEventListener("keydown", (e) => {
  if (e.key === "Enter") handleLockProc();
});

async function handleAddDomain() {
  showError(webRuleError, "");
  const val = domainInput.value.trim();
  if (!val) return;
  addDomainBtn.disabled = true;
  addDomainBtn.textContent = "Blocking...";
  try {
    const res = await window.amarGuardApi.addWebRule(val, "DOMAIN");
    if (unwrapResponse(res, webRuleError)) {
      domainInput.value = "";
    }
  } catch (err) {
    showError(webRuleError, err);
  } finally {
    addDomainBtn.disabled = false;
    addDomainBtn.textContent = "Block Site";
  }
}

addDomainBtn.onclick = handleAddDomain;
domainInput.addEventListener("keydown", (e) => {
  if (e.key === "Enter") handleAddDomain();
});

extSourceSelect.addEventListener("change", () => {
  extSourceSelect.dataset.userChanged = "1";
  if (latestState) renderState(latestState);
});

lockExtBtn.onclick = async () => {
  showError(extLockError, "");
  lockExtBtn.disabled = true;
  lockExtBtn.textContent = "Applying Org Policy...";
  try {
    const res = await window.amarGuardApi.lockExtension(
      extIdInput.value.trim(),
      Number(extCooldownSelect.value),
      {
        installSource: extSourceSelect.value,
        customUpdateUrl: extUpdateUrlInput.value.trim(),
        blockBypassModes: extBlockBypassToggle.checked,
      }
    );
    unwrapResponse(res, extLockError);
  } catch (err) {
    showError(extLockError, err);
  } finally {
    lockExtBtn.disabled = false;
    lockExtBtn.textContent = "Install & Lock as Org Admin";
  }
};

repairExtPolicyBtn.onclick = async () => {
  showError(extLockError, "");
  repairExtPolicyBtn.disabled = true;
  repairExtPolicyBtn.textContent = "Repairing...";
  try {
    const res = await window.amarGuardApi.repairExtensionPolicy();
    unwrapResponse(res, extLockError);
  } catch (err) {
    showError(extLockError, err);
  } finally {
    repairExtPolicyBtn.disabled = false;
    repairExtPolicyBtn.textContent = "Repair Policy";
  }
};

verifyExtPolicyBtn.onclick = async () => {
  showError(extLockError, "");
  verifyExtPolicyBtn.disabled = true;
  verifyExtPolicyBtn.textContent = "Checking...";
  try {
    const res = await window.amarGuardApi.verifyExtensionPolicy();
    unwrapResponse(res, extLockError);
  } catch (err) {
    showError(extLockError, err);
  } finally {
    verifyExtPolicyBtn.disabled = false;
    verifyExtPolicyBtn.textContent = "Verify Policy";
  }
};

requestExtUnlockBtn.onclick = async () => {
  showError(extLockError, "");
  requestExtUnlockBtn.disabled = true;
  try {
    const res = await window.amarGuardApi.requestExtensionUnlock();
    unwrapResponse(res, extLockError);
  } catch (err) {
    showError(extLockError, err);
  } finally {
    requestExtUnlockBtn.disabled = false;
  }
};

cancelExtUnlockBtn.onclick = async () => {
  showError(extLockError, "");
  cancelExtUnlockBtn.disabled = true;
  try {
    const res = await window.amarGuardApi.cancelExtensionUnlock();
    unwrapResponse(res, extLockError);
  } catch (err) {
    showError(extLockError, err);
  } finally {
    cancelExtUnlockBtn.disabled = false;
  }
};

approveExtUninstallBtn.onclick = async () => {
  showError(extLockError, "");
  approveExtUninstallBtn.disabled = true;
  approveExtUninstallBtn.textContent = "Removing Policy...";
  try {
    const res = await window.amarGuardApi.approveExtensionUninstall();
    unwrapResponse(res, extLockError);
  } catch (err) {
    showError(extLockError, err);
  } finally {
    approveExtUninstallBtn.disabled = false;
    approveExtUninstallBtn.textContent = "Approve Uninstall";
  }
};

setInterval(() => {
  if (latestState?.extensionLock?.enabled && latestState.extensionLock.unlockReadyAtMs > 0) {
    renderState(latestState);
  }
}, 15_000);

window.amarGuardApi.onStateUpdated(renderState);
window.amarGuardApi
  .getState()
  .then((res) => unwrapResponse(res))
  .catch((err) => showNotice(err));
