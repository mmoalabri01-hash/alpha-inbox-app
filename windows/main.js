// alpha Inbox — Windows desktop shell for
// https://alpha-form-to-discord.mmoalabri01.workers.dev/
//
// Loads the inbox Worker directly, keeps the admin session cookie persistent,
// grants the browser Notification permission so the inbox v7 bell works, and
// lives in the system tray so notifications keep arriving in the background.

const { app, BrowserWindow, Menu, Notification, Tray, ipcMain, nativeImage, session, shell } = require('electron');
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
  let tray = null;
  let isQuitting = false;
  let trayHintShown = false;
  let notificationsEnabled = true;
  const recentNotifyTags = new Map();
  const startHidden = process.argv.includes('--hidden');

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

  function showWindow() {
    if (!mainWindow) {
      createWindow();
      return;
    }
    if (mainWindow.isMinimized()) mainWindow.restore();
    mainWindow.show();
    mainWindow.focus();
  }

  // Native Windows toasts are created in the main process: Chromium's
  // renderer Notification API does not reach the Windows Action Center inside
  // Electron. The inbox page calls window.AlphaNotify.show(title, body, tag).
  function showNativeNotification(payload) {
    if (!notificationsEnabled) return;
    const data = payload && typeof payload === 'object' ? payload : {};
    const title = (typeof data.title === 'string' && data.title.trim()) || 'رسالة جديدة — alpha';
    const body = typeof data.body === 'string' ? data.body : '';
    const tag = typeof data.tag === 'string' ? data.tag : '';
    const now = Date.now();
    if (tag) {
      const prev = recentNotifyTags.get(tag);
      if (prev && now - prev < 5000) return;
      recentNotifyTags.set(tag, now);
      for (const [key, at] of recentNotifyTags) {
        if (now - at > 60000) recentNotifyTags.delete(key);
      }
    }
    try {
      if (!Notification.isSupported()) return;
      const toast = new Notification({
        title,
        body,
        icon: path.join(__dirname, 'build', 'icon.ico')
      });
      toast.on('click', () => { showWindow(); });
      toast.show();
    } catch (err) {
      console.error('NOTIFY_ERROR=' + (err && err.message ? err.message : String(err)));
    }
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
        preload: path.join(__dirname, 'preload.js'),
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        spellcheck: false,
        // Keep live polling + notifications working while minimized/hidden.
        backgroundThrottling: false
      }
    });

    mainWindow.once('ready-to-show', () => {
      if (!startHidden) mainWindow.show();
    });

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

    // Closing the window keeps the app running in the system tray so polling
    // and notifications continue; use tray menu "الخروج" to really quit.
    mainWindow.on('close', (event) => {
      if (isQuitting) return;
      event.preventDefault();
      mainWindow.hide();
      if (tray && !trayHintShown) {
        trayHintShown = true;
        try {
          tray.displayBalloon({
            title: 'رسائل alpha',
            content: 'التطبيق يعمل في الخلفية وستصلك الإشعارات عند وصول رسائل جديدة.',
            iconType: 'info'
          });
        } catch { /* balloon unsupported */ }
      }
    });

    mainWindow.on('closed', () => { mainWindow = null; });

    // Reflect unread count in the tray tooltip (page title is "(N) رسائل alpha").
    mainWindow.webContents.on('page-title-updated', (_event, title) => {
      if (tray) {
        try { tray.setToolTip(title || 'رسائل alpha'); } catch { /* ignore */ }
      }
    });

    mainWindow.webContents.setUserAgent(
      mainWindow.webContents.getUserAgent() + ' alphaInboxDesktop/' + app.getVersion()
    );

    mainWindow.loadURL(APP_URL);

    // Optional smoke test: ALPHA_SMOKE=1 prints page + notification state and exits.
    if (process.env.ALPHA_SMOKE === '1') {
      mainWindow.webContents.once('did-finish-load', async () => {
        try {
          const title = mainWindow.getTitle();
          const info = await mainWindow.webContents.executeJavaScript(`(async () => {
            const out = { title: document.title, href: location.href, notif: typeof Notification, bridge: (typeof window.AlphaNotify) + '/' + (window.AlphaNotify && window.AlphaNotify.platform || '') + '/' + (window.AlphaNotify && typeof window.AlphaNotify.show || '') };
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
          console.log('SMOKE_TRAY=' + (tray ? 'yes' : 'no'));
          console.log('SMOKE_RESULT=' + JSON.stringify(info));
        } catch (err) {
          console.error('SMOKE_ERROR=' + (err && err.stack ? err.stack : String(err)));
        }
        setTimeout(() => app.quit(), 250);
      });
    }
  }

  function createTray() {
    try {
      const iconPath = path.join(__dirname, 'build', 'icon.ico');
      const image = nativeImage.createFromPath(iconPath);
      tray = new Tray(image);
      tray.setToolTip('رسائل alpha');
      refreshTrayMenu();
      tray.on('click', showWindow);
      tray.on('double-click', showWindow);
    } catch (err) {
      tray = null;
      console.error('TRAY_ERROR=' + (err && err.message ? err.message : String(err)));
    }
  }

  function refreshTrayMenu() {
    if (!tray) return;
    let openAtLogin = false;
    try { openAtLogin = !!app.getLoginItemSettings().openAtLogin; } catch { /* ignore */ }
    const menu = Menu.buildFromTemplate([
      { label: 'فتح رسائل alpha', click: showWindow },
      {
        label: 'إعدادات إشعارات Windows',
        click: () => {
          try { shell.openExternal('ms-settings:notifications'); } catch { /* ignore */ }
        }
      },
      { type: 'separator' },
      {
        label: 'تشغيل تلقائي مع Windows',
        type: 'checkbox',
        checked: openAtLogin,
        click: (item) => {
          try {
            app.setLoginItemSettings({ openAtLogin: item.checked, args: ['--hidden'] });
          } catch { /* ignore */ }
          refreshTrayMenu();
        }
      },
      { type: 'separator' },
      {
        label: 'الخروج',
        click: () => {
          isQuitting = true;
          app.quit();
        }
      }
    ]);
    tray.setContextMenu(menu);
  }

  app.whenReady().then(() => {
    const ses = session.defaultSession;

    // Native notification bridge (renderer -> main-process Windows toast).
    ipcMain.on('alpha:notify', (_event, payload) => showNativeNotification(payload));
    ipcMain.on('alpha:set-enabled', (_event, on) => { notificationsEnabled = !!on; });
    ipcMain.on('alpha:open-settings', () => {
      try { shell.openExternal('ms-settings:notifications'); } catch { /* ignore */ }
    });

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

    createTray();
    createWindow();

    app.on('activate', () => {
      showWindow();
    });
  });

  app.on('before-quit', () => {
    isQuitting = true;
  });

  app.on('second-instance', () => {
    showWindow();
  });

  app.on('window-all-closed', () => {
    // Keep running in the tray after the window is closed.
    if (isQuitting) app.quit();
  });

  app.on('will-quit', () => {
    if (tray) {
      try { tray.destroy(); } catch { /* ignore */ }
      tray = null;
    }
  });
}
