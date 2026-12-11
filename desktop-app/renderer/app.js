const authView = document.getElementById("authView");
const dashboardView = document.getElementById("dashboardView");
const shieldPill = document.getElementById("shieldPill");
const versionBadge = document.getElementById("versionBadge");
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
const strictError = document.getElementById("strictError");
const calmError = document.getElementById("calmError");
const globalNotice = document.getElementById("globalNotice");
const appHeading = document.getElementById("appHeading");
const appBlockerTitle = document.getElementById("appBlockerTitle");
const procInput = document.getElementById("procInput");
const appLockDurationSelect = document.getElementById("appLockDurationSelect");
const appPresetsRow = document.getElementById("appPresetsRow");
const ruleTypeSelect = document.getElementById("ruleTypeSelect");
const domainInput = document.getElementById("domainInput");
const lockProcBtn = document.getElementById("lockProcBtn");
const addDomainBtn = document.getElementById("addDomainBtn");

// Update banner & card elements
const updateBanner = document.getElementById("updateBanner");
const updateBannerTitle = document.getElementById("updateBannerTitle");
const updateBannerSub = document.getElementById("updateBannerSub");
const updateProgressWrap = document.getElementById("updateProgressWrap");
const updateProgressBar = document.getElementById("updateProgressBar");
const bannerInstallUpdateBtn = document.getElementById("bannerInstallUpdateBtn");
const bannerOpenReleaseBtn = document.getElementById("bannerOpenReleaseBtn");
const bannerDismissUpdateBtn = document.getElementById("bannerDismissUpdateBtn");
const updateCardPill = document.getElementById("updateCardPill");
const updateCardStatus = document.getElementById("updateCardStatus");
const updateCardNotes = document.getElementById("updateCardNotes");
const updateCardProgressWrap = document.getElementById("updateCardProgressWrap");
const updateCardProgressBar = document.getElementById("updateCardProgressBar");
const updateCardError = document.getElementById("updateCardError");
const checkUpdateBtn = document.getElementById("checkUpdateBtn");
const cardInstallUpdateBtn = document.getElementById("cardInstallUpdateBtn");
const cardOpenReleaseBtn = document.getElementById("cardOpenReleaseBtn");

// Shield, Streak, Strict, Warning, Partner elements
const strictStatusPill = document.getElementById("strictStatusPill");
const strictLockInfo = document.getElementById("strictLockInfo");
const streakDaysBadge = document.getElementById("streakDaysBadge");
const statCurrentStreak = document.getElementById("statCurrentStreak");
const statBestStreak = document.getElementById("statBestStreak");
const statTotalBlocks = document.getElementById("statTotalBlocks");
const checkInStreakBtn = document.getElementById("checkInStreakBtn");
const resetStreakBtn = document.getElementById("resetStreakBtn");
const warningThresholdSelect = document.getElementById("warningThresholdSelect");
const lockdownMinsSelect = document.getElementById("lockdownMinsSelect");
const saveWarningBtn = document.getElementById("saveWarningBtn");
const partnerNameInput = document.getElementById("partnerNameInput");
const partnerContactInput = document.getElementById("partnerContactInput");
const savePartnerBtn = document.getElementById("savePartnerBtn");
const partnerMsg = document.getElementById("partnerMsg");

// Exact Time-Based Block (Timezone-Aware)
const scheduleStatusPill = document.getElementById("scheduleStatusPill");
const tScheduleEnabled = document.getElementById("tScheduleEnabled");
const tScheduleOnlyDuring = document.getElementById("tScheduleOnlyDuring");
const scheduleStartInput = document.getElementById("scheduleStartInput");
const scheduleEndInput = document.getElementById("scheduleEndInput");
const scheduleDaysRow = document.getElementById("scheduleDaysRow");
const scheduleTzSelect = document.getElementById("scheduleTzSelect");
const scheduleTzLiveInfo = document.getElementById("scheduleTzLiveInfo");
const saveScheduleBtn = document.getElementById("saveScheduleBtn");
const useDeviceTzBtn = document.getElementById("useDeviceTzBtn");
const scheduleMsg = document.getElementById("scheduleMsg");
const scheduleError = document.getElementById("scheduleError");
let scheduleDraftMask = 127;
let scheduleDirty = false;

const COMMON_IANA_TIMEZONES = [
  "Asia/Dhaka",
  "Asia/Kolkata",
  "Asia/Karachi",
  "Asia/Dubai",
  "Asia/Riyadh",
  "Asia/Singapore",
  "Asia/Jakarta",
  "Asia/Tokyo",
  "Asia/Seoul",
  "Asia/Shanghai",
  "Europe/London",
  "Europe/Paris",
  "Europe/Berlin",
  "Europe/Istanbul",
  "America/New_York",
  "America/Chicago",
  "America/Denver",
  "America/Los_Angeles",
  "America/Toronto",
  "America/Sao_Paulo",
  "Australia/Sydney",
  "Pacific/Auckland",
  "Africa/Cairo",
  "UTC",
];

function minutesToTimeInput(mins) {
  const clamped = Math.max(0, Math.min(1439, Math.round(Number(mins) || 0)));
  const h = Math.floor(clamped / 60);
  const m = clamped % 60;
  return `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}`;
}

function timeInputToMinutes(val, fallback) {
  const match = /^(\d{1,2}):(\d{2})$/.exec(String(val || "").trim());
  if (!match) return fallback;
  const h = Math.max(0, Math.min(23, Number(match[1])));
  const m = Math.max(0, Math.min(59, Number(match[2])));
  return h * 60 + m;
}

function populateTimezoneSelect(systemTz, currentTz) {
  let supported = COMMON_IANA_TIMEZONES;
  try {
    if (typeof Intl.supportedValuesOf === "function") {
      const all = Intl.supportedValuesOf("timeZone");
      if (Array.isArray(all) && all.length > 0) supported = all;
    }
  } catch {
    // Fallback to common list
  }
  const unique = new Set([systemTz || "UTC", ...COMMON_IANA_TIMEZONES, ...supported]);
  if (currentTz) unique.add(currentTz);
  const ordered = Array.from(unique).filter(Boolean).sort();

  const cacheKey = `${systemTz || ""}|${ordered.length}`;
  if (scheduleTzSelect.dataset.populated === cacheKey) return;
  scheduleTzSelect.dataset.populated = cacheKey;
  scheduleTzSelect.innerHTML = "";

  const autoOpt = document.createElement("option");
  autoOpt.value = "";
  autoOpt.textContent = `Auto-detect Device Timezone (${systemTz || "UTC"})`;
  scheduleTzSelect.appendChild(autoOpt);

  for (const tz of ordered) {
    const opt = document.createElement("option");
    opt.value = tz;
    opt.textContent = tz;
    scheduleTzSelect.appendChild(opt);
  }
}

function renderScheduleDayChips(mask) {
  scheduleDaysRow.querySelectorAll(".day-chip").forEach((btn) => {
    const bit = Number(btn.dataset.dayBit || 0);
    btn.classList.toggle("selected", (mask & bit) !== 0);
  });
}

// Visual & DNS
const visualModeSelect = document.getElementById("visualModeSelect");
const visualSensSelect = document.getElementById("visualSensSelect");
const saveVisualBtn = document.getElementById("saveVisualBtn");
const dnsProfileSelect = document.getElementById("dnsProfileSelect");
const saveDnsBtn = document.getElementById("saveDnsBtn");

// Calm Mode
const calmStatusPill = document.getElementById("calmStatusPill");
const calmTimerDisplay = document.getElementById("calmTimerDisplay");
const tCalmPreventExit = document.getElementById("tCalmPreventExit");
const stopCalmBtn = document.getElementById("stopCalmBtn");

// Devices & Events
const tabOnlineBadge = document.getElementById("tabOnlineBadge");
const devicesCountBadge = document.getElementById("devicesCountBadge");

// Parent Emergency Email Unlock
const parentEmailStatusPill = document.getElementById("parentEmailStatusPill");
const parentSetupBox = document.getElementById("parentSetupBox");
const parentActiveBox = document.getElementById("parentActiveBox");
const parentEmailInput = document.getElementById("parentEmailInput");
const saveParentEmailBtn = document.getElementById("saveParentEmailBtn");
const parentEmailMasked = document.getElementById("parentEmailMasked");
const parentLockStateText = document.getElementById("parentLockStateText");
const parentDeliveryHint = document.getElementById("parentDeliveryHint");
const sendParentCodeBtn = document.getElementById("sendParentCodeBtn");
const lockParentEmailBtn = document.getElementById("lockParentEmailBtn");
const parentCodeStatus = document.getElementById("parentCodeStatus");
const parentCodeInput = document.getElementById("parentCodeInput");
const verifyParentCodeBtn = document.getElementById("verifyParentCodeBtn");
const parentUnlockError = document.getElementById("parentUnlockError");
const parentUnlockSuccess = document.getElementById("parentUnlockSuccess");

// Chrome Extension Org Admin Lock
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

// Tab switching
document.querySelectorAll(".tab-btn").forEach((btn) => {
  btn.addEventListener("click", () => {
    const tab = btn.dataset.tab;
    document.querySelectorAll(".tab-btn").forEach((b) => b.classList.toggle("active", b.dataset.tab === tab));
    document.querySelectorAll(".tab-panel").forEach((p) => p.classList.toggle("active", p.dataset.panel === tab));
  });
});

function cleanError(err) {
  const raw = typeof err === "string" ? err : err?.message || String(err || "Unexpected error");
  return raw.replace(/^Error invoking remote method '[^']+':\s*(Error:\s*)?/i, "").trim();
}

function showError(el, msg) {
  if (!el) return;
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

function formatDurationRemaining(untilMs) {
  const diff = Math.max(0, Number(untilMs || 0) - Date.now());
  if (diff <= 0) return "Expired";
  const totalSec = Math.ceil(diff / 1000);
  const days = Math.floor(totalSec / 86400);
  const hrs = Math.floor((totalSec % 86400) / 3600);
  const mins = Math.floor((totalSec % 3600) / 60);
  const secs = totalSec % 60;
  if (days > 0) return `${days}d ${hrs}h ${mins}m`;
  if (hrs > 0) return `${hrs}h ${mins}m ${secs}s`;
  return `${mins}m ${String(secs).padStart(2, "0")}s`;
}

function formatRelativeTime(ms) {
  if (!ms) return "never";
  const diff = Math.max(0, Date.now() - Number(ms));
  if (diff < 60_000) return "just now";
  const mins = Math.floor(diff / 60_000);
  if (mins < 60) return `${mins}m ago`;
  const hrs = Math.floor(mins / 60);
  if (hrs < 24) return `${hrs}h ago`;
  return `${Math.floor(hrs / 24)}d ago`;
}

function renderUpdateUi(state) {
  const upd = state.update || {};
  const currentVer = state.appVersion || upd.currentVersion || "1.0.0";
  versionBadge.textContent = `v${currentVer}`;

  const isReady = Boolean(upd.readyToInstall);
  const showBanner =
    Boolean(upd.available) &&
    upd.dismissedVersion !== upd.latestVersion;
  updateBanner.classList.toggle("hidden", !showBanner);

  if (showBanner) {
    updateBannerTitle.textContent = isReady
      ? `AmarGuard v${upd.latestVersion} is ready to install`
      : upd.downloading
        ? `Downloading AmarGuard v${upd.latestVersion}…`
        : `AmarGuard v${upd.latestVersion} is available (installed: v${currentVer})`;
    updateBannerSub.textContent = isReady
      ? `${upd.assetName || "Installer"} is downloaded on this PC. Click Install Now to upgrade.`
      : upd.downloading
        ? `Downloading ${upd.assetName || "installer"}… ${upd.downloadProgress || 0}%`
        : upd.assetName
          ? `Click Allow & Download to fetch ${upd.assetName}, then install when ready.`
          : "A new release is available on GitHub Releases.";
    updateProgressWrap.classList.toggle("hidden", !upd.downloading);
    updateProgressBar.style.width = `${Math.min(100, Math.max(0, upd.downloadProgress || 0))}%`;
    bannerInstallUpdateBtn.disabled = Boolean(upd.downloading);
    bannerInstallUpdateBtn.textContent = isReady
      ? "Install Now"
      : upd.downloading
        ? `Downloading ${upd.downloadProgress || 0}%`
        : "Allow & Download";
  }

  // Dedicated Updates card in Security tab
  if (isReady) {
    updateCardPill.textContent = `v${upd.latestVersion} READY TO INSTALL`;
    updateCardPill.className = "pill active";
  } else if (upd.downloading) {
    updateCardPill.textContent = `DOWNLOADING ${upd.downloadProgress || 0}%`;
    updateCardPill.className = "pill";
  } else if (upd.available) {
    updateCardPill.textContent = `v${upd.latestVersion} AVAILABLE`;
    updateCardPill.className = "pill";
  } else if (upd.checking) {
    updateCardPill.textContent = "CHECKING...";
    updateCardPill.className = "pill";
  } else {
    updateCardPill.textContent = "UP TO DATE";
    updateCardPill.className = "pill active";
  }

  updateCardStatus.textContent = isReady
    ? `Installed: v${currentVer} → v${upd.latestVersion} downloaded automatically (${upd.assetName || "Installer"}). Click Install Now to upgrade.`
    : upd.downloading
      ? `Installed: v${currentVer} → Downloading v${upd.latestVersion} automatically (${upd.downloadProgress || 0}%)…`
      : upd.available
        ? `Installed: v${currentVer} → Latest GitHub Release: v${upd.latestVersion} (${upd.assetName || "Release package"}).`
        : `Installed: v${currentVer} • Repo: ${state.githubRepo || "harunabdullahrakin/selfguard"}${
            upd.lastCheckedAtMs ? ` • Checked ${formatRelativeTime(upd.lastCheckedAtMs)}` : ""
          }`;

  if (upd.available && upd.releaseNotes) {
    updateCardNotes.textContent = upd.releaseNotes.slice(0, 420);
    updateCardNotes.classList.remove("hidden");
  } else {
    updateCardNotes.classList.add("hidden");
  }

  updateCardProgressWrap.classList.toggle("hidden", !upd.downloading);
  updateCardProgressBar.style.width = `${Math.min(100, Math.max(0, upd.downloadProgress || 0))}%`;
  cardInstallUpdateBtn.classList.toggle("hidden", !upd.available);
  cardInstallUpdateBtn.disabled = Boolean(upd.downloading);
  cardInstallUpdateBtn.textContent = isReady
    ? "Install Now"
    : upd.downloading
      ? `Downloading ${upd.downloadProgress || 0}%`
      : "Download & Install Update";
  checkUpdateBtn.disabled = Boolean(upd.checking || upd.downloading);
  showError(updateCardError, upd.error || "");
}

function renderAppPresets(platformCode) {
  const presets =
    platformCode === "WINDOWS"
      ? [
          { label: "Discord", proc: "discord.exe" },
          { label: "Steam", proc: "steam.exe" },
          { label: "Telegram", proc: "telegram.exe" },
          { label: "Spotify", proc: "spotify.exe" },
          { label: "Epic Games", proc: "EpicGamesLauncher.exe" },
        ]
      : platformCode === "MACOS"
        ? [
            { label: "Discord", proc: "Discord" },
            { label: "Steam", proc: "steam_osx" },
            { label: "Telegram", proc: "Telegram" },
            { label: "Spotify", proc: "Spotify" },
          ]
        : [
            { label: "Discord", proc: "discord" },
            { label: "Steam", proc: "steam" },
            { label: "Telegram", proc: "telegram-desktop" },
            { label: "Spotify", proc: "spotify" },
          ];

  if (appPresetsRow.dataset.platform === platformCode) return;
  appPresetsRow.dataset.platform = platformCode;
  appPresetsRow.innerHTML = "";
  for (const preset of presets) {
    const btn = document.createElement("button");
    btn.className = "btn secondary sm";
    btn.textContent = `+ ${preset.label}`;
    btn.onclick = async () => {
      showError(actionError, "");
      btn.disabled = true;
      try {
        const mins = Number(appLockDurationSelect.value || 0);
        const res = await window.amarGuardApi.lockDesktopApp(preset.proc, preset.label, mins);
        unwrapResponse(res, actionError);
      } catch (err) {
        showError(actionError, err);
      } finally {
        btn.disabled = false;
      }
    };
    appPresetsRow.appendChild(btn);
  }
}

function renderState(state) {
  if (!state) return;
  latestState = state;

  const platform = state.platform || {
    code: "WINDOWS",
    label: "Desktop",
    processPlaceholder: "e.g. discord.exe",
  };

  appHeading.textContent = `AmarGuard for ${platform.label}`;
  document.title = `AmarGuard for ${platform.label}`;
  appBlockerTitle.textContent = `${platform.label} App Blocker`;
  procInput.placeholder = platform.processPlaceholder || "e.g. discord.exe";

  renderUpdateUi(state);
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
      externalAuthHint.textContent =
        "Opened Google Sign-In in your default browser. If you have the AmarGuard Chrome Extension installed, it will redirect back automatically. Otherwise, copy the final address bar URL after signing in and paste it below.";
      externalPasteRow.classList.remove("hidden");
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

  const now = Date.now();
  const profile = state.profile || {};
  const shieldOn = profile.shieldEnabled !== false;
  const schedStatus = state.scheduleStatus || {};
  const strictActive = Boolean(profile.strictModeActive) && Number(profile.masterLockUntilMs || 0) > now;
  const calmActive = Boolean(profile.calmModeActive) && Number(profile.calmModeUntilMs || 0) > now;

  if (!shieldOn) {
    shieldPill.textContent = "SHIELD PAUSED";
    shieldPill.classList.remove("active");
  } else if (schedStatus.pausedOutsideSchedule) {
    shieldPill.textContent = "SCHEDULE PAUSED";
    shieldPill.classList.remove("active");
  } else {
    shieldPill.textContent = "SHIELD ACTIVE";
    shieldPill.classList.add("active");
  }
  syncMeta.textContent = isSignedIn
    ? (state.lastSyncedAtMs
        ? `Synced ${new Date(state.lastSyncedAtMs).toLocaleTimeString()}`
        : "Connected to AmarGuard Cloud")
    : "Offline Local Mode (not synced)";

  document.getElementById("accountBanner").textContent = isSignedIn
    ? `${state.session.displayName || "User"}${state.session.email ? ` (${state.session.email})` : ""}`
    : "Offline Local Mode — Sign in with Google anytime to sync across devices";
  document.getElementById("hostsStatus").textContent = state.hostsStatus || "";

  // Toggles
  document.getElementById("tShield").checked = shieldOn;
  document.getElementById("tNudeHome").checked = profile.blockNudeContent !== false;
  document.getElementById("tSemiNudeHome").checked = profile.blockSemiNudeContent !== false;
  document.getElementById("tNude").checked = profile.blockNudeContent !== false;
  document.getElementById("tSemiNude").checked = profile.blockSemiNudeContent !== false;
  document.getElementById("tYt").checked = profile.blockYoutubeShorts !== false;
  document.getElementById("tIg").checked = profile.blockInstagramReels !== false;
  document.getElementById("tFb").checked = profile.blockFacebookReels !== false;
  document.getElementById("tTiktok").checked = profile.blockTiktok !== false;
  document.getElementById("tSnap").checked = Boolean(profile.blockSnapchatSpotlight);
  tCalmPreventExit.checked = profile.calmPreventExit !== false;

  // Streak & stats
  const startMs = Number(profile.streakStartMs || 0) || now;
  const currentDays = Math.max(1, Math.floor(Math.max(0, now - startMs) / 86_400_000) + 1);
  const bestDays = Math.max(currentDays, Number(profile.bestStreakDays || 0));
  streakDaysBadge.textContent = `Day ${currentDays}`;
  statCurrentStreak.textContent = String(currentDays);
  statBestStreak.textContent = String(bestDays);
  statTotalBlocks.textContent = String(Number(profile.totalBlocksCount || 0));

  // Strict Commitment
  strictStatusPill.classList.toggle("hidden", !strictActive);
  strictStatusPill.className = "pill danger";
  strictLockInfo.textContent = strictActive
    ? `Strict Commitment Lock active — ${formatDurationRemaining(profile.masterLockUntilMs)} remaining. Disabling shields or removing rules is locked (use Parent Emergency Unlock in Security tab for genuine emergencies).`
    : "Prevents turning off shields, deleting blocklist rules, or unlocking apps until the timer expires (or your parent sends an emergency unlock code).";

  // Warning & Partner & Visual & DNS
  if (document.activeElement !== warningThresholdSelect) {
    warningThresholdSelect.value = String(profile.warningThreshold || 3);
  }
  if (document.activeElement !== lockdownMinsSelect) {
    lockdownMinsSelect.value = String(profile.lockdownDurationMinutes || 5);
  }
  if (document.activeElement !== partnerNameInput) {
    partnerNameInput.value = profile.accountabilityPartnerName || "";
  }
  if (document.activeElement !== partnerContactInput) {
    partnerContactInput.value = profile.accountabilityPartnerContact || "";
  }
  if (document.activeElement !== visualModeSelect) {
    visualModeSelect.value = profile.visualShieldMode || "BLUR_AND_BLOCK";
  }
  if (document.activeElement !== visualSensSelect) {
    visualSensSelect.value = profile.visualSensitivity || "BALANCED";
  }
  if (document.activeElement !== dnsProfileSelect) {
    dnsProfileSelect.value = profile.dnsFilterProfile || "CLEANBROWSING_FAMILY";
  }

  // Exact Time-Based Block card
  const systemTz =
    schedStatus.systemTimeZoneId ||
    Intl.DateTimeFormat().resolvedOptions().timeZone ||
    "UTC";
  const resolvedTz = schedStatus.resolvedTimeZoneId || profile.scheduleTimeZoneId || systemTz;
  populateTimezoneSelect(systemTz, profile.scheduleTimeZoneId || "");

  if (profile.scheduleEnabled) {
    if (schedStatus.inScheduleWindow) {
      scheduleStatusPill.textContent = "BLOCKING NOW";
      scheduleStatusPill.className = "pill active";
    } else if (profile.scheduleBlockOnlyDuringWindow !== false) {
      scheduleStatusPill.textContent = "PAUSED OUTSIDE WINDOW";
      scheduleStatusPill.className = "pill";
    } else {
      scheduleStatusPill.textContent = "24/7 ACTIVE";
      scheduleStatusPill.className = "pill active";
    }
  } else {
    scheduleStatusPill.textContent = "OFF";
    scheduleStatusPill.className = "pill";
  }

  if (!scheduleDirty) {
    tScheduleEnabled.checked = Boolean(profile.scheduleEnabled);
    tScheduleOnlyDuring.checked = profile.scheduleBlockOnlyDuringWindow !== false;
    if (document.activeElement !== scheduleStartInput) {
      scheduleStartInput.value = minutesToTimeInput(profile.scheduleStartMinutes ?? 22 * 60);
    }
    if (document.activeElement !== scheduleEndInput) {
      scheduleEndInput.value = minutesToTimeInput(profile.scheduleEndMinutes ?? 6 * 60);
    }
    scheduleDraftMask = Number(profile.scheduleDaysMask || 127);
    renderScheduleDayChips(scheduleDraftMask);
    if (document.activeElement !== scheduleTzSelect) {
      scheduleTzSelect.value = profile.scheduleTimeZoneId || "";
    }
  }

  let liveClock = schedStatus.localClock24 || "";
  try {
    const activeTz = scheduleTzSelect.value || systemTz;
    liveClock = new Intl.DateTimeFormat("en-US", {
      timeZone: activeTz,
      weekday: "short",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
    }).format(new Date(now));
  } catch {
    // keep fallback
  }
  scheduleTzLiveInfo.textContent = `Active Timezone: ${scheduleTzSelect.value || resolvedTz}${
    schedStatus.tzOffsetLabel ? ` (${schedStatus.tzOffsetLabel})` : ""
  }\nCurrent Time: ${liveClock}`;

  // Calm Mode
  calmStatusPill.textContent = calmActive ? "ACTIVE" : "READY";
  calmStatusPill.className = `pill ${calmActive ? "active" : ""}`;
  calmTimerDisplay.textContent = calmActive
    ? formatDurationRemaining(profile.calmModeUntilMs)
    : "Not Active";
  stopCalmBtn.classList.toggle("hidden", !calmActive);

  // App presets & locked apps
  renderAppPresets(platform.code);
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
      const meta = document.createElement("div");
      meta.className = "item-meta";
      const title = document.createElement("span");
      title.className = "item-title";
      title.textContent = `${item.appName} (${item.appIdentifier})`;
      const sub = document.createElement("span");
      sub.className = "muted small";
      sub.textContent =
        Number(item.lockedUntilMs || 0) > now
          ? `Locked for ${formatDurationRemaining(item.lockedUntilMs)}`
          : "Locked permanently";
      meta.append(title, sub);

      const btn = document.createElement("button");
      btn.className = "btn danger sm";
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
      li.append(meta, btn);
      desktopAppsList.appendChild(li);
    }
  }

  // Synced web rules
  const webRulesList = document.getElementById("webRulesList");
  webRulesList.innerHTML = "";
  const rules = (state.webRules || []).slice(0, 60);
  if (rules.length === 0) {
    webRulesList.appendChild(createEmptyRow("No blocked websites, IPs, or keywords yet."));
  } else {
    for (const rule of rules) {
      const li = document.createElement("li");
      const meta = document.createElement("div");
      meta.className = "item-meta";
      const title = document.createElement("span");
      title.className = "item-title";
      title.textContent = rule.pattern;
      const sub = document.createElement("span");
      sub.className = "muted small";
      sub.textContent = `${rule.ruleType || "DOMAIN"}${rule.enabled === false ? " • Paused" : " • Active"}`;
      meta.append(title, sub);

      const actions = document.createElement("div");
      actions.className = "item-actions";

      const toggle = document.createElement("input");
      toggle.type = "checkbox";
      toggle.checked = rule.enabled !== false;
      toggle.title = "Enable or pause rule";
      toggle.onchange = async () => {
        toggle.disabled = true;
        try {
          const res = await window.amarGuardApi.toggleWebRule(rule._docId, toggle.checked);
          unwrapResponse(res, webRuleError);
        } catch (err) {
          showError(webRuleError, err);
        } finally {
          toggle.disabled = false;
        }
      };

      const delBtn = document.createElement("button");
      delBtn.className = "btn danger sm";
      delBtn.textContent = "Remove";
      delBtn.onclick = async () => {
        delBtn.disabled = true;
        try {
          const res = await window.amarGuardApi.deleteWebRule(rule._docId);
          unwrapResponse(res, webRuleError);
        } catch (err) {
          showError(webRuleError, err);
        } finally {
          delBtn.disabled = false;
        }
      };

      actions.append(toggle, delBtn);
      li.append(meta, actions);
      webRulesList.appendChild(li);
    }
  }

  // Linked Devices with live Online/Offline presence
  const devices = state.devices || [];
  const onlineCount = devices.filter((d) => Boolean(d.isOnline)).length;
  tabOnlineBadge.textContent = String(onlineCount);
  devicesCountBadge.textContent = `${onlineCount} online • ${devices.length} linked`;

  const devicesList = document.getElementById("devicesList");
  devicesList.innerHTML = "";
  if (devices.length === 0) {
    devicesList.appendChild(createEmptyRow("No linked devices found yet. Click Sync Now."));
  } else {
    for (const dev of devices) {
      const isCurrent = dev._docId === state.deviceId;
      const li = document.createElement("li");
      const meta = document.createElement("div");
      meta.className = "item-meta";
      const title = document.createElement("span");
      title.className = "item-title";
      title.textContent = `${dev.deviceName || dev.platform}${isCurrent ? " (This Device)" : ""}`;
      const sub = document.createElement("span");
      sub.className = "muted small";
      sub.textContent = `${dev.platform || "DEVICE"} • v${dev.appVersion || "1.0"} • Seen ${formatRelativeTime(dev.lastSeenMs)} • Shield ${dev.shieldActive === false ? "OFF" : "ON"}`;
      meta.append(title, sub);

      const actions = document.createElement("div");
      actions.className = "item-actions";
      const pill = document.createElement("span");
      pill.className = `pill ${dev.isOnline ? "active" : ""}`;
      pill.textContent = dev.isOnline ? "ONLINE" : "OFFLINE";
      actions.appendChild(pill);

      if (!isCurrent && isSignedIn) {
        const rmBtn = document.createElement("button");
        rmBtn.className = "btn danger sm";
        rmBtn.textContent = "Remove";
        rmBtn.onclick = async () => {
          rmBtn.disabled = true;
          try {
            const res = await window.amarGuardApi.removeDevice(dev._docId);
            unwrapResponse(res);
          } catch (err) {
            showNotice(err);
          } finally {
            rmBtn.disabled = false;
          }
        };
        actions.appendChild(rmBtn);
      }

      li.append(meta, actions);
      devicesList.appendChild(li);
    }
  }

  // Cross-Device Activity Events
  const eventsList = document.getElementById("eventsList");
  eventsList.innerHTML = "";
  const events = state.events || [];
  if (events.length === 0) {
    eventsList.appendChild(createEmptyRow("No cross-device activity events yet."));
  } else {
    for (const ev of events) {
      const li = document.createElement("li");
      const meta = document.createElement("div");
      meta.className = "item-meta";
      const title = document.createElement("span");
      title.className = "item-title";
      title.textContent = `${ev.eventType || "EVENT"}: ${ev.target || ""}`;
      const sub = document.createElement("span");
      sub.className = "muted small";
      sub.textContent = `${ev.detail || ""} • ${ev.deviceName || ev.platform || ""} • ${formatRelativeTime(ev.timestampMs)}`;
      meta.append(title, sub);
      li.appendChild(meta);
      eventsList.appendChild(li);
    }
  }

  // Parent Emergency Email Unlock
  const hasParent = Boolean(profile.hasParentEmergencyEmail);
  const parentLocked = Boolean(profile.parentEmergencyEmailLocked);
  parentEmailStatusPill.textContent = hasParent ? (parentLocked ? "LOCKED" : "SET") : "NOT SET";
  parentEmailStatusPill.className = `pill ${hasParent ? "active" : ""}`;
  parentSetupBox.classList.toggle("hidden", hasParent);
  parentActiveBox.classList.toggle("hidden", !hasParent);

  if (hasParent) {
    parentEmailMasked.textContent = profile.parentEmergencyEmailMasked || "***";
    parentLockStateText.textContent = parentLocked
      ? "Tamper-locked: full address is hidden and cannot be modified during urges or lockdowns."
      : "Email saved — click Lock Against Urges to prevent editing.";
    parentDeliveryHint.textContent = profile.emailDeliveryConfigured
      ? "Real email delivery ready — clicking Send emails a one-time 6-digit code directly to your parent."
      : "Email delivery requires AMARGUARD_RESEND_API_KEY (or AMARGUARD_EMAIL_WEBHOOK_URL) in .env.";
    lockParentEmailBtn.classList.toggle("hidden", parentLocked);

    const codeExp = Number(profile.emergencyUnlockExpiresAtMs || 0);
    if (codeExp > now) {
      const attemptsLeft = Math.max(0, 5 - Number(profile.emergencyUnlockAttempts || 0));
      parentCodeStatus.textContent = `Active code sent to parent — expires in ${formatDurationRemaining(codeExp)} (${attemptsLeft} tries left).`;
    } else {
      parentCodeStatus.textContent = "No active unlock code right now. Request one if you have a real emergency.";
    }
  }

  // Chrome Extension Organization Administrator Lock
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
        ? `Signs & serves the bundled CRX3 package locally${idLabel}. Works on Edge/Brave/Chromium & managed/Enterprise Core Windows PCs. On standalone Windows Home Chrome, use a Chrome Web Store ID (even Unlisted).`
        : `Signs & serves the bundled CRX3 package locally${idLabel} for Organization Administrator force-install.`;
  } else if (selectedSource === "chrome_web_store") {
    extSourceHint.textContent =
      "Forces Chrome, Edge & Brave to install directly from Chrome Web Store as Organization Administrator.";
  } else {
    extSourceHint.textContent =
      "Points Enterprise Policy to your hosted CRX3 updates.xml manifest URL (e.g. GitHub Releases).";
  }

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

// Auth listeners
signInBtn.onclick = async () => {
  showError(authError, "");
  signInBtn.disabled = true;
  signInBtn.textContent = "Waiting for your browser...";
  try {
    unwrapResponse(await window.amarGuardApi.signIn(), authError);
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
    if (unwrapResponse(await window.amarGuardApi.completeExternalSignIn(pasted), authError)) {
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
    unwrapResponse(await window.amarGuardApi.cancelSignIn());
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
    unwrapResponse(await window.amarGuardApi.skipSignIn(), authError);
  } catch (err) {
    showError(authError, err);
  } finally {
    skipSignInBtn.disabled = false;
  }
};

headerSignInBtn.onclick = async () => {
  headerSignInBtn.disabled = true;
  try {
    unwrapResponse(await window.amarGuardApi.openSignIn());
  } catch (err) {
    showNotice(err);
  } finally {
    headerSignInBtn.disabled = false;
  }
};

signOutBtn.onclick = async () => {
  signOutBtn.disabled = true;
  try {
    unwrapResponse(await window.amarGuardApi.signOut());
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
    unwrapResponse(await window.amarGuardApi.syncNow());
  } catch (err) {
    showNotice(err);
  } finally {
    syncNowBtn.disabled = false;
    syncNowBtn.textContent = "Sync Now";
  }
};

// Protection toggles
for (const [id, field] of [
  ["tShield", "shieldEnabled"],
  ["tNudeHome", "blockNudeContent"],
  ["tSemiNudeHome", "blockSemiNudeContent"],
  ["tNude", "blockNudeContent"],
  ["tSemiNude", "blockSemiNudeContent"],
  ["tYt", "blockYoutubeShorts"],
  ["tIg", "blockInstagramReels"],
  ["tFb", "blockFacebookReels"],
  ["tTiktok", "blockTiktok"],
  ["tSnap", "blockSnapchatSpotlight"],
  ["tCalmPreventExit", "calmPreventExit"],
]) {
  const input = document.getElementById(id);
  if (!input) continue;
  input.onchange = async (e) => {
    input.disabled = true;
    try {
      unwrapResponse(await window.amarGuardApi.toggleField(field, e.target.checked));
    } catch (err) {
      showNotice(err);
    } finally {
      input.disabled = false;
    }
  };
}

// Streak & Strict & Warning & Partner
checkInStreakBtn.onclick = async () => {
  checkInStreakBtn.disabled = true;
  try {
    unwrapResponse(await window.amarGuardApi.checkInStreak());
  } finally {
    checkInStreakBtn.disabled = false;
  }
};

resetStreakBtn.onclick = async () => {
  resetStreakBtn.disabled = true;
  try {
    unwrapResponse(await window.amarGuardApi.resetStreak());
  } finally {
    resetStreakBtn.disabled = false;
  }
};

document.querySelectorAll(".strict-preset").forEach((btn) => {
  btn.onclick = async () => {
    showError(strictError, "");
    btn.disabled = true;
    try {
      unwrapResponse(
        await window.amarGuardApi.engageStrictCommitment(Number(btn.dataset.mins)),
        strictError
      );
    } catch (err) {
      showError(strictError, err);
    } finally {
      btn.disabled = false;
    }
  };
});

saveWarningBtn.onclick = async () => {
  saveWarningBtn.disabled = true;
  try {
    unwrapResponse(
      await window.amarGuardApi.setWarningSettings(
        Number(warningThresholdSelect.value),
        Number(lockdownMinsSelect.value)
      )
    );
  } finally {
    saveWarningBtn.disabled = false;
  }
};

savePartnerBtn.onclick = async () => {
  savePartnerBtn.disabled = true;
  partnerMsg.textContent = "";
  try {
    const ok = unwrapResponse(
      await window.amarGuardApi.saveAccountabilityPartner(
        partnerNameInput.value.trim(),
        partnerContactInput.value.trim()
      )
    );
    if (ok) partnerMsg.textContent = "Accountability partner saved and synced.";
  } finally {
    savePartnerBtn.disabled = false;
  }
};

// Visual & DNS
saveVisualBtn.onclick = async () => {
  saveVisualBtn.disabled = true;
  try {
    unwrapResponse(
      await window.amarGuardApi.setVisualSettings(visualModeSelect.value, visualSensSelect.value)
    );
  } finally {
    saveVisualBtn.disabled = false;
  }
};

saveDnsBtn.onclick = async () => {
  saveDnsBtn.disabled = true;
  try {
    unwrapResponse(await window.amarGuardApi.setDnsProfile(dnsProfileSelect.value));
  } finally {
    saveDnsBtn.disabled = false;
  }
};

// Calm Mode
document.querySelectorAll(".calm-start-btn").forEach((btn) => {
  btn.onclick = async () => {
    showError(calmError, "");
    btn.disabled = true;
    try {
      unwrapResponse(
        await window.amarGuardApi.startCalmMode(
          Number(btn.dataset.mins),
          tCalmPreventExit.checked
        ),
        calmError
      );
    } catch (err) {
      showError(calmError, err);
    } finally {
      btn.disabled = false;
    }
  };
});

stopCalmBtn.onclick = async () => {
  showError(calmError, "");
  stopCalmBtn.disabled = true;
  try {
    unwrapResponse(await window.amarGuardApi.stopCalmMode(), calmError);
  } catch (err) {
    showError(calmError, err);
  } finally {
    stopCalmBtn.disabled = false;
  }
};

// Desktop App Blocker & Web Blocklist
async function handleLockProc() {
  showError(actionError, "");
  const val = procInput.value.trim();
  if (!val) return;
  lockProcBtn.disabled = true;
  lockProcBtn.textContent = "Locking...";
  try {
    const mins = Number(appLockDurationSelect.value || 0);
    if (unwrapResponse(await window.amarGuardApi.lockDesktopApp(val, "", mins), actionError)) {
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
  addDomainBtn.textContent = "Saving...";
  try {
    if (unwrapResponse(await window.amarGuardApi.addWebRule(val, ruleTypeSelect.value), webRuleError)) {
      domainInput.value = "";
    }
  } catch (err) {
    showError(webRuleError, err);
  } finally {
    addDomainBtn.disabled = false;
    addDomainBtn.textContent = "Block";
  }
}

addDomainBtn.onclick = handleAddDomain;
domainInput.addEventListener("keydown", (e) => {
  if (e.key === "Enter") handleAddDomain();
});

// Parent Emergency Email Unlock listeners
saveParentEmailBtn.onclick = async () => {
  showError(parentUnlockError, "");
  parentUnlockSuccess.classList.add("hidden");
  const email = parentEmailInput.value.trim();
  if (!email) return;
  saveParentEmailBtn.disabled = true;
  try {
    if (unwrapResponse(await window.amarGuardApi.setParentEmergencyEmail(email, true), parentUnlockError)) {
      parentEmailInput.value = "";
      parentUnlockSuccess.textContent = "Parent emergency email saved & locked against urge edits.";
      parentUnlockSuccess.classList.remove("hidden");
    }
  } catch (err) {
    showError(parentUnlockError, err);
  } finally {
    saveParentEmailBtn.disabled = false;
  }
};

lockParentEmailBtn.onclick = async () => {
  showError(parentUnlockError, "");
  lockParentEmailBtn.disabled = true;
  try {
    unwrapResponse(await window.amarGuardApi.lockParentEmergencyEmail(), parentUnlockError);
  } finally {
    lockParentEmailBtn.disabled = false;
  }
};

sendParentCodeBtn.onclick = async () => {
  showError(parentUnlockError, "");
  parentUnlockSuccess.classList.add("hidden");
  sendParentCodeBtn.disabled = true;
  sendParentCodeBtn.textContent = "Sending email...";
  try {
    if (unwrapResponse(await window.amarGuardApi.sendParentEmergencyCode(), parentUnlockError)) {
      parentUnlockSuccess.textContent = "A 6-digit unlock code was emailed directly to your parent. Ask them for it.";
      parentUnlockSuccess.classList.remove("hidden");
    }
  } catch (err) {
    showError(parentUnlockError, err);
  } finally {
    sendParentCodeBtn.disabled = false;
    sendParentCodeBtn.textContent = "Send 6-Digit Code to Parent";
  }
};

verifyParentCodeBtn.onclick = async () => {
  showError(parentUnlockError, "");
  parentUnlockSuccess.classList.add("hidden");
  const code = parentCodeInput.value.trim();
  if (!code) return;
  verifyParentCodeBtn.disabled = true;
  try {
    if (unwrapResponse(await window.amarGuardApi.verifyParentEmergencyCode(code), parentUnlockError)) {
      parentCodeInput.value = "";
      parentUnlockSuccess.textContent = "Emergency unlock verified! Strict Commitment & Calm Mode have been unlocked.";
      parentUnlockSuccess.classList.remove("hidden");
    }
  } catch (err) {
    showError(parentUnlockError, err);
  } finally {
    verifyParentCodeBtn.disabled = false;
  }
};

// Auto-Updater listeners
async function runDownloadAndInstall() {
  showError(updateCardError, "");
  try {
    unwrapResponse(await window.amarGuardApi.downloadAndInstallUpdate(), updateCardError);
  } catch (err) {
    showError(updateCardError, err);
  }
}

bannerInstallUpdateBtn.onclick = runDownloadAndInstall;
cardInstallUpdateBtn.onclick = runDownloadAndInstall;

bannerOpenReleaseBtn.onclick = () => window.amarGuardApi.openReleasePage();
cardOpenReleaseBtn.onclick = () => window.amarGuardApi.openReleasePage();
bannerDismissUpdateBtn.onclick = async () => {
  unwrapResponse(await window.amarGuardApi.dismissUpdate());
};

checkUpdateBtn.onclick = async () => {
  showError(updateCardError, "");
  checkUpdateBtn.disabled = true;
  checkUpdateBtn.textContent = "Checking...";
  try {
    unwrapResponse(await window.amarGuardApi.checkForUpdate(), updateCardError);
  } catch (err) {
    showError(updateCardError, err);
  } finally {
    checkUpdateBtn.disabled = false;
    checkUpdateBtn.textContent = "Check for Updates";
  }
};

// Chrome Extension Org Admin Lock listeners
extSourceSelect.addEventListener("change", () => {
  extSourceSelect.dataset.userChanged = "1";
  if (latestState) renderState(latestState);
});

lockExtBtn.onclick = async () => {
  showError(extLockError, "");
  lockExtBtn.disabled = true;
  lockExtBtn.textContent = "Applying Org Policy...";
  try {
    unwrapResponse(
      await window.amarGuardApi.lockExtension(
        extIdInput.value.trim(),
        Number(extCooldownSelect.value),
        {
          installSource: extSourceSelect.value,
          customUpdateUrl: extUpdateUrlInput.value.trim(),
          blockBypassModes: extBlockBypassToggle.checked,
        }
      ),
      extLockError
    );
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
    unwrapResponse(await window.amarGuardApi.repairExtensionPolicy(), extLockError);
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
    unwrapResponse(await window.amarGuardApi.verifyExtensionPolicy(), extLockError);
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
    unwrapResponse(await window.amarGuardApi.requestExtensionUnlock(), extLockError);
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
    unwrapResponse(await window.amarGuardApi.cancelExtensionUnlock(), extLockError);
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
    unwrapResponse(await window.amarGuardApi.approveExtensionUninstall(), extLockError);
  } catch (err) {
    showError(extLockError, err);
  } finally {
    approveExtUninstallBtn.disabled = false;
    approveExtUninstallBtn.textContent = "Approve Uninstall";
  }
};

// Exact Time-Based Block handlers
async function saveScheduleFromUi() {
  showError(scheduleError, "");
  scheduleMsg.classList.add("hidden");
  saveScheduleBtn.disabled = true;
  try {
    const payload = {
      scheduleEnabled: tScheduleEnabled.checked,
      scheduleBlockOnlyDuringWindow: tScheduleOnlyDuring.checked,
      scheduleStartMinutes: timeInputToMinutes(scheduleStartInput.value, 22 * 60),
      scheduleEndMinutes: timeInputToMinutes(scheduleEndInput.value, 6 * 60),
      scheduleDaysMask: Math.max(1, Math.min(127, scheduleDraftMask || 127)),
      scheduleTimeZoneId: scheduleTzSelect.value || "",
    };
    const ok = unwrapResponse(
      await window.amarGuardApi.setScheduleSettings(payload),
      scheduleError
    );
    if (ok) {
      scheduleDirty = false;
      scheduleMsg.textContent = "Time-based block saved and synced across devices.";
      scheduleMsg.classList.remove("hidden");
    }
  } catch (err) {
    showError(scheduleError, err);
  } finally {
    saveScheduleBtn.disabled = false;
  }
}

tScheduleEnabled.addEventListener("change", () => {
  scheduleDirty = true;
  saveScheduleFromUi();
});
tScheduleOnlyDuring.addEventListener("change", () => {
  scheduleDirty = true;
  saveScheduleFromUi();
});
scheduleStartInput.addEventListener("input", () => {
  scheduleDirty = true;
});
scheduleEndInput.addEventListener("input", () => {
  scheduleDirty = true;
});
scheduleTzSelect.addEventListener("change", () => {
  scheduleDirty = true;
  if (latestState) renderState(latestState);
});
scheduleDaysRow.querySelectorAll(".day-chip").forEach((btn) => {
  btn.addEventListener("click", () => {
    const bit = Number(btn.dataset.dayBit || 0);
    const toggled = scheduleDraftMask ^ bit;
    if (toggled === 0) return; // Require at least 1 active day
    scheduleDraftMask = toggled;
    scheduleDirty = true;
    renderScheduleDayChips(scheduleDraftMask);
  });
});
document.querySelectorAll(".sched-preset").forEach((btn) => {
  btn.addEventListener("click", () => {
    scheduleStartInput.value = minutesToTimeInput(Number(btn.dataset.start));
    scheduleEndInput.value = minutesToTimeInput(Number(btn.dataset.end));
    tScheduleEnabled.checked = true;
    scheduleDirty = true;
    saveScheduleFromUi();
  });
});
saveScheduleBtn.addEventListener("click", saveScheduleFromUi);
useDeviceTzBtn.addEventListener("click", () => {
  scheduleTzSelect.value = "";
  scheduleDirty = true;
  saveScheduleFromUi();
});

// Keep countdown timers & live timezone clock updated
setInterval(() => {
  if (!latestState) return;
  const p = latestState.profile || {};
  const now = Date.now();
  if (
    (p.calmModeActive && Number(p.calmModeUntilMs || 0) > now) ||
    (p.strictModeActive && Number(p.masterLockUntilMs || 0) > now) ||
    Number(p.emergencyUnlockExpiresAtMs || 0) > now ||
    (latestState.extensionLock?.enabled && latestState.extensionLock.unlockReadyAtMs > 0) ||
    Boolean(p.scheduleEnabled)
  ) {
    renderState(latestState);
  }
}, 1_000);

window.amarGuardApi.onStateUpdated(renderState);
window.amarGuardApi
  .getState()
  .then((res) => unwrapResponse(res))
  .catch((err) => showNotice(err));
