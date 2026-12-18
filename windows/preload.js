// alpha Inbox — Windows preload bridge.
// Exposes a small native notification API to the inbox page so toasts are
// created by Electron's main-process Notification (the renderer Notification
// API alone does not reach the Windows Action Center inside the shell).

const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('AlphaNotify', {
  platform: 'windows',
  show: (title, body, tag) => {
    try {
      ipcRenderer.send('alpha:notify', {
        title: typeof title === 'string' ? title : '',
        body: typeof body === 'string' ? body : '',
        tag: typeof tag === 'string' ? tag : ''
      });
    } catch { /* ignore */ }
  },
  setEnabled: (on) => {
    try { ipcRenderer.send('alpha:set-enabled', !!on); } catch { /* ignore */ }
  },
  openSettings: () => {
    try { ipcRenderer.send('alpha:open-settings'); } catch { /* ignore */ }
  }
});
