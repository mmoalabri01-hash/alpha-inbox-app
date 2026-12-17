// alpha Inbox — Windows desktop shell for
// https://alpha-form-to-discord.mmoalabri01.workers.dev/
//
// Loads the inbox Worker directly, keeps the admin session cookie persistent,
// and grants the browser Notification permission so the inbox v7 bell works.

const { app, BrowserWindow, session, shell } = require('electron');
const path = require('node:path');

const APP_URL = 'https://alpha-form-to-discord.mmoalabri01.workers.dev/';
const APP_ORIGIN = 'https://alpha-form-to-discord.mmoalabri01.workers.dev';
const APP_ID = 'com.alpha.inbox';

app.setAppUserModelId(APP_ID);

// Single instance: focus the existing window instead of opening another one.
const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  let mainWindow = null;

  function isAppUrl(raw) {
    try {
      return new URL(raw).origin === APP_ORIGIN;
    } catch {
      return false;
    }
  }

  function openExternal(raw) {
    try {
      const u = new URL(raw);
      if (u.protocol === 'http:' || u.protocol === 'https:' || u.protocol === 'mailto:') {
        shell.openExternal(u.toString());
      }
    } catch { /* ignore invalid URLs */ }
  }

  function createWindow() {
    mainWindow = new BrowserWindow({
      width: 1120,
      height: 880,
      minWidth: 380,
      minHeight: 560,
      title: 'رسائل alpha',
      backgroundColor: '#04070f',
      icon: path.join(__dirname, 'build', 'icon.ico'),
      autoHideMenuBar: true,
      show: false,
      webPreferences: {
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        spellcheck: false,
        backgroundThrottling: false
      }
    });

    mainWindow.once('ready-to-show', () => mainWindow.show());

    // Same-origin links (login/logout/inbox actions) stay in the app.
    // External links open in the default browser.
    mainWindow.webContents.setWindowOpenHandler(({ url }) => {
      if (isAppUrl(url)) {
        mainWindow.loadURL(url);
      } else {
        openExternal(url);
      }
      return { action: 'deny' };
    });

    mainWindow.webContents.on('will-navigate', (event, url) => {
      if (!isAppUrl(url)) {
        event.preventDefault();
        openExternal(url);
      }
    });

    mainWindow.on('closed', () => { mainWindow = null; });

    mainWindow.loadURL(APP_URL);

    // Optional smoke test: ALPHA_SMOKE=1 prints page + notification state and exits.
    if (process.env.ALPHA_SMOKE === '1') {
      mainWindow.webContents.once('did-finish-load', async () => {
        try {
          const title = mainWindow.getTitle();
          const info = await mainWindow.webContents.executeJavaScript(`(async () => {
            const out = { title: document.title, href: location.href, notif: typeof Notification };
            try {
              if (typeof Notification !== 'undefined') {
                out.before = Notification.permission;
                if (Notification.permission === 'default') {
                  out.asked = await Notification.requestPermission();
                }
                out.after = Notification.permission;
              }
            } catch (e) { out.err = String(e && e.message || e); }
            return out;
          })()`);
          console.log('SMOKE_WINDOW_TITLE=' + title);
          console.log('SMOKE_RESULT=' + JSON.stringify(info));
        } catch (err) {
          console.error('SMOKE_ERROR=' + (err && err.stack ? err.stack : String(err)));
        }
        setTimeout(() => app.quit(), 250);
      });
    }
  }

  app.whenReady().then(() => {
    const ses = session.defaultSession;

    // Grant notifications (needed by the inbox v7 bell + live polling).
    const extraAllowed = ['notifications', 'clipboard-read', 'clipboard-sanitized-write', 'fullscreen'];
    ses.setPermissionRequestHandler((webContents, permission, callback) => {
      const url = webContents.getURL() || '';
      if (permission === 'notifications') {
        callback(isAppUrl(url) || url === '');
        return;
      }
      callback(extraAllowed.includes(permission));
    });
    ses.setPermissionCheckHandler((webContents, permission, requestingOrigin) => {
      if (permission === 'notifications') {
        return requestingOrigin === APP_ORIGIN || isAppUrl(requestingOrigin || '');
      }
      return extraAllowed.includes(permission);
    });

    createWindow();

    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) createWindow();
    });
  });

  app.on('second-instance', () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.show();
      mainWindow.focus();
    }
  });

  app.on('window-all-closed', () => {
    app.quit();
  });
}
