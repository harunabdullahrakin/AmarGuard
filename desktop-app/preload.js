const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("amarGuardApi", {
  getState: () => ipcRenderer.invoke("amarguard:getState"),
  saveConfig: (config) => ipcRenderer.invoke("amarguard:saveConfig", config),
  signIn: () => ipcRenderer.invoke("amarguard:signIn"),
  signOut: () => ipcRenderer.invoke("amarguard:signOut"),
  syncNow: () => ipcRenderer.invoke("amarguard:syncNow"),
  toggleField: (field, value) => ipcRenderer.invoke("amarguard:toggleField", field, value),
  addWebRule: (pattern, ruleType) => ipcRenderer.invoke("amarguard:addWebRule", pattern, ruleType),
  deleteWebRule: (docId) => ipcRenderer.invoke("amarguard:deleteWebRule", docId),
  lockDesktopApp: (proc, label) => ipcRenderer.invoke("amarguard:lockDesktopApp", proc, label),
  unlockDesktopApp: (docId) => ipcRenderer.invoke("amarguard:unlockDesktopApp", docId),
  onStateUpdated: (cb) => ipcRenderer.on("amarguard:state", (_evt, data) => cb(data)),
});
