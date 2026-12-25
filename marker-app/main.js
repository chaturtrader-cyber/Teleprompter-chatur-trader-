// Chatur Screen Marker – main process
const { app, BrowserWindow, ipcMain, globalShortcut, screen, Tray, Menu, nativeImage, clipboard, dialog, desktopCapturer, shell } = require('electron');
const path = require('path');
const http = require('http');
const fs = require('fs');

const PORT = 7788;
let drawWin = null, tbWin = null, tray = null;
let drawMode = false;
let toolbarOnStream = false;
let displayId = null;
let scene = { strokes: [], board: 'screen' };
const sseClients = new Set();

if (!app.requestSingleInstanceLock()) { app.quit(); }

function targetDisplay() {
  const all = screen.getAllDisplays();
  return all.find(d => d.id === displayId) || screen.getPrimaryDisplay();
}

function createDrawWindow() {
  const d = targetDisplay();
  drawWin = new BrowserWindow({
    x: d.bounds.x, y: d.bounds.y, width: d.bounds.width, height: d.bounds.height,
    transparent: true, frame: false, resizable: false, movable: false, hasShadow: false,
    skipTaskbar: true, focusable: true, alwaysOnTop: true, fullscreenable: false,
    backgroundColor: '#00000000',
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false }
  });
  drawWin.setAlwaysOnTop(true, 'screen-saver');
  drawWin.setVisibleOnAllWorkspaces(true);
  drawWin.loadFile('draw.html');
  drawWin.setIgnoreMouseEvents(true);
  drawWin.on('closed', () => { drawWin = null; });
  // when the drawing layer takes focus (typing text, clicking), Windows lifts it above the toolbar: put the toolbar back on top
  drawWin.on('focus', keepToolbarOnTop);
  drawWin.on('show', keepToolbarOnTop);
}

function createToolbar() {
  const d = targetDisplay();
  tbWin = new BrowserWindow({
    x: d.workArea.x + d.workArea.width - 84, y: d.workArea.y + 120,
    width: 64, height: 640, transparent: true, frame: false, resizable: false,
    skipTaskbar: false, alwaysOnTop: true, hasShadow: false, backgroundColor: '#00000000',
    title: 'Chatur Screen Marker', icon: path.join(__dirname, 'logo.png'),
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false }
  });
  tbWin.setAlwaysOnTop(true, 'screen-saver', 1);
  tbWin.setVisibleOnAllWorkspaces(true);
  tbWin.setContentProtection(!toolbarOnStream); // keep the toolbar out of OBS / Streamlabs capture
  tbWin.loadFile('toolbar.html');
  tbWin.on('closed', () => { tbWin = null; app.quit(); });
}

function keepToolbarOnTop() {
  if (!tbWin || tbWin.isDestroyed() || !tbWin.isVisible()) return;
  tbWin.setAlwaysOnTop(true, 'screen-saver', 1);
  tbWin.moveTop();
}
setInterval(() => { if (drawMode) keepToolbarOnTop(); }, 700);

function sendState() {
  const st = { drawMode, toolbarOnStream, port: PORT };
  if (tbWin) tbWin.webContents.send('state', st);
  if (drawWin) drawWin.webContents.send('state', st);
  buildTrayMenu();
}

function setDrawMode(on) {
  drawMode = on;
  if (drawWin) {
    drawWin.setIgnoreMouseEvents(!on);
    if (on) { drawWin.showInactive(); drawWin.focus(); }
    drawWin.setAlwaysOnTop(true, 'screen-saver');
  }
  keepToolbarOnTop();
  setTimeout(keepToolbarOnTop, 60);
  sendState();
}

function toDraw(cmd, arg) { if (drawWin) drawWin.webContents.send('cmd', { cmd, arg }); }

/* ---------- OBS / Streamlabs browser source server ---------- */
function broadcast(msg) {
  const data = 'data: ' + JSON.stringify(msg) + '\n\n';
  for (const res of sseClients) { try { res.write(data); } catch (e) { sseClients.delete(res); } }
}

function startServer() {
  const srv = http.createServer((req, res) => {
    const url = (req.url || '/').split('?')[0];
    if (url === '/events') {
      res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', 'Connection': 'keep-alive', 'Access-Control-Allow-Origin': '*' });
      res.write('retry: 1000\n\n');
      res.write('data: ' + JSON.stringify({ t: 'board', v: scene.board, strokes: scene.strokes }) + '\n\n');
      sseClients.add(res);
      req.on('close', () => sseClients.delete(res));
      return;
    }
    const files = { '/': 'overlay.html', '/overlay': 'overlay.html', '/render.js': 'render.js',
      '/logo.png': 'logo.png', '/logo_full.png': 'logo_full.png', '/fonts/montserrat_xb.ttf': 'fonts/montserrat_xb.ttf', '/fonts/noto_deva_b.ttf': 'fonts/noto_deva_b.ttf' };
    const f = files[url];
    if (!f) { res.writeHead(404); res.end('not found'); return; }
    const type = f.endsWith('.html') ? 'text/html; charset=utf-8' : f.endsWith('.js') ? 'application/javascript' : f.endsWith('.png') ? 'image/png' : 'font/ttf';
    fs.readFile(path.join(__dirname, f), (err, buf) => {
      if (err) { res.writeHead(500); res.end(); return; }
      res.writeHead(200, { 'Content-Type': type, 'Cache-Control': 'no-cache' });
      res.end(buf);
    });
  });
  srv.on('error', () => { /* port busy: overlay disabled */ });
  srv.listen(PORT, '127.0.0.1');
  setInterval(() => { for (const r of sseClients) { try { r.write(': ping\n\n'); } catch (e) { } } }, 15000);
}

/* ---------- screenshot (screen + marks) ---------- */
async function screenshot() {
  try {
    const d = targetDisplay();
    const size = { width: Math.round(d.size.width * d.scaleFactor), height: Math.round(d.size.height * d.scaleFactor) };
    const sources = await desktopCapturer.getSources({ types: ['screen'], thumbnailSize: size });
    const src = sources.find(x => String(x.display_id) === String(d.id)) || sources[0];
    if (!src) throw new Error('no screen');
    const img = src.thumbnail;
    const dir = path.join(app.getPath('pictures'), 'Chatur Marker');
    fs.mkdirSync(dir, { recursive: true });
    const p2 = n => String(n).padStart(2, '0');
    const t = new Date();
    const file = path.join(dir, `Chatur_${t.getFullYear()}-${p2(t.getMonth() + 1)}-${p2(t.getDate())}_${p2(t.getHours())}${p2(t.getMinutes())}${p2(t.getSeconds())}.png`);
    fs.writeFileSync(file, img.toPNG());
    clipboard.writeImage(img);
    lastShot = file;
    if (tbWin) tbWin.webContents.send('toast', 'Saved · Pictures › Chatur Marker  (also copied)');
  } catch (e) {
    if (tbWin) tbWin.webContents.send('toast', 'Screenshot failed');
  }
}
let lastShot = null;

/* ---------- tray ---------- */
function buildTrayMenu() {
  if (!tray) return;
  const displays = screen.getAllDisplays().map((d, i) => ({
    label: `Screen ${i + 1} (${d.bounds.width}×${d.bounds.height})`, type: 'radio',
    checked: targetDisplay().id === d.id, click: () => moveToDisplay(d.id)
  }));
  tray.setContextMenu(Menu.buildFromTemplate([
    { label: 'Chatur Screen Marker', enabled: false },
    { type: 'separator' },
    { label: drawMode ? 'Stop drawing  (Ctrl+Shift+D)' : 'Start drawing  (Ctrl+Shift+D)', click: () => setDrawMode(!drawMode) },
    { label: 'Clear all  (Ctrl+Shift+X)', click: () => toDraw('clear') },
    { label: 'Show / hide toolbar  (Ctrl+Shift+T)', click: toggleToolbar },
    { label: 'Show toolbar on stream', type: 'checkbox', checked: toolbarOnStream, click: (m) => setToolbarOnStream(m.checked) },
    { label: 'Board', submenu: [['Off (screen)', 'screen'], ['White board', 'white'], ['Black board', 'black'], ['Navy board', 'navy']]
        .map(([l, v]) => ({ label: l, type: 'radio', checked: scene.board === v, click: () => toDraw('board', v) })) },
    { label: 'Screenshot  (Ctrl+Shift+S)', click: screenshot },
    { label: 'Open screenshots folder', click: () => { const d = path.join(app.getPath('pictures'), 'Chatur Marker'); fs.mkdirSync(d, { recursive: true }); shell.openPath(d); } },
    { label: 'Draw on screen', submenu: displays },
    { type: 'separator' },
    { label: 'Copy OBS / Streamlabs overlay link', click: () => clipboard.writeText(`http://127.0.0.1:${PORT}/overlay`) },
    { type: 'separator' },
    { label: 'Close Chatur Screen Marker  (Ctrl+Shift+Q)', click: () => app.quit() }
  ]));
}

function setToolbarOnStream(v) {
  toolbarOnStream = v;
  if (tbWin) tbWin.setContentProtection(!v);
  sendState();
}

function toggleToolbar() {
  if (!tbWin) return;
  if (tbWin.isVisible()) tbWin.hide(); else { tbWin.showInactive(); tbWin.moveTop(); }
}

function moveToDisplay(id) {
  displayId = id;
  const d = targetDisplay();
  if (drawWin) drawWin.setBounds(d.bounds);
  if (tbWin) {
    const b = tbWin.getBounds();
    tbWin.setPosition(d.workArea.x + d.workArea.width - b.width - 20, d.workArea.y + 120);
  }
  buildTrayMenu();
}

/* ---------- ipc ---------- */
ipcMain.on('set-draw', (e, on) => setDrawMode(!!on));
ipcMain.on('toggle-draw', () => setDrawMode(!drawMode));
ipcMain.on('to-draw', (e, m) => {
  if (m && m.cmd === 'tool' && !drawMode) setDrawMode(true);
  toDraw(m.cmd, m.arg);
  setTimeout(keepToolbarOnTop, 30);
});
ipcMain.on('draw-status', (e, st) => { if (tbWin) tbWin.webContents.send('draw-status', st); });
ipcMain.on('scene', (e, msg) => {
  if (msg.t === 'full') scene.strokes = msg.strokes;
  else if (msg.t === 'board') { scene.board = msg.v; scene.strokes = msg.strokes; buildTrayMenu(); }
  else if (msg.t === 'add') scene.strokes.push(msg.stroke);
  broadcast(msg);
});
ipcMain.on('tb-size', (e, s) => {
  if (!tbWin || !s) return;
  const b = tbWin.getBounds();
  const w = Math.ceil(s.w), h = Math.ceil(s.h);
  if (b.width !== w || b.height !== h) {
    // keep the right edge where it is, so the dot and the bar stay in the same corner
    tbWin.setBounds({ x: Math.round(b.x + b.width - w), y: b.y, width: w, height: h });
  }
});
ipcMain.on('tb-move', (e, d) => {
  if (!tbWin) return;
  const b = tbWin.getBounds();
  tbWin.setPosition(Math.round(b.x + d.dx), Math.round(b.y + d.dy));
});
ipcMain.on('copy-overlay', () => clipboard.writeText(`http://127.0.0.1:${PORT}/overlay`));
ipcMain.on('toolbar-on-stream', (e, v) => setToolbarOnStream(!!v));
ipcMain.on('quit', () => app.quit());
ipcMain.on('get-state', () => sendState());
ipcMain.on('screenshot', () => screenshot());
ipcMain.on('open-shots', () => { const d = path.join(app.getPath('pictures'), 'Chatur Marker'); fs.mkdirSync(d, { recursive: true }); shell.openPath(d); });

app.whenReady().then(() => {
  startServer();
  createDrawWindow();
  createToolbar();
  try {
    tray = new Tray(nativeImage.createFromPath(path.join(__dirname, 'tray.png')));
    tray.setToolTip('Chatur Screen Marker');
    tray.on('click', toggleToolbar);
    buildTrayMenu();
  } catch (e) { }
  const reg = (k, fn) => { try { globalShortcut.register(k, fn); } catch (e) { } };
  reg('CommandOrControl+Shift+D', () => setDrawMode(!drawMode));
  reg('CommandOrControl+Shift+X', () => toDraw('clear'));
  reg('CommandOrControl+Shift+T', toggleToolbar);
  reg('CommandOrControl+Shift+Z', () => toDraw('undo'));
  reg('CommandOrControl+Shift+H', () => toDraw('hideAll'));
  reg('CommandOrControl+Shift+B', () => toDraw('boardNext'));
  reg('CommandOrControl+Shift+S', screenshot);
  reg('CommandOrControl+Shift+Q', () => app.quit());
  screen.on('display-removed', () => moveToDisplay(screen.getPrimaryDisplay().id));
});

app.on('will-quit', () => globalShortcut.unregisterAll());
app.on('window-all-closed', () => app.quit());
