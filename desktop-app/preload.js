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
  addWebRule: (pattern, ruleType) => ipcRenderer.invoke("amarguard:addWebRule", pattern, ruleType),
  deleteWebRule: (docId) => ipcRenderer.invoke("amarguard:deleteWebRule", docId),
  lockDesktopApp: (proc, label) => ipcRenderer.invoke("amarguard:lockDesktopApp", proc, label),
  unlockDesktopApp: (docId) => ipcRenderer.invoke("amarguard:unlockDesktopApp", docId),
  lockExtension: (extId, cooldownMinutes, options) =>
    ipcRenderer.invoke("amarguard:lockExtension", extId, cooldownMinutes, options),
  repairExtensionPolicy: () => ipcRenderer.invoke("amarguard:repairExtensionPolicy"),
  verifyExtensionPolicy: () => ipcRenderer.invoke("amarguard:verifyExtensionPolicy"),
  requestExtensionUnlock: () => ipcRenderer.invoke("amarguard:requestExtensionUnlock"),
  cancelExtensionUnlock: () => ipcRenderer.invoke("amarguard:cancelExtensionUnlock"),
  approveExtensionUninstall: () => ipcRenderer.invoke("amarguard:approveExtensionUninstall"),
  onStateUpdated: (cb) => {
    const listener = (_evt, data) => cb(data);
    ipcRenderer.on("amarguard:state", listener);
    return () => ipcRenderer.removeListener("amarguard:state", listener);
  },
});
