const authView = document.getElementById("authView");
const dashboardView = document.getElementById("dashboardView");
const shieldPill = document.getElementById("shieldPill");
const syncMeta = document.getElementById("syncMeta");
const syncNowBtn = document.getElementById("syncNowBtn");
const signOutBtn = document.getElementById("signOutBtn");
const authError = document.getElementById("authError");
const actionError = document.getElementById("actionError");
const apiKeyInput = document.getElementById("apiKeyInput");
const oauthClientInput = document.getElementById("oauthClientInput");
const appHeading = document.getElementById("appHeading");
const appBlockerTitle = document.getElementById("appBlockerTitle");
const procInput = document.getElementById("procInput");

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

  apiKeyInput.value = state.config?.apiKey || "";
  oauthClientInput.value = state.config?.oauthClientId || "";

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
    `${state.session.displayName || "User"} (${state.session.email || ""})`;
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
  for (const item of desktopApps) {
    const li = document.createElement("li");
    const txt = document.createElement("span");
    txt.textContent = `${item.appName} (${item.appIdentifier})`;
    const btn = document.createElement("button");
    btn.className = "btn danger";
    btn.textContent = "Unlock";
    btn.onclick = () => window.amarGuardApi.unlockDesktopApp(item._docId).then(renderState);
    li.append(txt, btn);
    desktopAppsList.appendChild(li);
  }

  // Render synced web rules
  const webRulesList = document.getElementById("webRulesList");
  webRulesList.innerHTML = "";
  for (const rule of (state.webRules || []).slice(0, 40)) {
    const li = document.createElement("li");
    const txt = document.createElement("span");
    txt.textContent = `${rule.pattern} [${rule.ruleType}]`;
    const btn = document.createElement("button");
    btn.className = "btn danger";
    btn.textContent = "Remove";
    btn.onclick = () => window.amarGuardApi.deleteWebRule(rule._docId).then(renderState);
    li.append(txt, btn);
    webRulesList.appendChild(li);
  }

  // Render linked devices
  const devicesList = document.getElementById("devicesList");
  devicesList.innerHTML = "";
  for (const dev of state.devices || []) {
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

document.getElementById("saveCfgBtn").onclick = async () => {
  await window.amarGuardApi.saveConfig({
    apiKey: apiKeyInput.value.trim(),
    oauthClientId: oauthClientInput.value.trim(),
  });
};

document.getElementById("signInBtn").onclick = async () => {
  authError.classList.add("hidden");
  try {
    await window.amarGuardApi.saveConfig({
      apiKey: apiKeyInput.value.trim(),
      oauthClientId: oauthClientInput.value.trim(),
    });
    const next = await window.amarGuardApi.signIn();
    renderState(next);
  } catch (err) {
    authError.textContent = err?.message || String(err);
    authError.classList.remove("hidden");
  }
};

signOutBtn.onclick = () => window.amarGuardApi.signOut().then(renderState);
syncNowBtn.onclick = () => window.amarGuardApi.syncNow().then(renderState);

for (const [id, field] of [
  ["tShield", "shieldEnabled"],
  ["tYt", "blockYoutubeShorts"],
  ["tIg", "blockInstagramReels"],
  ["tFb", "blockFacebookReels"],
  ["tTiktok", "blockTiktok"],
]) {
  document.getElementById(id).onchange = (e) => {
    window.amarGuardApi.toggleField(field, e.target.checked).then(renderState);
  };
}

document.getElementById("lockProcBtn").onclick = async () => {
  actionError.classList.add("hidden");
  if (!procInput.value.trim()) return;
  try {
    const next = await window.amarGuardApi.lockDesktopApp(procInput.value.trim(), "");
    procInput.value = "";
    renderState(next);
  } catch (err) {
    actionError.textContent = err?.message || String(err);
    actionError.classList.remove("hidden");
  }
};

document.getElementById("addDomainBtn").onclick = async () => {
  const input = document.getElementById("domainInput");
  if (!input.value.trim()) return;
  const next = await window.amarGuardApi.addWebRule(input.value.trim(), "DOMAIN");
  input.value = "";
  renderState(next);
};

window.amarGuardApi.onStateUpdated(renderState);
window.amarGuardApi.getState().then(renderState);
