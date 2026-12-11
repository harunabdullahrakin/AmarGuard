const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("amarGuardApi", {
  getState: () => ipcRenderer.invoke("amarguard:getState"),
  signIn: () => ipcRenderer.invoke("amarguard:signIn"),
  completeExternalSignIn: (callbackUrl) =>
    ipcRenderer.invoke("amarguard:completeExternalSignIn", callbackUrl),
  cancelSignIn: () => ipcRenderer.invoke("amarguard:cancelSignIn"),
  skipSignIn: () => ipcRenderer.invoke("amarguard:skipSignIn"),
  openSignIn: () => ipcRenderer.invoke("amarguard:openSignIn"),
  signOut: () => ipcRenderer.invoke("amarguard:signOut"),
  syncNow: () => ipcRenderer.invoke("amarguard:syncNow"),

  toggleField: (field, value) => ipcRenderer.invoke("amarguard:toggleField", field, value),
  setVisualSettings: (mode, sensitivity) =>
    ipcRenderer.invoke("amarguard:setVisualSettings", mode, sensitivity),
  setDnsProfile: (profileName) => ipcRenderer.invoke("amarguard:setDnsProfile", profileName),
  setWarningSettings: (warningThreshold, lockdownDurationMinutes) =>
    ipcRenderer.invoke("amarguard:setWarningSettings", warningThreshold, lockdownDurationMinutes),
  setScheduleSettings: (payload) =>
    ipcRenderer.invoke("amarguard:setScheduleSettings", payload),
  engageStrictCommitment: (durationMinutes) =>
    ipcRenderer.invoke("amarguard:engageStrictCommitment", durationMinutes),
  startCalmMode: (durationMinutes, preventExit) =>
    ipcRenderer.invoke("amarguard:startCalmMode", durationMinutes, preventExit),
  stopCalmMode: () => ipcRenderer.invoke("amarguard:stopCalmMode"),
  checkInStreak: () => ipcRenderer.invoke("amarguard:checkInStreak"),
  resetStreak: () => ipcRenderer.invoke("amarguard:resetStreak"),
  saveAccountabilityPartner: (name, contact) =>
    ipcRenderer.invoke("amarguard:saveAccountabilityPartner", name, contact),

  setParentEmergencyEmail: (email, lockImmediately) =>
    ipcRenderer.invoke("amarguard:setParentEmergencyEmail", email, lockImmediately),
  lockParentEmergencyEmail: () => ipcRenderer.invoke("amarguard:lockParentEmergencyEmail"),
  sendParentEmergencyCode: () => ipcRenderer.invoke("amarguard:sendParentEmergencyCode"),
  verifyParentEmergencyCode: (code) =>
    ipcRenderer.invoke("amarguard:verifyParentEmergencyCode", code),

  addWebRule: (pattern, ruleType) => ipcRenderer.invoke("amarguard:addWebRule", pattern, ruleType),
  toggleWebRule: (docId, enabled) => ipcRenderer.invoke("amarguard:toggleWebRule", docId, enabled),
  deleteWebRule: (docId) => ipcRenderer.invoke("amarguard:deleteWebRule", docId),
  lockDesktopApp: (proc, label, durationMinutes) =>
    ipcRenderer.invoke("amarguard:lockDesktopApp", proc, label, durationMinutes),
  unlockDesktopApp: (docId) => ipcRenderer.invoke("amarguard:unlockDesktopApp", docId),
  removeDevice: (docId) => ipcRenderer.invoke("amarguard:removeDevice", docId),

  lockExtension: (extId, cooldownMinutes, options) =>
    ipcRenderer.invoke("amarguard:lockExtension", extId, cooldownMinutes, options),
  repairExtensionPolicy: () => ipcRenderer.invoke("amarguard:repairExtensionPolicy"),
  verifyExtensionPolicy: () => ipcRenderer.invoke("amarguard:verifyExtensionPolicy"),
  requestExtensionUnlock: () => ipcRenderer.invoke("amarguard:requestExtensionUnlock"),
  cancelExtensionUnlock: () => ipcRenderer.invoke("amarguard:cancelExtensionUnlock"),
  approveExtensionUninstall: () => ipcRenderer.invoke("amarguard:approveExtensionUninstall"),

  checkForUpdate: () => ipcRenderer.invoke("amarguard:checkForUpdate"),
  downloadAndInstallUpdate: () => ipcRenderer.invoke("amarguard:downloadAndInstallUpdate"),
  openReleasePage: () => ipcRenderer.invoke("amarguard:openReleasePage"),
  dismissUpdate: () => ipcRenderer.invoke("amarguard:dismissUpdate"),

  onStateUpdated: (cb) => {
    const listener = (_evt, data) => cb(data);
    ipcRenderer.on("amarguard:state", listener);
    return () => ipcRenderer.removeListener("amarguard:state", listener);
  },
});
