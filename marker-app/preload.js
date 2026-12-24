const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('marker', {
  send: (ch, data) => ipcRenderer.send(ch, data),
  on: (ch, fn) => ipcRenderer.on(ch, (e, d) => fn(d))
});
