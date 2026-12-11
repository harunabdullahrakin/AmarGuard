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
const devicesCard = document.getElementById("devicesCard");
const devicesSummary = document.getElementById("devicesSummary");
const devicesList = document.getElementById("devicesList");
const scheduleBadge = document.getElementById("scheduleBadge");
const toggleScheduleEnabled = document.getElementById("toggleScheduleEnabled");
const toggleScheduleOnlyWindow = document.getElementById("toggleScheduleOnlyWindow");
const schedStartInput = document.getElementById("schedStartInput");
const schedEndInput = document.getElementById("schedEndInput");
const saveScheduleBtn = document.getElementById("saveScheduleBtn");
const scheduleTzMeta = document.getElementById("scheduleTzMeta");

const DEVICE_ONLINE_WINDOW_MS = 180_000;
const WEEKDAY_SHORT_TO_INDEX = { Sun: 0, Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6 };

function minutesToTimeInput(mins) {
  const clamped = Math.max(0, Math.min(1439, Math.round(Number(mins) || 0)));
  return `${String(Math.floor(clamped / 60)).padStart(2, "0")}:${String(clamped % 60).padStart(2, "0")}`;
}

function timeInputToMinutes(val, fallback) {
  const match = /^(\d{1,2}):(\d{2})$/.exec(String(val || "").trim());
  if (!match) return fallback;
  return Math.max(0, Math.min(23, Number(match[1]))) * 60 + Math.max(0, Math.min(59, Number(match[2])));
}

function evaluatePopupSchedule(profile) {
  const sysTz = Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
  let resolvedTz = sysTz;
  const candidate = String(profile?.scheduleTimeZoneId || "").trim();
  if (candidate) {
    try {
      new Intl.DateTimeFormat("en-US", { timeZone: candidate }).format(new Date());
      resolvedTz = candidate;
    } catch {
      resolvedTz = sysTz;
    }
  }
  const now = new Date();
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: resolvedTz,
    weekday: "short",
    hour: "2-digit",
    minute: "2-digit",
    hourCycle: "h23",
  }).formatToParts(now);
  let weekday = "Sun";
  let hour = 0;
  let minute = 0;
  for (const p of parts) {
    if (p.type === "weekday") weekday = p.value;
    else if (p.type === "hour") hour = Number(p.value) % 24;
    else if (p.type === "minute") minute = Number(p.value) % 60;
  }
  const dayIdx = WEEKDAY_SHORT_TO_INDEX[weekday] ?? now.getDay();
  const minuteOfDay = hour * 60 + minute;
  const start = Math.max(0, Math.min(1439, Math.round(Number(profile?.scheduleStartMinutes ?? 22 * 60))));
  const end = Math.max(0, Math.min(1439, Math.round(Number(profile?.scheduleEndMinutes ?? 6 * 60))));
  const daysMask = Math.max(1, Math.min(127, Math.round(Number(profile?.scheduleDaysMask ?? 127))));
  const todayBit = 1 << dayIdx;
  const yesterdayBit = 1 << ((dayIdx + 6) % 7);

  let inWindow = false;
  if (profile?.scheduleEnabled) {
    if (start === end) inWindow = (daysMask & todayBit) !== 0;
    else if (start < end) inWindow = (daysMask & todayBit) !== 0 && minuteOfDay >= start && minuteOfDay < end;
    else if (minuteOfDay >= start) inWindow = (daysMask & todayBit) !== 0;
    else if (minuteOfDay < end) inWindow = (daysMask & yesterdayBit) !== 0;
  }
  const pausedOutside =
    profile?.shieldEnabled !== false &&
    Boolean(profile?.scheduleEnabled) &&
    profile?.scheduleBlockOnlyDuringWindow !== false &&
    !inWindow;
  const clock = `${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`;
  return { resolvedTz, clock, inWindow, pausedOutside };
}

function formatRelativeTime(ms) {
  const diff = Math.max(0, Date.now() - Number(ms || 0));
  if (!ms) return "never";
  if (diff < 60_000) return "just now";
  const mins = Math.floor(diff / 60_000);
  if (mins < 60) return `${mins}m ago`;
  const hrs = Math.floor(mins / 60);
  if (hrs < 24) return `${hrs}h ago`;
  return `${Math.floor(hrs / 24)}d ago`;
}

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
  const {
    authSession,
    localMode,
    deviceId,
    syncedProfile,
    syncedWebRules,
    syncedDevices,
    lastSyncedAtMs,
    uninstallProtection,
  } = await chrome.storage.local.get([
    "authSession",
    "localMode",
    "deviceId",
    "syncedProfile",
    "syncedWebRules",
    "syncedDevices",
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
  devicesCard.classList.toggle("hidden", !isSignedIn);

  document.getElementById("userName").textContent = isSignedIn
    ? (authSession.displayName || "AmarGuard User")
    : "Offline Local Mode";
  document.getElementById("userEmail").textContent = isSignedIn
    ? (authSession.email || "")
    : "Rules saved locally in Chrome";

  const profile = syncedProfile || {};
  const shieldOn = profile.shieldEnabled !== false;
  const sched = evaluatePopupSchedule(profile);
  if (!shieldOn) {
    statusPill.textContent = "PAUSED";
    statusPill.classList.remove("active");
  } else if (sched.pausedOutside) {
    statusPill.textContent = "SCHED PAUSED";
    statusPill.classList.remove("active");
  } else {
    statusPill.textContent = "SHIELD ON";
    statusPill.classList.add("active");
  }
  syncMeta.textContent = isSignedIn
    ? (lastSyncedAtMs
        ? `Synced ${new Date(lastSyncedAtMs).toLocaleTimeString()}`
        : "Cloud Sync Ready")
    : "Local Mode";

  document.getElementById("toggleShield").checked = shieldOn;
  document.getElementById("toggleNude").checked = profile.blockNudeContent !== false;
  document.getElementById("toggleSemiNude").checked = profile.blockSemiNudeContent !== false;
  document.getElementById("toggleYtShorts").checked = profile.blockYoutubeShorts !== false;
  document.getElementById("toggleIgReels").checked = profile.blockInstagramReels !== false;
  document.getElementById("toggleFbReels").checked = profile.blockFacebookReels !== false;
  document.getElementById("toggleTiktok").checked = profile.blockTiktok !== false;
  document.getElementById("toggleSnapchat").checked = Boolean(profile.blockSnapchatSpotlight);

  toggleScheduleEnabled.checked = Boolean(profile.scheduleEnabled);
  toggleScheduleOnlyWindow.checked = profile.scheduleBlockOnlyDuringWindow !== false;
  if (document.activeElement !== schedStartInput) {
    schedStartInput.value = minutesToTimeInput(profile.scheduleStartMinutes ?? 22 * 60);
  }
  if (document.activeElement !== schedEndInput) {
    schedEndInput.value = minutesToTimeInput(profile.scheduleEndMinutes ?? 6 * 60);
  }
  if (profile.scheduleEnabled) {
    scheduleBadge.textContent = sched.inWindow
      ? "BLOCKING NOW"
      : profile.scheduleBlockOnlyDuringWindow !== false
        ? "PAUSED"
        : "24/7";
    scheduleBadge.classList.toggle("active", sched.inWindow || profile.scheduleBlockOnlyDuringWindow === false);
  } else {
    scheduleBadge.textContent = "OFF";
    scheduleBadge.classList.remove("active");
  }
  scheduleTzMeta.textContent = `Timezone: ${sched.resolvedTz} • Now ${sched.clock}`;

  if (isSignedIn) {
    const nowMs = Date.now();
    const devices = Array.isArray(syncedDevices) ? syncedDevices : [];
    const onlineCount = devices.filter(
      (d) => d._docId === deviceId || nowMs - Number(d.lastSeenMs || 0) <= DEVICE_ONLINE_WINDOW_MS
    ).length;
    devicesSummary.textContent = `${onlineCount} online • ${devices.length} linked`;
    devicesList.innerHTML = "";
    if (devices.length === 0) {
      const empty = document.createElement("li");
      empty.className = "empty-row";
      empty.textContent = "Click Sync to register this browser.";
      devicesList.appendChild(empty);
    } else {
      for (const dev of devices) {
        const isCurrent = dev._docId === deviceId;
        const isOnline = isCurrent || nowMs - Number(dev.lastSeenMs || 0) <= DEVICE_ONLINE_WINDOW_MS;
        const li = document.createElement("li");
        const label = document.createElement("span");
        label.textContent = `${dev.deviceName || dev.platform}${isCurrent ? " (This)" : ""} • ${formatRelativeTime(dev.lastSeenMs)}`;
        const badge = document.createElement("span");
        badge.className = `pill ${isOnline ? "active" : ""}`;
        badge.textContent = isOnline ? "ONLINE" : "OFFLINE";
        li.appendChild(label);
        li.appendChild(badge);
        devicesList.appendChild(li);
      }
    }
  }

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
  ["toggleNude", "blockNudeContent"],
  ["toggleSemiNude", "blockSemiNudeContent"],
  ["toggleYtShorts", "blockYoutubeShorts"],
  ["toggleIgReels", "blockInstagramReels"],
  ["toggleFbReels", "blockFacebookReels"],
  ["toggleTiktok", "blockTiktok"],
  ["toggleSnapchat", "blockSnapchatSpotlight"],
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

async function savePopupSchedule() {
  saveScheduleBtn.disabled = true;
  statusMsg.textContent = "Saving time-based block...";
  try {
    const res = await sendMessage({
      type: "UPDATE_SCHEDULE",
      payload: {
        scheduleEnabled: toggleScheduleEnabled.checked,
        scheduleBlockOnlyDuringWindow: toggleScheduleOnlyWindow.checked,
        scheduleStartMinutes: timeInputToMinutes(schedStartInput.value, 22 * 60),
        scheduleEndMinutes: timeInputToMinutes(schedEndInput.value, 6 * 60),
      },
    });
    statusMsg.textContent = res?.ok ? "Time-based block synced across devices." : res?.error || "Failed to save schedule.";
  } finally {
    saveScheduleBtn.disabled = false;
    await render();
  }
}

toggleScheduleEnabled.addEventListener("change", savePopupSchedule);
toggleScheduleOnlyWindow.addEventListener("change", savePopupSchedule);
saveScheduleBtn.addEventListener("click", savePopupSchedule);

render();
setInterval(() => {
  render().catch(() => {});
}, 15_000);

