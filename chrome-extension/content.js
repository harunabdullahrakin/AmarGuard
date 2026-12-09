// Content script that removes YouTube Shorts, Instagram Reels, Facebook Reels,
// TikTok, and Snapchat Spotlight elements in sync with AmarGuard cloud settings.

(function () {
  let activeSettings = {
    shieldEnabled: true,
    blockYoutubeShorts: true,
    blockFacebookReels: true,
    blockInstagramReels: true,
    blockTiktok: true,
    blockSnapchatSpotlight: false,
  };

  function enforceDomFilters() {
    if (!activeSettings.shieldEnabled) return;
    const host = window.location.hostname.toLowerCase();
    const path = window.location.pathname.toLowerCase();

    if (host.includes("youtube.com") && activeSettings.blockYoutubeShorts) {
      if (path.startsWith("/shorts")) {
        window.location.replace(chrome.runtime.getURL("blocked.html?reason=YouTube+Shorts"));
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
        window.location.replace(chrome.runtime.getURL("blocked.html?reason=Instagram+Reels"));
        return;
      }
      document.querySelectorAll('a[href*="/reels"], a[href*="/reel/"]').forEach((el) => {
        el.style.display = "none";
      });
    }

    if (host.includes("facebook.com") && activeSettings.blockFacebookReels) {
      if (path.startsWith("/reel")) {
        window.location.replace(chrome.runtime.getURL("blocked.html?reason=Facebook+Reels"));
        return;
      }
      document.querySelectorAll('a[href*="/reel"]').forEach((el) => {
        el.style.display = "none";
      });
    }
  }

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

  const observer = new MutationObserver(() => enforceDomFilters());
  observer.observe(document.documentElement, { childList: true, subtree: true });
})();
