const authView = document.getElementById("authView");
const dashboardView = document.getElementById("dashboardView");
const shieldPill = document.getElementById("shieldPill");
const syncMeta = document.getElementById("syncMeta");
const syncNowBtn = document.getElementById("syncNowBtn");
const signOutBtn = document.getElementById("signOutBtn");
const signInBtn = document.getElementById("signInBtn");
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

  if (!state.session?.uid) {
    authView.classList.remove("hidden");
    dashboardView.classList.add("hidden");
    syncNowBtn.classList.add("hidden");
    signOutBtn.classList.add("hidden");
    shieldPill.textContent = "SIGN IN";
    shieldPill.classList.remove("active");
    syncMeta.textContent = "Sign in with Google to sync devices";
    return;
  }

  authView.classList.add("hidden");
  dashboardView.classList.remove("hidden");
  syncNowBtn.classList.remove("hidden");
  signOutBtn.classList.remove("hidden");

  const profile = state.profile || {};
  const shieldOn = profile.shieldEnabled !== false;
  shieldPill.textContent = shieldOn ? "SHIELD ACTIVE" : "SHIELD PAUSED";
  shieldPill.classList.toggle("active", shieldOn);
  syncMeta.textContent = state.lastSyncedAtMs
    ? `Synced ${new Date(state.lastSyncedAtMs).toLocaleTimeString()}`
    : "Connected to AmarGuard Cloud";

  document.getElementById("accountBanner").textContent =
    `${state.session.displayName || "User"}${state.session.email ? ` (${state.session.email})` : ""}`;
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
}

signInBtn.onclick = async () => {
  showError(authError, "");
  signInBtn.disabled = true;
  signInBtn.textContent = "Opening Google Sign-In...";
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

window.amarGuardApi.onStateUpdated(renderState);
window.amarGuardApi
  .getState()
  .then((res) => unwrapResponse(res))
  .catch((err) => showNotice(err));
