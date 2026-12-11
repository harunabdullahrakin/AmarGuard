// Content script that blocks YouTube Shorts, Instagram Reels, Facebook Reels,
// TikTok, Snapchat Spotlight, and filters nude & semi-nude visual media
// on-device in sync with AmarGuard cloud settings.

(function () {
  let activeSettings = {
    shieldEnabled: true,
    blockYoutubeShorts: true,
    blockFacebookReels: true,
    blockInstagramReels: true,
    blockTiktok: true,
    blockSnapchatSpotlight: false,
    blockNudeContent: true,
    blockSemiNudeContent: true,
    visualSensitivity: "BALANCED",
    strictModeActive: false,
    masterLockUntilMs: 0,
    calmModeActive: false,
    calmModeUntilMs: 0,
    scheduleEnabled: false,
    scheduleStartMinutes: 22 * 60,
    scheduleEndMinutes: 6 * 60,
    scheduleDaysMask: 127,
    scheduleTimeZoneId: "",
    scheduleBlockOnlyDuringWindow: true,
  };

  const WEEKDAY_SHORT_TO_INDEX = {
    Sun: 0,
    Mon: 1,
    Tue: 2,
    Wed: 3,
    Thu: 4,
    Fri: 5,
    Sat: 6,
  };

  function resolveScheduleTimeZone(tzId) {
    const candidate = String(tzId || "").trim();
    if (candidate) {
      try {
        new Intl.DateTimeFormat("en-US", { timeZone: candidate }).format(new Date());
        return candidate;
      } catch {
        // Fallback to browser timezone
      }
    }
    try {
      return Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
    } catch {
      return "UTC";
    }
  }

  function isWithinFocusScheduleAt(settings, nowMs = Date.now()) {
    if (!settings || !settings.scheduleEnabled) return false;
    const start = Math.max(0, Math.min(1439, Math.round(Number(settings.scheduleStartMinutes ?? 22 * 60))));
    const end = Math.max(0, Math.min(1439, Math.round(Number(settings.scheduleEndMinutes ?? 6 * 60))));
    const daysMask = Math.max(1, Math.min(127, Math.round(Number(settings.scheduleDaysMask ?? 127))));
    const resolvedTz = resolveScheduleTimeZone(settings.scheduleTimeZoneId);
    const date = new Date(nowMs);
    let dayIdx = date.getDay();
    let minuteOfDay = date.getHours() * 60 + date.getMinutes();
    try {
      const parts = new Intl.DateTimeFormat("en-US", {
        timeZone: resolvedTz,
        weekday: "short",
        hour: "2-digit",
        minute: "2-digit",
        hourCycle: "h23",
      }).formatToParts(date);
      let weekday = "Sun";
      let hour = 0;
      let minute = 0;
      for (const p of parts) {
        if (p.type === "weekday") weekday = p.value;
        else if (p.type === "hour") hour = Number(p.value) % 24;
        else if (p.type === "minute") minute = Number(p.value) % 60;
      }
      dayIdx = WEEKDAY_SHORT_TO_INDEX[weekday] ?? dayIdx;
      minuteOfDay = hour * 60 + minute;
    } catch {
      // Use local clock fallback
    }
    const todayBit = 1 << dayIdx;
    const yesterdayBit = 1 << ((dayIdx + 6) % 7);
    if (start === end) return (daysMask & todayBit) !== 0;
    if (start < end) return (daysMask & todayBit) !== 0 && minuteOfDay >= start && minuteOfDay < end;
    if (minuteOfDay >= start) return (daysMask & todayBit) !== 0;
    if (minuteOfDay < end) return (daysMask & yesterdayBit) !== 0;
    return false;
  }

  function isBlockingActiveNow(settings, nowMs = Date.now()) {
    if (!settings) return true;
    if (Number(settings.lockdownUntilMs || 0) > nowMs) return true;
    if (Boolean(settings.strictModeActive) && Number(settings.masterLockUntilMs || 0) > nowMs) return true;
    if (Boolean(settings.calmModeActive) && Number(settings.calmModeUntilMs || 0) > nowMs) return true;
    if (settings.shieldEnabled === false) return false;
    if (Boolean(settings.scheduleEnabled) && settings.scheduleBlockOnlyDuringWindow !== false) {
      return isWithinFocusScheduleAt(settings, nowMs);
    }
    return true;
  }

  let scheduledTimer = null;
  let mediaScanTimer = null;
  const scannedMedia = new WeakMap();
  const NUDE_META_RX = /\b(nude|naked|nsfw|porn|xxx|hentai|explicit|topless|nipple|uncensored|erotica)\b/i;
  const SEMI_NUDE_META_RX = /\b(lingerie|bikini|swimwear|swimsuit|cleavage|boudoir|thong|underwear|bra\s*haul|try[\s-]?on[\s-]?haul|sensual|seductive|onlyfans|thirst\s*trap)\b/i;

  function isExtensionAlive() {
    try {
      return Boolean(chrome?.runtime?.id);
    } catch {
      return false;
    }
  }

  function redirectBlocked(reason) {
    if (!isExtensionAlive()) return;
    try {
      window.location.replace(
        chrome.runtime.getURL(`blocked.html?reason=${encodeURIComponent(reason)}`)
      );
    } catch {
      // Ignore invalidated extension context during reload
    }
  }

  function applyMediaMask(el, category) {
    if (!el || !el.style) return;
    if (category === "NUDE") {
      el.dataset.amarguardMasked = "nude";
      el.style.setProperty("filter", "blur(42px) brightness(0.18)", "important");
      el.style.setProperty("opacity", "0.18", "important");
      el.style.setProperty("pointer-events", "none", "important");
    } else if (category === "SEMI_NUDE") {
      el.dataset.amarguardMasked = "semi_nude";
      el.style.setProperty("filter", "blur(26px) brightness(0.55)", "important");
      el.style.removeProperty("opacity");
      el.style.removeProperty("pointer-events");
    } else if (el.dataset.amarguardMasked) {
      delete el.dataset.amarguardMasked;
      el.style.removeProperty("filter");
      el.style.removeProperty("opacity");
      el.style.removeProperty("pointer-events");
    }
  }

  function clearAllMediaMasks() {
    document.querySelectorAll("[data-amarguard-masked]").forEach((el) => {
      applyMediaMask(el, null);
    });
  }

  function analyzeImageSkinRatio(img) {
    try {
      const w = img.naturalWidth || img.width || 0;
      const h = img.naturalHeight || img.height || 0;
      if (w < 96 || h < 96) return null;

      const sampleSize = 64;
      const canvas = document.createElement("canvas");
      canvas.width = sampleSize;
      canvas.height = sampleSize;
      const ctx = canvas.getContext("2d", { willReadFrequently: true });
      if (!ctx) return null;
      ctx.drawImage(img, 0, 0, sampleSize, sampleSize);
      const data = ctx.getImageData(0, 0, sampleSize, sampleSize).data;

      let total = 0;
      let skinCount = 0;
      let centerTotal = 0;
      let centerSkin = 0;
      const cxMin = 12;
      const cxMax = 52;
      const cyMin = 10;
      const cyMax = 54;

      for (let y = 0; y < sampleSize; y++) {
        for (let x = 0; x < sampleSize; x++) {
          const i = (y * sampleSize + x) * 4;
          const r = data[i];
          const g = data[i + 1];
          const b = data[i + 2];
          const a = data[i + 3];
          if (a < 200) continue;
          total++;

          // Combined RGB + YCbCr human skin-tone detector matching Android VisualContentAnalyzer
          const cb = 128 - 0.168736 * r - 0.331264 * g + 0.5 * b;
          const cr = 128 + 0.5 * r - 0.418688 * g - 0.081312 * b;
          const yCbCrSkin = cb >= 77 && cb <= 127 && cr >= 133 && cr <= 173;
          const rgbSkin =
            r > 85 &&
            g > 40 &&
            b > 20 &&
            r > g &&
            r > b &&
            Math.max(r, g, b) - Math.min(r, g, b) > 15 &&
            Math.abs(r - g) > 12;

          const isSkin = yCbCrSkin && rgbSkin;
          if (isSkin) skinCount++;
          if (x >= cxMin && x <= cxMax && y >= cyMin && y <= cyMax) {
            centerTotal++;
            if (isSkin) centerSkin++;
          }
        }
      }
      if (total < 400) return null;
      return {
        ratio: skinCount / total,
        centerRatio: centerTotal > 0 ? centerSkin / centerTotal : 0,
      };
    } catch {
      // Cross-origin tainted canvas — fall back to metadata classification only
      return null;
    }
  }

  function classifyElement(el) {
    const meta = [
      el.getAttribute("alt") || "",
      el.getAttribute("title") || "",
      el.getAttribute("aria-label") || "",
      el.getAttribute("src") || el.currentSrc || "",
      el.getAttribute("poster") || "",
    ].join(" ");

    if (NUDE_META_RX.test(meta)) return "NUDE";
    if (SEMI_NUDE_META_RX.test(meta)) return "SEMI_NUDE";

    if (el.tagName === "IMG" && el.complete && el.naturalWidth >= 96 && el.naturalHeight >= 96) {
      const stats = analyzeImageSkinRatio(el);
      if (stats) {
        const sens = String(activeSettings.visualSensitivity || "BALANCED").toUpperCase();
        const nudeThresh = sens === "HIGH" ? 0.44 : sens === "LOW" ? 0.58 : 0.50;
        const semiThresh = sens === "HIGH" ? 0.28 : sens === "LOW" ? 0.40 : 0.34;
        if (stats.ratio >= nudeThresh && stats.centerRatio >= nudeThresh + 0.04) {
          return "NUDE";
        }
        if (stats.ratio >= semiThresh && stats.centerRatio >= semiThresh + 0.04) {
          return "SEMI_NUDE";
        }
      }
    }
    return "SAFE";
  }

  function scanMediaForExposure() {
    if (!isExtensionAlive()) return;
    const blockingNow = isBlockingActiveNow(activeSettings);
    const blockNude = blockingNow && activeSettings.blockNudeContent !== false;
    const blockSemi = blockingNow && activeSettings.blockSemiNudeContent !== false;
    if (!blockNude && !blockSemi) {
      clearAllMediaMasks();
      return;
    }

    const candidates = document.querySelectorAll("img, video");
    let budget = 60;
    for (const el of candidates) {
      if (budget <= 0) break;
      const rect = el.getBoundingClientRect();
      if (rect.width < 96 || rect.height < 96) continue;

      const srcKey = `${el.currentSrc || el.getAttribute("src") || el.getAttribute("poster") || ""}|${activeSettings.visualSensitivity}`;
      let verdict = scannedMedia.get(el);
      if (!verdict || verdict.srcKey !== srcKey) {
        budget--;
        verdict = { srcKey, category: classifyElement(el) };
        scannedMedia.set(el, verdict);
      }

      if (verdict.category === "NUDE" && blockNude) {
        applyMediaMask(el, "NUDE");
      } else if (verdict.category === "SEMI_NUDE" && blockSemi) {
        applyMediaMask(el, "SEMI_NUDE");
      } else if (verdict.category === "NUDE" && !blockNude && blockSemi) {
        applyMediaMask(el, "SEMI_NUDE");
      } else {
        applyMediaMask(el, null);
      }
    }
  }

  function scheduleMediaScan() {
    if (mediaScanTimer) return;
    mediaScanTimer = setTimeout(() => {
      mediaScanTimer = null;
      scanMediaForExposure();
    }, 350);
  }

  function enforceDomFilters() {
    if (!isBlockingActiveNow(activeSettings) || !isExtensionAlive()) {
      clearAllMediaMasks();
      return;
    }
    const host = window.location.hostname.toLowerCase();
    const path = window.location.pathname.toLowerCase();

    if (host.includes("youtube.com") && activeSettings.blockYoutubeShorts) {
      if (path.startsWith("/shorts")) {
        redirectBlocked("YouTube Shorts");
        return;
      }
      document
        .querySelectorAll(
          'ytd-reel-shelf-renderer, ytd-rich-shelf-renderer[is-shorts], a[title="Shorts"], a[href^="/shorts"]'
        )
        .forEach((el) => el.remove());
    }

    if (host.includes("instagram.com") && activeSettings.blockInstagramReels) {
      if (path.startsWith("/reels") || path.startsWith("/reel/")) {
        redirectBlocked("Instagram Reels");
        return;
      }
      document.querySelectorAll('a[href*="/reels"], a[href*="/reel/"]').forEach((el) => {
        el.style.display = "none";
      });
    }

    if (host.includes("facebook.com") && activeSettings.blockFacebookReels) {
      if (path.startsWith("/reel")) {
        redirectBlocked("Facebook Reels");
        return;
      }
      document.querySelectorAll('a[href*="/reel"]').forEach((el) => {
        el.style.display = "none";
      });
    }

    if (host.includes("tiktok.com") && activeSettings.blockTiktok) {
      redirectBlocked("TikTok");
      return;
    }

    if (host.includes("snapchat.com") && activeSettings.blockSnapchatSpotlight && path.startsWith("/spotlight")) {
      redirectBlocked("Snapchat Spotlight");
      return;
    }

    scheduleMediaScan();
  }

  function scheduleEnforce() {
    if (scheduledTimer) return;
    scheduledTimer = setTimeout(() => {
      scheduledTimer = null;
      enforceDomFilters();
    }, 150);
  }

  if (isExtensionAlive()) {
    chrome.storage.local.get(["syncedProfile"], ({ syncedProfile }) => {
      if (syncedProfile) {
        activeSettings = { ...activeSettings, ...syncedProfile };
      }
      enforceDomFilters();
    });

    chrome.storage.onChanged.addListener((changes) => {
      if (changes.syncedProfile?.newValue) {
        activeSettings = { ...activeSettings, ...changes.syncedProfile.newValue };
        enforceDomFilters();
      }
    });
  }

  window.addEventListener("popstate", scheduleEnforce);
  window.addEventListener("yt-navigate-finish", scheduleEnforce);
  window.addEventListener("load", scheduleMediaScan, { passive: true });
  window.addEventListener("scroll", scheduleMediaScan, { passive: true });

  const observer = new MutationObserver(() => {
    if (!isExtensionAlive()) {
      observer.disconnect();
      return;
    }
    scheduleEnforce();
  });
  if (document.documentElement) {
    observer.observe(document.documentElement, { childList: true, subtree: true });
  }

  // Re-check exact schedule start/end minute boundaries while tab remains open
  setInterval(() => {
    if (!isExtensionAlive()) return;
    enforceDomFilters();
  }, 15_000);
})();
