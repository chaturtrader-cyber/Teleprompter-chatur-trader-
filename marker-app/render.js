// Shared drawing code: used by the on-screen marker and the OBS overlay page.
// Points are stored as fractions of the screen (0..1) so any canvas size shows the same picture.
(function (g) {
  const FONT = '"CTMont", "CTDeva", "Segoe UI", sans-serif';

  function scale(H) { return H / 1080; }
  function lum(hex) {
    const m = /^#?([0-9a-f]{6})$/i.exec(String(hex || ''));
    if (!m) return 1;
    const n = parseInt(m[1], 16);
    return (0.299 * (n >> 16 & 255) + 0.587 * (n >> 8 & 255) + 0.114 * (n & 255)) / 255;
  }

  function pathSmooth(ctx, pts, W, H) {
    if (!pts.length) return;
    ctx.beginPath();
    ctx.moveTo(pts[0][0] * W, pts[0][1] * H);
    if (pts.length < 3) {
      for (let i = 1; i < pts.length; i++) ctx.lineTo(pts[i][0] * W, pts[i][1] * H);
      if (pts.length === 1) ctx.lineTo(pts[0][0] * W + 0.01, pts[0][1] * H);
    } else {
      for (let i = 1; i < pts.length - 1; i++) {
        const x = pts[i][0] * W, y = pts[i][1] * H;
        const nx = (pts[i][0] + pts[i + 1][0]) / 2 * W, ny = (pts[i][1] + pts[i + 1][1]) / 2 * H;
        ctx.quadraticCurveTo(x, y, nx, ny);
      }
      const l = pts[pts.length - 1];
      ctx.lineTo(l[0] * W, l[1] * H);
    }
  }

  function box(s, W, H) {
    const a = s.pts[0], b = s.pts[s.pts.length - 1];
    let x1 = a[0] * W, y1 = a[1] * H, x2 = b[0] * W, y2 = b[1] * H;
    if (s.sq) {
      const d = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
      x2 = x1 + Math.sign(x2 - x1 || 1) * d;
      y2 = y1 + Math.sign(y2 - y1 || 1) * d;
    }
    return { x: Math.min(x1, x2), y: Math.min(y1, y2), w: Math.abs(x2 - x1), h: Math.abs(y2 - y1), x1, y1, x2, y2 };
  }

  function glow(ctx, k) {
    ctx.shadowColor = 'rgba(0,0,0,0.45)';
    ctx.shadowBlur = 6 * k;
    ctx.shadowOffsetY = 1.5 * k;
  }

  function drawStroke(ctx, s, W, H) {
    if (!s || !s.pts || !s.pts.length) return;
    const k = scale(H);
    const lw = Math.max(1, s.size * k);
    ctx.save();
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    ctx.strokeStyle = s.color;
    ctx.fillStyle = s.color;
    switch (s.tool) {
      case 'pen':
      case 'ghost':
        glow(ctx, k);
        ctx.lineWidth = lw;
        pathSmooth(ctx, s.pts, W, H);
        ctx.stroke();
        break;
      case 'hl':
        ctx.globalAlpha = 0.45;
        ctx.lineCap = 'square';
        ctx.lineWidth = lw * 4.2;
        pathSmooth(ctx, s.pts, W, H);
        ctx.stroke();
        break;
      case 'line':
      case 'arrow': {
        const b = box(s, W, H);
        glow(ctx, k);
        ctx.lineWidth = lw;
        ctx.beginPath();
        let ex = b.x2, ey = b.y2;
        const ang = Math.atan2(b.y2 - b.y1, b.x2 - b.x1);
        const head = Math.max(16 * k, lw * 3.6);
        if (s.tool === 'arrow') { ex = b.x2 - Math.cos(ang) * head * 0.6; ey = b.y2 - Math.sin(ang) * head * 0.6; }
        ctx.moveTo(b.x1, b.y1);
        ctx.lineTo(ex, ey);
        ctx.stroke();
        if (s.tool === 'arrow') {
          ctx.beginPath();
          ctx.moveTo(b.x2, b.y2);
          ctx.lineTo(b.x2 - Math.cos(ang - 0.42) * head, b.y2 - Math.sin(ang - 0.42) * head);
          ctx.lineTo(b.x2 - Math.cos(ang + 0.42) * head, b.y2 - Math.sin(ang + 0.42) * head);
          ctx.closePath();
          ctx.fill();
        }
        break;
      }
      case 'rect': {
        const b = box(s, W, H);
        glow(ctx, k);
        ctx.lineWidth = lw;
        const r = Math.min(14 * k, b.w / 2, b.h / 2);
        ctx.beginPath();
        if (ctx.roundRect) ctx.roundRect(b.x, b.y, b.w, b.h, r); else ctx.rect(b.x, b.y, b.w, b.h);
        ctx.stroke();
        break;
      }
      case 'ellipse': {
        const b = box(s, W, H);
        glow(ctx, k);
        ctx.lineWidth = lw;
        ctx.beginPath();
        ctx.ellipse(b.x + b.w / 2, b.y + b.h / 2, Math.max(1, b.w / 2), Math.max(1, b.h / 2), 0, 0, Math.PI * 2);
        ctx.stroke();
        break;
      }
      case 'hline': {
        // support / resistance line across the whole screen
        const y = s.pts[0][1] * H;
        glow(ctx, k);
        ctx.lineWidth = Math.max(2, lw * 0.6);
        ctx.setLineDash([lw * 2.6, lw * 1.6]);
        ctx.beginPath(); ctx.moveTo(0, y); ctx.lineTo(W, y); ctx.stroke();
        ctx.setLineDash([]);
        ctx.beginPath(); ctx.arc(s.pts[0][0] * W, y, Math.max(4, lw * 0.8), 0, Math.PI * 2); ctx.fill();
        break;
      }
      case 'step': {
        // numbered badge: 1, 2, 3 …
        const r = (14 + s.size * 1.6) * k;
        const x = s.pts[0][0] * W, y = s.pts[0][1] * H;
        ctx.shadowColor = 'rgba(0,0,0,0.5)'; ctx.shadowBlur = 10 * k; ctx.shadowOffsetY = 2 * k;
        ctx.beginPath(); ctx.arc(x, y, r, 0, Math.PI * 2); ctx.fill();
        ctx.shadowColor = 'transparent';
        ctx.lineWidth = 2.5 * k; ctx.strokeStyle = 'rgba(255,255,255,0.9)';
        ctx.beginPath(); ctx.arc(x, y, r - 1.2 * k, 0, Math.PI * 2); ctx.stroke();
        ctx.fillStyle = lum(s.color) > 0.6 ? '#0C0C0F' : '#FFFFFF';
        ctx.font = `800 ${r * 1.15}px ${FONT}`;
        ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
        ctx.fillText(String(s.n), x, y + r * 0.06);
        break;
      }
      case 'text': {
        const fs = s.fs * H;
        ctx.font = `800 ${fs}px ${FONT}`;
        ctx.textBaseline = 'top';
        const lines = String(s.text || '').split('\n');
        const x = s.pts[0][0] * W, y = s.pts[0][1] * H;
        // dark ink gets a soft light edge, light ink a dark edge, so text reads on any background
        const dark = lum(s.color) < 0.45;
        ctx.lineWidth = Math.max(2, fs * (dark ? 0.09 : 0.14));
        ctx.strokeStyle = dark ? 'rgba(255,255,255,0.75)' : 'rgba(7,17,42,0.85)';
        lines.forEach((ln, i) => {
          const yy = y + i * fs * 1.2;
          ctx.shadowColor = dark ? 'rgba(0,0,0,0.12)' : 'rgba(0,0,0,0.5)';
          ctx.shadowBlur = fs * (dark ? 0.1 : 0.25);
          ctx.strokeText(ln, x, yy);
          ctx.shadowBlur = 0;
          ctx.fillText(ln, x, yy);
        });
        break;
      }
    }
    ctx.restore();
  }

  // laser: a glowing trail that fades out
  function drawLaser(ctx, pts, now, W, H, color) {
    const life = 900;
    const live = pts.filter(p => now - p[2] < life);
    if (live.length < 1) return live;
    const k = scale(H);
    ctx.save();
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    for (let i = 1; i < live.length; i++) {
      const a = 1 - (now - live[i][2]) / life;
      ctx.strokeStyle = color;
      ctx.globalAlpha = Math.max(0, a);
      ctx.shadowColor = color;
      ctx.shadowBlur = 18 * k;
      ctx.lineWidth = (3 + 6 * a) * k;
      ctx.beginPath();
      ctx.moveTo(live[i - 1][0] * W, live[i - 1][1] * H);
      ctx.lineTo(live[i][0] * W, live[i][1] * H);
      ctx.stroke();
    }
    const l = live[live.length - 1];
    if (now - l[2] < 250) {
      ctx.globalAlpha = 1;
      ctx.fillStyle = '#fff';
      ctx.shadowColor = color;
      ctx.shadowBlur = 26 * k;
      ctx.beginPath();
      ctx.arc(l[0] * W, l[1] * H, 7 * k, 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.restore();
    return live;
  }

  // ink that stays for a moment and then fades away
  function drawGhosts(ctx, ghosts, now, W, H) {
    const hold = 1200, fade = 1300;
    const live = ghosts.filter(g => now - g.t < hold + fade);
    for (const g of live) {
      const a = Math.min(1, 1 - (now - g.t - hold) / fade);
      ctx.save(); ctx.globalAlpha = Math.max(0, a); drawStroke(ctx, g.s, W, H); ctx.restore();
    }
    return live;
  }

  // spotlight: darken everything except a circle around the pointer
  function drawSpot(ctx, p, r, W, H) {
    ctx.save();
    ctx.fillStyle = 'rgba(5,8,16,0.72)';
    ctx.beginPath(); ctx.rect(0, 0, W, H);
    ctx.arc(p[0] * W, p[1] * H, r * H, 0, Math.PI * 2, true);
    ctx.fill('evenodd');
    ctx.strokeStyle = 'rgba(242,193,78,0.55)'; ctx.lineWidth = 2 * H / 1080;
    ctx.beginPath(); ctx.arc(p[0] * W, p[1] * H, r * H, 0, Math.PI * 2); ctx.stroke();
    ctx.restore();
  }

  function drawAll(ctx, strokes, W, H) {
    ctx.clearRect(0, 0, W, H);
    for (const s of strokes) drawStroke(ctx, s, W, H);
  }

  g.CMR = { drawStroke, drawAll, drawLaser, drawGhosts, drawSpot, FONT };
})(typeof window !== 'undefined' ? window : globalThis);
