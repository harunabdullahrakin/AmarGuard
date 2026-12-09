"use strict";

const fs = require("node:fs");
const os = require("node:os");
const path = require("node:path");
const crypto = require("node:crypto");
const { execFile } = require("node:child_process");

const SAFE_CHROME_EXT_ID_REGEX = /^[a-p]{32}$/;
const SAFE_UPDATE_URL_REGEX = /^https?:\/\/[a-zA-Z0-9._:/-]+$/;
const CHROME_WEB_STORE_UPDATE_URL = "https://clients2.google.com/service/update2/crx";

const WINDOWS_BROWSER_KEYS = [
  { name: "Google Chrome", regPath: "HKLM:\\SOFTWARE\\Policies\\Google\\Chrome", regExePath: "HKLM\\SOFTWARE\\Policies\\Google\\Chrome" },
  { name: "Microsoft Edge", regPath: "HKLM:\\SOFTWARE\\Policies\\Microsoft\\Edge", regExePath: "HKLM\\SOFTWARE\\Policies\\Microsoft\\Edge" },
  { name: "Brave", regPath: "HKLM:\\SOFTWARE\\Policies\\BraveSoftware\\Brave", regExePath: "HKLM\\SOFTWARE\\Policies\\BraveSoftware\\Brave" },
];

const MACOS_BROWSER_PLISTS = [
  { name: "Google Chrome", plistPath: "/Library/Managed Preferences/com.google.Chrome.plist" },
  { name: "Microsoft Edge", plistPath: "/Library/Managed Preferences/com.microsoft.Edge.plist" },
  { name: "Brave", plistPath: "/Library/Managed Preferences/com.brave.Browser.plist" },
];

const LINUX_POLICY_FILES = [
  { name: "Google Chrome", dir: "/etc/opt/chrome/policies/managed", file: "/etc/opt/chrome/policies/managed/amarguard_extension_lock.json" },
  { name: "Microsoft Edge", dir: "/etc/opt/edge/policies/managed", file: "/etc/opt/edge/policies/managed/amarguard_extension_lock.json" },
  { name: "Brave", dir: "/etc/brave/policies/managed", file: "/etc/brave/policies/managed/amarguard_extension_lock.json" },
  { name: "Chromium", dir: "/etc/chromium/policies/managed", file: "/etc/chromium/policies/managed/amarguard_extension_lock.json" },
];

function execFileAsync(file, args, options = {}) {
  return new Promise((resolve, reject) => {
    execFile(file, args, options, (err, stdout, stderr) => {
      if (err) {
        const detail = String(stderr || stdout || err.message || "").trim();
        reject(new Error(detail || err.message));
        return;
      }
      resolve({ stdout: String(stdout || ""), stderr: String(stderr || "") });
    });
  });
}

function validateExtensionPolicyArgs(extensionId, updateUrl) {
  const cleanId = String(extensionId || "").trim().toLowerCase();
  if (!SAFE_CHROME_EXT_ID_REGEX.test(cleanId)) {
    throw new Error("Invalid Chrome Extension ID (must be 32 lowercase letters a-p).");
  }
  const cleanUrl = String(updateUrl || CHROME_WEB_STORE_UPDATE_URL).trim();
  if (!SAFE_UPDATE_URL_REGEX.test(cleanUrl) || cleanUrl.length > 512) {
    throw new Error("Invalid Chrome Extension update URL.");
  }
  return { extensionId: cleanId, updateUrl: cleanUrl };
}

function makeTempPath(prefix, ext) {
  const token = crypto.randomBytes(8).toString("hex");
  return path.join(os.tmpdir(), `${prefix}-${token}${ext}`);
}

function safeUnlink(filePath) {
  try {
    if (filePath && fs.existsSync(filePath)) fs.unlinkSync(filePath);
  } catch {
    // ignore cleanup failure
  }
}

// ============================================================================
// WINDOWS: HKLM Enterprise Policy (Chrome, Edge, Brave) with automatic UAC
// ============================================================================
function buildWindowsApplyScript(extensionId, updateUrl, blockBypassModes, resultFilePath) {
  const escapedResult = resultFilePath.replace(/'/g, "''");
  const escapedUpdate = updateUrl.replace(/'/g, "''");
  const bypassFlag = blockBypassModes ? "$true" : "$false";

  return `$ErrorActionPreference = 'Stop'
$extId = '${extensionId}'
$updateUrl = '${escapedUpdate}'
$blockBypass = ${bypassFlag}
$resultPath = '${escapedResult}'
$browserPaths = @(
  'HKLM:\\SOFTWARE\\Policies\\Google\\Chrome',
  'HKLM:\\SOFTWARE\\Policies\\Microsoft\\Edge',
  'HKLM:\\SOFTWARE\\Policies\\BraveSoftware\\Brave'
)

try {
  foreach ($base in $browserPaths) {
    if (-not (Test-Path $base)) {
      New-Item -Path $base -Force | Out-Null
    }

    # 1. Clean up any legacy broken subkey ExtensionSettings\\<extId>
    $legacySub = Join-Path (Join-Path $base 'ExtensionSettings') $extId
    if (Test-Path $legacySub) {
      Remove-Item -Path $legacySub -Recurse -Force -ErrorAction SilentlyContinue
    }
    $legacyParent = Join-Path $base 'ExtensionSettings'
    if (Test-Path $legacyParent) {
      $remaining = @(Get-ChildItem -Path $legacyParent -ErrorAction SilentlyContinue)
      if ($remaining.Count -eq 0) {
        Remove-Item -Path $legacyParent -Force -ErrorAction SilentlyContinue
      }
    }

    # 2. ExtensionInstallForcelist (<extId>;<updateUrl>)
    $forcePath = Join-Path $base 'ExtensionInstallForcelist'
    if (-not (Test-Path $forcePath)) {
      New-Item -Path $forcePath -Force | Out-Null
    }
    $forceProps = Get-ItemProperty -Path $forcePath -ErrorAction SilentlyContinue
    $usedNumbers = @{}
    if ($forceProps) {
      foreach ($p in $forceProps.PSObject.Properties) {
        if ($p.Name -in @('PSPath','PSParentPath','PSChildName','PSDrive','PSProvider')) { continue }
        $valStr = [string]$p.Value
        if ($valStr.ToLower().StartsWith($extId + ';') -or $valStr.ToLower() -eq $extId) {
          Remove-ItemProperty -Path $forcePath -Name $p.Name -Force -ErrorAction SilentlyContinue
        } else {
          $usedNumbers[$p.Name] = $true
        }
      }
    }
    $slot = 1
    while ($usedNumbers.ContainsKey([string]$slot)) { $slot++ }
    New-ItemProperty -Path $forcePath -Name ([string]$slot) -PropertyType String -Value ($extId + ';' + $updateUrl) -Force | Out-Null

    # 3. ExtensionSettings (single REG_SZ JSON string directly under Chrome/Edge/Brave key)
    $extSettingsObj = @{}
    try {
      $existingRaw = (Get-ItemProperty -Path $base -Name 'ExtensionSettings' -ErrorAction SilentlyContinue).ExtensionSettings
      if ($existingRaw) {
        $parsed = $existingRaw | ConvertFrom-Json
        if ($parsed) {
          foreach ($prop in $parsed.PSObject.Properties) {
            $extSettingsObj[$prop.Name] = $prop.Value
          }
        }
      }
    } catch {
      $extSettingsObj = @{}
    }
    $extSettingsObj[$extId] = @{
      installation_mode = 'force_installed'
      update_url = $updateUrl
      toolbar_pin = 'force_pinned'
    }
    $jsonString = ($extSettingsObj | ConvertTo-Json -Depth 10 -Compress)
    New-ItemProperty -Path $base -Name 'ExtensionSettings' -PropertyType String -Value $jsonString -Force | Out-Null

    # 4. Anti-tamper & modification prevention
    New-ItemProperty -Path $base -Name 'ExtensionDeveloperModeSettings' -PropertyType DWord -Value 1 -Force | Out-Null
    New-ItemProperty -Path $base -Name 'DeveloperToolsAvailability' -PropertyType DWord -Value 0 -Force | Out-Null

    if ($blockBypass) {
      New-ItemProperty -Path $base -Name 'IncognitoModeAvailability' -PropertyType DWord -Value 1 -Force | Out-Null
      New-ItemProperty -Path $base -Name 'BrowserGuestModeEnabled' -PropertyType DWord -Value 0 -Force | Out-Null
    } else {
      Remove-ItemProperty -Path $base -Name 'IncognitoModeAvailability' -Force -ErrorAction SilentlyContinue
      Remove-ItemProperty -Path $base -Name 'BrowserGuestModeEnabled' -Force -ErrorAction SilentlyContinue
    }
  }
  Set-Content -Path $resultPath -Value 'OK' -Encoding UTF8
} catch {
  Set-Content -Path $resultPath -Value ('ERR:' + $_.Exception.Message) -Encoding UTF8
  exit 1
}
`;
}

function buildWindowsRemoveScript(extensionId, resultFilePath) {
  const escapedResult = resultFilePath.replace(/'/g, "''");
  return `$ErrorActionPreference = 'Stop'
$extId = '${extensionId}'
$resultPath = '${escapedResult}'
$browserPaths = @(
  'HKLM:\\SOFTWARE\\Policies\\Google\\Chrome',
  'HKLM:\\SOFTWARE\\Policies\\Microsoft\\Edge',
  'HKLM:\\SOFTWARE\\Policies\\BraveSoftware\\Brave'
)

try {
  foreach ($base in $browserPaths) {
    if (-not (Test-Path $base)) { continue }

    # Remove from ExtensionInstallForcelist
    $forcePath = Join-Path $base 'ExtensionInstallForcelist'
    if (Test-Path $forcePath) {
      $forceProps = Get-ItemProperty -Path $forcePath -ErrorAction SilentlyContinue
      $remainingCount = 0
      if ($forceProps) {
        foreach ($p in $forceProps.PSObject.Properties) {
          if ($p.Name -in @('PSPath','PSParentPath','PSChildName','PSDrive','PSProvider')) { continue }
          $valStr = [string]$p.Value
          if ($valStr.ToLower().StartsWith($extId + ';') -or $valStr.ToLower() -eq $extId) {
            Remove-ItemProperty -Path $forcePath -Name $p.Name -Force -ErrorAction SilentlyContinue
          } else {
            $remainingCount++
          }
        }
      }
      if ($remainingCount -eq 0) {
        Remove-Item -Path $forcePath -Force -ErrorAction SilentlyContinue
      }
    }

    # Remove from ExtensionSettings JSON value
    try {
      $existingRaw = (Get-ItemProperty -Path $base -Name 'ExtensionSettings' -ErrorAction SilentlyContinue).ExtensionSettings
      if ($existingRaw) {
        $parsed = $existingRaw | ConvertFrom-Json
        $nextObj = @{}
        foreach ($prop in $parsed.PSObject.Properties) {
          if ($prop.Name.ToLower() -ne $extId) {
            $nextObj[$prop.Name] = $prop.Value
          }
        }
        if ($nextObj.Count -eq 0) {
          Remove-ItemProperty -Path $base -Name 'ExtensionSettings' -Force -ErrorAction SilentlyContinue
        } else {
          $jsonString = ($nextObj | ConvertTo-Json -Depth 10 -Compress)
          New-ItemProperty -Path $base -Name 'ExtensionSettings' -PropertyType String -Value $jsonString -Force | Out-Null
        }
      }
    } catch {
      Remove-ItemProperty -Path $base -Name 'ExtensionSettings' -Force -ErrorAction SilentlyContinue
    }

    # Clean up legacy subkey if present
    $legacySub = Join-Path (Join-Path $base 'ExtensionSettings') $extId
    if (Test-Path $legacySub) {
      Remove-Item -Path $legacySub -Recurse -Force -ErrorAction SilentlyContinue
    }

    # Release anti-tamper restrictions
    Remove-ItemProperty -Path $base -Name 'ExtensionDeveloperModeSettings' -Force -ErrorAction SilentlyContinue
    Remove-ItemProperty -Path $base -Name 'DeveloperToolsAvailability' -Force -ErrorAction SilentlyContinue
    Remove-ItemProperty -Path $base -Name 'IncognitoModeAvailability' -Force -ErrorAction SilentlyContinue
    Remove-ItemProperty -Path $base -Name 'BrowserGuestModeEnabled' -Force -ErrorAction SilentlyContinue
  }
  Set-Content -Path $resultPath -Value 'OK' -Encoding UTF8
} catch {
  Set-Content -Path $resultPath -Value ('ERR:' + $_.Exception.Message) -Encoding UTF8
  exit 1
}
`;
}

async function runWindowsElevatedPowerShell(scriptBody) {
  const scriptPath = makeTempPath("amarguard-policy", ".ps1");
  const resultPath = makeTempPath("amarguard-policy-res", ".txt");
  fs.writeFileSync(scriptPath, scriptBody(resultPath), "utf8");

  try {
    // 1. Try direct execution first (succeeds immediately if AmarGuard is already elevated)
    try {
      await execFileAsync(
        "powershell.exe",
        ["-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", scriptPath],
        { windowsHide: true }
      );
      const out = fs.existsSync(resultPath) ? fs.readFileSync(resultPath, "utf8").trim() : "";
      if (out === "OK") return { ok: true, elevated: false };
    } catch {
      // Not elevated — proceed to UAC prompt
    }

    safeUnlink(resultPath);
    const escapedScript = scriptPath.replace(/'/g, "''");
    const uacCmd =
      `$p = Start-Process -FilePath 'powershell.exe' -Verb RunAs -Wait -PassThru -WindowStyle Hidden ` +
      `-ArgumentList @('-NoProfile','-NonInteractive','-ExecutionPolicy','Bypass','-File','${escapedScript}'); ` +
      `exit $p.ExitCode`;

    await execFileAsync(
      "powershell.exe",
      ["-NoProfile", "-NonInteractive", "-Command", uacCmd],
      { windowsHide: true }
    );

    const out = fs.existsSync(resultPath) ? fs.readFileSync(resultPath, "utf8").trim() : "";
    if (out === "OK") {
      return { ok: true, elevated: true };
    }
    throw new Error(out.replace(/^ERR:/, "") || "Administrator permission is required to apply organization policy.");
  } finally {
    safeUnlink(scriptPath);
    safeUnlink(resultPath);
  }
}

// ============================================================================
// MACOS: /Library/Managed Preferences/*.plist with automatic osascript admin
// ============================================================================
function buildMacOsShellScript(mode, extensionId, updateUrl, blockBypassModes) {
  const plists = MACOS_BROWSER_PLISTS.map((b) => `'${b.plistPath}'`).join(" ");
  if (mode === "apply") {
    return `#!/bin/sh
set -e
mkdir -p '/Library/Managed Preferences'
for PLIST in ${plists}; do
  /usr/libexec/PlistBuddy -c "Delete :ExtensionSettings:${extensionId}" "$PLIST" 2>/dev/null || true
  /usr/libexec/PlistBuddy -c "Add :ExtensionSettings dict" "$PLIST" 2>/dev/null || true
  /usr/libexec/PlistBuddy -c "Add :ExtensionSettings:${extensionId} dict" "$PLIST"
  /usr/libexec/PlistBuddy -c "Add :ExtensionSettings:${extensionId}:installation_mode string force_installed" "$PLIST"
  /usr/libexec/PlistBuddy -c "Add :ExtensionSettings:${extensionId}:update_url string ${updateUrl}" "$PLIST"
  /usr/libexec/PlistBuddy -c "Add :ExtensionSettings:${extensionId}:toolbar_pin string force_pinned" "$PLIST"

  /usr/libexec/PlistBuddy -c "Delete :ExtensionInstallForcelist" "$PLIST" 2>/dev/null || true
  /usr/libexec/PlistBuddy -c "Add :ExtensionInstallForcelist array" "$PLIST"
  /usr/libexec/PlistBuddy -c "Add :ExtensionInstallForcelist:0 string ${extensionId};${updateUrl}" "$PLIST"

  /usr/libexec/PlistBuddy -c "Delete :ExtensionDeveloperModeSettings" "$PLIST" 2>/dev/null || true
  /usr/libexec/PlistBuddy -c "Add :ExtensionDeveloperModeSettings integer 1" "$PLIST"
  /usr/libexec/PlistBuddy -c "Delete :DeveloperToolsAvailability" "$PLIST" 2>/dev/null || true
  /usr/libexec/PlistBuddy -c "Add :DeveloperToolsAvailability integer 0" "$PLIST"
${
  blockBypassModes
    ? `  /usr/libexec/PlistBuddy -c "Delete :IncognitoModeAvailability" "$PLIST" 2>/dev/null || true
  /usr/libexec/PlistBuddy -c "Add :IncognitoModeAvailability integer 1" "$PLIST"
  /usr/libexec/PlistBuddy -c "Delete :BrowserGuestModeEnabled" "$PLIST" 2>/dev/null || true
  /usr/libexec/PlistBuddy -c "Add :BrowserGuestModeEnabled bool false" "$PLIST"`
    : `  /usr/libexec/PlistBuddy -c "Delete :IncognitoModeAvailability" "$PLIST" 2>/dev/null || true
  /usr/libexec/PlistBuddy -c "Delete :BrowserGuestModeEnabled" "$PLIST" 2>/dev/null || true`
}
  chmod 644 "$PLIST"
done
`;
  }

  return `#!/bin/sh
set -e
for PLIST in ${plists}; do
  if [ -f "$PLIST" ]; then
    /usr/libexec/PlistBuddy -c "Delete :ExtensionSettings:${extensionId}" "$PLIST" 2>/dev/null || true
    /usr/libexec/PlistBuddy -c "Delete :ExtensionInstallForcelist" "$PLIST" 2>/dev/null || true
    /usr/libexec/PlistBuddy -c "Delete :ExtensionDeveloperModeSettings" "$PLIST" 2>/dev/null || true
    /usr/libexec/PlistBuddy -c "Delete :DeveloperToolsAvailability" "$PLIST" 2>/dev/null || true
    /usr/libexec/PlistBuddy -c "Delete :IncognitoModeAvailability" "$PLIST" 2>/dev/null || true
    /usr/libexec/PlistBuddy -c "Delete :BrowserGuestModeEnabled" "$PLIST" 2>/dev/null || true
  fi
done
`;
}

async function runMacOsElevatedScript(scriptContent) {
  const scriptPath = makeTempPath("amarguard-mac-policy", ".sh");
  fs.writeFileSync(scriptPath, scriptContent, { encoding: "utf8", mode: 0o700 });
  try {
    try {
      await execFileAsync("/bin/sh", [scriptPath]);
      return { ok: true, elevated: false };
    } catch {
      const escaped = scriptPath.replace(/\\/g, "\\\\").replace(/"/g, '\\"');
      await execFileAsync("osascript", [
        "-e",
        `do shell script "/bin/sh \\"${escaped}\\"" with administrator privileges`,
      ]);
      return { ok: true, elevated: true };
    }
  } finally {
    safeUnlink(scriptPath);
  }
}

// ============================================================================
// LINUX: /etc/*/policies/managed/amarguard_extension_lock.json with pkexec
// ============================================================================
function buildLinuxPolicyPayload(extensionId, updateUrl, blockBypassModes) {
  const payload = {
    ExtensionInstallForcelist: [`${extensionId};${updateUrl}`],
    ExtensionSettings: {
      [extensionId]: {
        installation_mode: "force_installed",
        update_url: updateUrl,
        toolbar_pin: "force_pinned",
      },
    },
    ExtensionDeveloperModeSettings: 1,
    DeveloperToolsAvailability: 0,
  };
  if (blockBypassModes) {
    payload.IncognitoModeAvailability = 1;
    payload.BrowserGuestModeEnabled = false;
  }
  return JSON.stringify(payload, null, 2) + "\n";
}

async function applyLinuxManagedPolicy(extensionId, updateUrl, blockBypassModes) {
  const payload = buildLinuxPolicyPayload(extensionId, updateUrl, blockBypassModes);
  let directOk = true;
  try {
    for (const target of LINUX_POLICY_FILES) {
      fs.mkdirSync(target.dir, { recursive: true });
      fs.writeFileSync(target.file, payload, { encoding: "utf8", mode: 0o644 });
    }
  } catch {
    directOk = false;
  }
  if (directOk) return { ok: true, elevated: false };

  const tmpJson = makeTempPath("amarguard-linux-policy", ".json");
  const tmpSh = makeTempPath("amarguard-linux-apply", ".sh");
  fs.writeFileSync(tmpJson, payload, { encoding: "utf8", mode: 0o644 });
  const lines = ["#!/bin/sh", "set -e"];
  for (const target of LINUX_POLICY_FILES) {
    lines.push(`mkdir -p '${target.dir}'`);
    lines.push(`cp '${tmpJson}' '${target.file}'`);
    lines.push(`chmod 644 '${target.file}'`);
  }
  fs.writeFileSync(tmpSh, lines.join("\n") + "\n", { encoding: "utf8", mode: 0o700 });
  try {
    await execFileAsync("pkexec", ["/bin/sh", tmpSh]);
    return { ok: true, elevated: true };
  } finally {
    safeUnlink(tmpJson);
    safeUnlink(tmpSh);
  }
}

async function removeLinuxManagedPolicy() {
  let directOk = true;
  try {
    for (const target of LINUX_POLICY_FILES) {
      if (fs.existsSync(target.file)) fs.unlinkSync(target.file);
    }
  } catch {
    directOk = false;
  }
  if (directOk) return { ok: true, elevated: false };

  const tmpSh = makeTempPath("amarguard-linux-remove", ".sh");
  const lines = ["#!/bin/sh", "set -e"];
  for (const target of LINUX_POLICY_FILES) {
    lines.push(`rm -f '${target.file}'`);
  }
  fs.writeFileSync(tmpSh, lines.join("\n") + "\n", { encoding: "utf8", mode: 0o700 });
  try {
    await execFileAsync("pkexec", ["/bin/sh", tmpSh]);
    return { ok: true, elevated: true };
  } finally {
    safeUnlink(tmpSh);
  }
}

// ============================================================================
// PUBLIC API: Apply, Remove, and Live Verify Organization Administrator Policy
// ============================================================================
async function applyOrganizationExtensionPolicy({
  extensionId,
  updateUrl = CHROME_WEB_STORE_UPDATE_URL,
  blockBypassModes = true,
}) {
  const validated = validateExtensionPolicyArgs(extensionId, updateUrl);

  if (process.platform === "win32") {
    await runWindowsElevatedPowerShell((resultPath) =>
      buildWindowsApplyScript(validated.extensionId, validated.updateUrl, Boolean(blockBypassModes), resultPath)
    );
    return {
      applied: true,
      message:
        "Organization Administrator policy applied (Windows HKLM for Chrome, Edge & Brave). Restart your browser to enforce — Uninstall, Disable & Developer Mode are now locked.",
    };
  }

  if (process.platform === "darwin") {
    await runMacOsElevatedScript(
      buildMacOsShellScript("apply", validated.extensionId, validated.updateUrl, Boolean(blockBypassModes))
    );
    return {
      applied: true,
      message:
        "Organization Administrator policy applied (macOS Managed Preferences for Chrome, Edge & Brave). Restart your browser to enforce.",
    };
  }

  await applyLinuxManagedPolicy(validated.extensionId, validated.updateUrl, Boolean(blockBypassModes));
  return {
    applied: true,
    message:
      "Organization Administrator policy applied (/etc/*/policies/managed for Chrome, Edge, Brave & Chromium). Restart your browser to enforce.",
  };
}

async function removeOrganizationExtensionPolicy(extensionId) {
  const cleanId = String(extensionId || "").trim().toLowerCase();
  if (!SAFE_CHROME_EXT_ID_REGEX.test(cleanId)) {
    return { removed: true, message: "Extension uninstall approved." };
  }

  if (process.platform === "win32") {
    await runWindowsElevatedPowerShell((resultPath) =>
      buildWindowsRemoveScript(cleanId, resultPath)
    );
    return {
      removed: true,
      message:
        "Uninstall approved — Windows Organization Administrator policy removed across Chrome, Edge & Brave. Restart Chrome to remove the extension.",
    };
  }

  if (process.platform === "darwin") {
    await runMacOsElevatedScript(buildMacOsShellScript("remove", cleanId, CHROME_WEB_STORE_UPDATE_URL, false));
    return {
      removed: true,
      message:
        "Uninstall approved — macOS Managed Preferences policy removed. Restart Chrome to remove the extension.",
    };
  }

  await removeLinuxManagedPolicy();
  return {
    removed: true,
    message:
      "Uninstall approved — Linux managed policy removed. Restart Chrome to remove the extension.",
  };
}

/**
 * Reads back the OS enterprise policy store (no elevation needed to read) to verify
 * whether the force-install & anti-tamper organization policy is genuinely active.
 */
async function verifyOrganizationExtensionPolicy(extensionId) {
  const cleanId = String(extensionId || "").trim().toLowerCase();
  if (!SAFE_CHROME_EXT_ID_REGEX.test(cleanId)) {
    return { verified: false, browsers: [], detail: "No locked Extension ID configured." };
  }

  const activeBrowsers = [];

  if (process.platform === "win32") {
    for (const b of WINDOWS_BROWSER_KEYS) {
      try {
        const { stdout } = await execFileAsync(
          "reg.exe",
          ["query", b.regExePath, "/v", "ExtensionSettings"],
          { windowsHide: true }
        );
        if (stdout.toLowerCase().includes(cleanId) && stdout.toLowerCase().includes("force_installed")) {
          activeBrowsers.push(b.name);
        }
      } catch {
        // Key not present for this browser
      }
    }
    return {
      verified: activeBrowsers.length > 0,
      browsers: activeBrowsers,
      detail:
        activeBrowsers.length > 0
          ? `Verified active in Windows HKLM Organization Policy (${activeBrowsers.join(", ")}).`
          : "Organization Policy not found in Windows Registry yet — click Install & Lock or Repair Policy.",
    };
  }

  if (process.platform === "darwin") {
    for (const b of MACOS_BROWSER_PLISTS) {
      try {
        const { stdout } = await execFileAsync("/usr/libexec/PlistBuddy", [
          "-c",
          `Print :ExtensionSettings:${cleanId}:installation_mode`,
          b.plistPath,
        ]);
        if (stdout.trim() === "force_installed") {
          activeBrowsers.push(b.name);
        }
      } catch {
        // Not present
      }
    }
    return {
      verified: activeBrowsers.length > 0,
      browsers: activeBrowsers,
      detail:
        activeBrowsers.length > 0
          ? `Verified active in macOS Managed Preferences (${activeBrowsers.join(", ")}).`
          : "Organization Policy not found in /Library/Managed Preferences yet.",
    };
  }

  for (const target of LINUX_POLICY_FILES) {
    try {
      if (!fs.existsSync(target.file)) continue;
      const raw = JSON.parse(fs.readFileSync(target.file, "utf8"));
      if (raw?.ExtensionSettings?.[cleanId]?.installation_mode === "force_installed") {
        activeBrowsers.push(target.name);
      }
    } catch {
      // ignore
    }
  }
  return {
    verified: activeBrowsers.length > 0,
    browsers: activeBrowsers,
    detail:
      activeBrowsers.length > 0
        ? `Verified active in Linux Managed Policies (${activeBrowsers.join(", ")}).`
        : "Organization Policy not found in /etc/*/policies/managed yet.",
  };
}

module.exports = {
  SAFE_CHROME_EXT_ID_REGEX,
  CHROME_WEB_STORE_UPDATE_URL,
  applyOrganizationExtensionPolicy,
  removeOrganizationExtensionPolicy,
  verifyOrganizationExtensionPolicy,
};
