/* Pocket Hub — core: API client, connection state, router, UI helpers. No external code. */
'use strict';
var PH = window.PH = {};

/* ---------- utilities ---------- */
PH.esc = function (s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; });
};
PH.$ = function (sel, el) { return (el || document).querySelector(sel); };
PH.$$ = function (sel, el) { return Array.prototype.slice.call((el || document).querySelectorAll(sel)); };
PH.store = {
  get: function (k, d) { try { var v = localStorage.getItem('ph.' + k); return v == null ? d : JSON.parse(v); } catch (e) { return d; } },
  set: function (k, v) { try { localStorage.setItem('ph.' + k, JSON.stringify(v)); } catch (e) {} },
  del: function (k) { try { localStorage.removeItem('ph.' + k); } catch (e) {} }
};
PH.debounce = function (fn, ms) { var t; return function () { var a = arguments, s = this; clearTimeout(t); t = setTimeout(function () { fn.apply(s, a); }, ms); }; };
PH.hm = function (sec) {
  if (sec == null) return '–';
  var m = Math.round(sec / 60);
  if (m < 60) return m + '<small>m</small>';
  return Math.floor(m / 60) + '<small>h</small> ' + (m % 60) + '<small>m</small>';
};
PH.hmText = function (sec) { if (sec == null) return '–'; var m = Math.round(sec / 60); return m < 60 ? m + 'm' : Math.floor(m / 60) + 'h ' + (m % 60) + 'm'; };
PH.size = function (b) {
  if (b == null) return '';
  if (b < 1024) return b + ' B';
  if (b < 1048576) return Math.round(b / 1024) + ' KB';
  if (b < 1073741824) return (b / 1048576).toFixed(b < 10485760 ? 1 : 0) + ' MB';
  return (b / 1073741824).toFixed(1) + ' GB';
};
PH.ago = function (ms) {
  if (!ms) return '';
  var d = (Date.now() - ms) / 1000;
  if (d < 60) return 'just now';
  if (d < 3600) return Math.floor(d / 60) + 'm ago';
  if (d < 86400) return Math.floor(d / 3600) + 'h ago';
  if (d < 86400 * 7) return Math.floor(d / 86400) + 'd ago';
  return PH.date(ms);
};
PH.date = function (ms, opts) {
  if (!ms) return '';
  return new Date(ms).toLocaleDateString(undefined, opts || { day: 'numeric', month: 'short', year: new Date(ms).getFullYear() === new Date().getFullYear() ? undefined : 'numeric' });
};
PH.koDate = function (s) { // KOReader "yyyy-MM-dd HH:mm:ss" → ms
  if (!s) return 0;
  var m = /^(\d{4})-(\d{2})-(\d{2})(?: (\d{2}):(\d{2}):(\d{2}))?/.exec(s);
  return m ? new Date(+m[1], m[2] - 1, +m[3], +(m[4] || 0), +(m[5] || 0), +(m[6] || 0)).getTime() : 0;
};
PH.pct = function (p) { return p == null ? null : Math.round(p * 100); };
PH.hash = function (s) { var h = 0; for (var i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0; return Math.abs(h); };
PH.uid = function () { return Date.now().toString(36) + Math.random().toString(36).slice(2, 8); };

/* ---------- icons (stroke, 24 grid) ---------- */
var I = {
  home: '<path d="M3.5 10.5 12 4l8.5 6.5V19a1.5 1.5 0 0 1-1.5 1.5h-4v-6h-6v6H5A1.5 1.5 0 0 1 3.5 19z"/>',
  book: '<path d="M12 6.5C9.7 5 7 4.6 4 5v13c3-.4 5.7 0 8 1.5 2.3-1.5 5-1.9 8-1.5V5c-3-.4-5.7 0-8 1.5zM12 6.5v13"/>',
  quote: '<path d="M7 7h4v4c0 3-1.5 5-4 6M15 7h4v4c0 3-1.5 5-4 6"/>',
  check: '<path d="m5 12.5 4.5 4.5L19 7.5"/>',
  checks: '<rect x="3.5" y="4" width="17" height="16" rx="4"/><path d="m8 12 3 3 5-6"/>',
  folder: '<path d="M3.5 7.5A2 2 0 0 1 5.5 5.5h4l2 2.5h7a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  search: '<circle cx="11" cy="11" r="6.5"/><path d="m16 16 4 4"/>',
  gear: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.6 1.6 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.6 1.6 0 0 0-2.7 1.1V21a2 2 0 1 1-4 0v-.1A1.6 1.6 0 0 0 9 19.4a1.6 1.6 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1A1.6 1.6 0 0 0 3.3 14H3a2 2 0 1 1 0-4h.1A1.6 1.6 0 0 0 4.6 9a1.6 1.6 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1A1.6 1.6 0 0 0 9 4.6 1.6 1.6 0 0 0 10 3.1V3a2 2 0 1 1 4 0v.1a1.6 1.6 0 0 0 2.7 1.1l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1A1.6 1.6 0 0 0 19.4 9a1.6 1.6 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.6 1.6 0 0 0-1.5 1z"/>',
  back: '<path d="m15 5-7 7 7 7"/>',
  chev: '<path d="m9 6 6 6-6 6"/>',
  x: '<path d="M6 6l12 12M18 6 6 18"/>',
  share: '<path d="M21 3 10.5 13.5"/><path d="M21 3l-6.5 18-4-7.5L3 9.5z"/>',
  download: '<path d="M12 4v11M8 11l4 4 4-4M5 20h14"/>',
  upload: '<path d="M12 16V5M8 9l4-4 4 4M5 20h14"/>',
  trash: '<path d="M4.5 7h15M10 11v6M14 11v6M6.5 7l1 12a1.5 1.5 0 0 0 1.5 1.5h6a1.5 1.5 0 0 0 1.5-1.5l1-12M9 7V4.5h6V7"/>',
  edit: '<path d="M4 20h4L19 9a2.8 2.8 0 0 0-4-4L4 16z"/><path d="m13.5 6.5 4 4"/>',
  star: '<path d="m12 4 2.4 5 5.4.6-4 3.7 1.1 5.4L12 16l-4.9 2.7 1.1-5.4-4-3.7 5.4-.6z"/>',
  tag: '<path d="M3.5 12.5V5a1.5 1.5 0 0 1 1.5-1.5h7.5l8 8a1.5 1.5 0 0 1 0 2.1l-6.4 6.4a1.5 1.5 0 0 1-2.1 0z"/><circle cx="8" cy="8" r="1.3"/>',
  grid: '<rect x="4" y="4" width="7" height="7" rx="2"/><rect x="13" y="4" width="7" height="7" rx="2"/><rect x="4" y="13" width="7" height="7" rx="2"/><rect x="13" y="13" width="7" height="7" rx="2"/>',
  list: '<path d="M9 6h11M9 12h11M9 18h11"/><circle cx="4.5" cy="6" r="1"/><circle cx="4.5" cy="12" r="1"/><circle cx="4.5" cy="18" r="1"/>',
  play: '<path d="M8 5.5v13l10.5-6.5z"/>',
  pause: '<path d="M8 5v14M16 5v14"/>',
  reset: '<path d="M4.5 12a7.5 7.5 0 1 0 2.2-5.3L4.5 9"/><path d="M4.5 4.5V9H9"/>',
  image: '<rect x="3.5" y="4.5" width="17" height="15" rx="3"/><circle cx="9" cy="10" r="1.8"/><path d="m20.5 16-5-5-9 8.5"/>',
  doc: '<path d="M6.5 3.5h7l4 4v13h-11z"/><path d="M13.5 3.5v4h4M9 12h6M9 16h6"/>',
  audio: '<path d="M9 18V6l11-2v12"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="17.5" cy="16" r="2.5"/>',
  video: '<rect x="3.5" y="6" width="12" height="12" rx="3"/><path d="m15.5 10.5 5-3v9l-5-3z"/>',
  archive: '<rect x="3.5" y="4.5" width="17" height="5" rx="1.5"/><path d="M5 9.5V19a1.5 1.5 0 0 0 1.5 1.5h11A1.5 1.5 0 0 0 19 19V9.5M10 13h4"/>',
  file: '<path d="M6.5 3.5h7l4 4v13h-11z"/><path d="M13.5 3.5v4h4"/>',
  wifi: '<path d="M2.5 9a14 14 0 0 1 19 0M5.5 12.5a9.5 9.5 0 0 1 13 0M8.6 16a5 5 0 0 1 6.8 0"/><circle cx="12" cy="19.2" r=".9" fill="currentColor"/>',
  bolt: '<path d="M13 3 5 13.5h6L10 21l8-10.5h-6z"/>',
  sparkle: '<path d="M12 3.5 13.8 10 20.5 12l-6.7 2L12 20.5 10.2 14 3.5 12l6.7-2z"/>',
  note: '<path d="M5.5 4.5h13v11l-4 4h-9z"/><path d="M14.5 19.5v-4h4M9 9h6M9 12.5h4"/>',
  timer: '<circle cx="12" cy="13" r="7.5"/><path d="M12 9v4l2.5 2.5M9.5 3h5"/>',
  leaf: '<path d="M5 19c0-8 5-13 15-14-1 10-6 15-14 15"/><path d="M5 19 13 11"/>',
  text: '<path d="M5 6.5V5h14v1.5M12 5v14M9.5 19h5"/>',
  layout: '<rect x="4" y="3.5" width="16" height="17" rx="3"/><path d="M8 8h8M8 12h8M10 16h4"/>',
  palette: '<path d="M12 3.5a8.5 8.5 0 1 0 0 17c1.2 0 1.7-.8 1.7-1.6 0-1.2-1-1.6-1-2.6 0-.9.7-1.6 1.6-1.6h2.1a4.2 4.2 0 0 0 4.1-4.3C20.5 6.6 16.7 3.5 12 3.5z"/><circle cx="7.5" cy="12" r="1"/><circle cx="9.5" cy="8" r="1"/><circle cx="14.5" cy="8" r="1"/>',
  undo: '<path d="M9 14 4.5 9.5 9 5"/><path d="M4.5 9.5H15a5 5 0 0 1 0 10h-2"/>',
  redo: '<path d="m15 14 4.5-4.5L15 5"/><path d="M19.5 9.5H9a5 5 0 0 0 0 10h2"/>',
  copy: '<rect x="8" y="8" width="12" height="12" rx="3"/><path d="M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2"/>',
  refresh: '<path d="M19.5 12a7.5 7.5 0 0 1-13 5M4.5 12a7.5 7.5 0 0 1 13-5"/><path d="M17.5 3v4h-4M6.5 21v-4h4"/>',
  pin: '<path d="M9 4h6l-1 5 3 3v1.5H7V12l3-3zM12 13.5V20"/>',
  more: '<circle cx="6" cy="12" r="1.3"/><circle cx="12" cy="12" r="1.3"/><circle cx="18" cy="12" r="1.3"/>',
  battery: '<rect x="3" y="7.5" width="16" height="9" rx="2.5"/><path d="M21 11v2"/>',
  bookmark: '<path d="M7 4h10v16l-5-3.5L7 20z"/>',
  bars: '<path d="M6 20v-7M12 20V5M18 20v-10"/>',
  link: '<path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1"/>',
  phone: '<rect x="7" y="2.5" width="10" height="19" rx="2.5"/><path d="M11 18.5h2"/>',
  cloudoff: '<path d="M3 3l18 18M8 7.5A6 6 0 0 1 18 11a4 4 0 0 1 1.8 7.5M16 19H7a4.5 4.5 0 0 1-1.6-8.7"/>',
  logo: '<path d="M12 6.4C9.8 5 7.3 4.7 5 5v11.5c2.3-.3 4.8 0 7 1.4 2.2-1.4 4.7-1.7 7-1.4V5c-2.3-.3-4.8 0-7 1.4zM12 6.4v11.5" stroke-width="2"/>'
};
PH.icon = function (name, extra) {
  return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"' + (extra || '') + '>' + (I[name] || '') + '</svg>';
};
PH.logo = function () { return '<span class="mark">' + PH.icon('logo') + '</span>'; };

/* ---------- connection & API ---------- */
PH.conn = { state: 'unknown', lastOk: 0, device: null, retry: null };
PH.token = function () { return PH.store.get('token', null); };

PH.api = function (path, opts) {
  opts = opts || {};
  var headers = { 'X-Pocket-Hub': '1' };
  var t = PH.token(); if (t) headers.Authorization = 'Bearer ' + t;
  if (opts.json !== undefined) { headers['Content-Type'] = 'application/json'; opts.body = JSON.stringify(opts.json); }
  return fetch('/api/v1/' + path, { method: opts.method || 'GET', headers: headers, body: opts.body, credentials: 'same-origin', cache: 'no-store' })
    .then(function (r) {
      PH.setConn('online');
      if (r.status === 401 && path !== 'pair') { PH.onUnauthorized(); throw new Error('Pair this browser with your S4.'); }
      var ct = r.headers.get('Content-Type') || '';
      if (ct.indexOf('application/json') === 0) return r.json().then(function (j) { if (!r.ok) { var e = new Error(j.error || ('Error ' + r.status)); e.status = r.status; throw e; } return j; });
      if (!r.ok) throw new Error('Error ' + r.status);
      return r;
    }, function () { PH.setConn('offline'); var e = new Error('Your S4 is not reachable right now.'); e.offline = true; throw e; });
};

PH.setConn = function (s) {
  if (s === 'online') PH.conn.lastOk = Date.now();
  if (PH.conn.state === s) return;
  PH.conn.state = s;
  document.dispatchEvent(new CustomEvent('ph:conn', { detail: s }));
  if (s === 'offline' && !PH.conn.retry) {
    var delay = 3000;
    var tick = function () {
      fetch('/api/v1/health', { cache: 'no-store' }).then(function (r) { return r.json(); }).then(function (h) {
        PH.conn.retry = null; PH.setConn('online');
        if (!h.authenticated && !PH.token()) PH.onUnauthorized(); else PH.route();
      }).catch(function () { delay = Math.min(delay * 1.5, 20000); PH.conn.retry = setTimeout(tick, delay); });
    };
    PH.conn.retry = setTimeout(tick, delay);
  }
};

PH.onUnauthorized = function () {
  PH.store.del('token');
  if (!PH.pairing) { PH.pairing = true; PH.renderPairing(); }
};

/* ---------- toast & sheets ---------- */
PH.toast = function (msg, ms) {
  var t = PH.$('#toast'); t.textContent = msg; t.classList.add('show');
  clearTimeout(PH._tt); PH._tt = setTimeout(function () { t.classList.remove('show'); }, ms || 2400);
};

PH.sheet = function (html, opts) {
  opts = opts || {};
  var layer = PH.$('#sheet-layer');
  var scrim = document.createElement('div'); scrim.className = 'scrim';
  var sh = document.createElement('div'); sh.className = 'sheet' + (opts.full ? ' full' : '');
  sh.setAttribute('role', 'dialog'); sh.setAttribute('aria-modal', 'true');
  sh.innerHTML = '<div class="grab"></div>' + html;
  layer.appendChild(scrim); layer.appendChild(sh);
  requestAnimationFrame(function () { scrim.classList.add('open'); sh.classList.add('open'); });
  var api = {
    el: sh,
    close: function () {
      sh.classList.remove('open'); scrim.classList.remove('open');
      setTimeout(function () { scrim.remove(); sh.remove(); }, 340);
      if (opts.onClose) opts.onClose();
      document.removeEventListener('keydown', onKey);
    }
  };
  function onKey(e) { if (e.key === 'Escape') api.close(); }
  document.addEventListener('keydown', onKey);
  scrim.addEventListener('click', api.close);
  // swipe down to dismiss
  var y0 = null;
  sh.addEventListener('touchstart', function (e) { if (sh.scrollTop <= 0) y0 = e.touches[0].clientY; }, { passive: true });
  sh.addEventListener('touchend', function (e) { if (y0 != null && e.changedTouches[0].clientY - y0 > 90) api.close(); y0 = null; });
  PH.$$('[data-close]', sh).forEach(function (b) { b.addEventListener('click', api.close); });
  return api;
};

PH.confirm = function (title, text, okLabel, danger) {
  return new Promise(function (res) {
    var s = PH.sheet('<h3>' + PH.esc(title) + '</h3><p class="muted">' + PH.esc(text) + '</p><div class="row mt2"><button class="btn ghost block" data-no>Cancel</button><button class="btn block ' + (danger ? 'danger' : '') + '" data-ok>' + PH.esc(okLabel) + '</button></div>',
      { onClose: function () { res(false); } });
    PH.$('[data-no]', s.el).onclick = function () { s.close(); };
    PH.$('[data-ok]', s.el).onclick = function () { res(true); res = function () {}; s.close(); };
  });
};

PH.prompt = function (title, value, okLabel, opts) {
  opts = opts || {};
  return new Promise(function (res) {
    var s = PH.sheet('<h3>' + PH.esc(title) + '</h3>' + (opts.multiline ? '<textarea class="field" data-in rows="4"></textarea>' : '<input class="field" data-in>') +
      (opts.hint ? '<p class="faint" style="font-size:13px;margin:8px 4px 0">' + PH.esc(opts.hint) + '</p>' : '') +
      '<div class="row mt2"><button class="btn ghost block" data-no>Cancel</button><button class="btn block" data-ok>' + PH.esc(okLabel || 'Save') + '</button></div>',
      { onClose: function () { res(null); } });
    var inp = PH.$('[data-in]', s.el); inp.value = value || ''; setTimeout(function () { inp.focus(); }, 350);
    PH.$('[data-no]', s.el).onclick = function () { s.close(); };
    var ok = function () { var v = inp.value; res(v); res = function () {}; s.close(); };
    PH.$('[data-ok]', s.el).onclick = ok;
    if (!opts.multiline) inp.addEventListener('keydown', function (e) { if (e.key === 'Enter') ok(); });
  });
};

PH.copy = function (text) {
  var done = function () { PH.toast('Copied'); };
  if (navigator.clipboard && window.isSecureContext) return navigator.clipboard.writeText(text).then(done, fallback);
  fallback();
  function fallback() {
    var ta = document.createElement('textarea'); ta.value = text; ta.setAttribute('readonly', ''); ta.style.position = 'fixed'; ta.style.opacity = '0';
    document.body.appendChild(ta); ta.select(); ta.setSelectionRange(0, text.length);
    try { document.execCommand('copy'); done(); } catch (e) { PH.toast('Select and copy the text manually'); }
    ta.remove();
  }
};

/* ---------- covers ---------- */
/** Solid placeholder colours, picked deterministically from the book's identity so a book keeps its colour everywhere. */
PH.COVER_COLORS = ['#C8553D', '#2F5D62', '#6D597A', '#B08968', '#355C7D', '#7A9E7E', '#9C6644', '#4A4E69', '#BC6C25', '#5F7A61', '#8E5572', '#3D5A80'];
PH.wash = function (b) {
  var m = document.querySelector('.main'); if (!m) return;
  var o = m.querySelector('.cover-wash'); if (o) o.remove();
  if (!b) return;
  var w = document.createElement('div'); w.className = 'cover-wash'; w.setAttribute('aria-hidden', 'true');
  w.style.setProperty('--wash', PH.coverColor(b));
  w.innerHTML = '<i></i><b style="background-image:url(\'/api/v1/library/' + encodeURIComponent(b.id) + '/cover\')"></b>';
  m.insertBefore(w, m.firstChild);
};
/* Shared Instagram Story identity (Book Story and Weekly Recap): off-white paper, black type, one footer. */
PH.story = {
  W: 1080, H: 1920, SAFE_TOP: 250, SAFE_BOTTOM: 340,
  paper: '#FBF8F1', ink: '#0d0d0f', sub: 'rgba(13,13,15,.6)', rule: 'rgba(13,13,15,.14)',
  url: 'github.com/varrelv/pocket-os',
  img: null, // the Pocket OS mark once loaded (drawn only when present)
  /** Maker's signature at the bottom of every Story. Discreet: a small mark, one line, one URL. */
  footer: function (x, dark) {
    var markImg = PH.story.img;
    var cx = PH.story.W / 2, ink = dark ? '#FFFFFF' : PH.story.ink, sub = dark ? 'rgba(255,255,255,.7)' : PH.story.sub;
    var y = PH.story.H - 190;
    x.save();
    x.fillStyle = dark ? 'rgba(255,255,255,.35)' : PH.story.rule; x.fillRect(cx - 40, y - 56, 80, 3);
    if (markImg) { x.filter = dark ? 'invert(1)' : 'none'; x.drawImage(markImg, cx - 20, y - 36, 40, 40); x.filter = 'none'; }
    x.textAlign = 'center'; x.textBaseline = 'alphabetic';
    x.fillStyle = ink; x.font = '600 30px "PH Inter"'; x.fillText('Made with Pocket OS', cx, y + 40);
    x.fillStyle = sub; x.font = '500 26px "PH Inter"'; x.fillText(PH.story.url, cx, y + 80);
    x.restore();
  }
};
(function () { var i = new Image(); i.onload = function () { PH.story.img = i; }; i.src = '/icons/mark.svg'; })();
/* Gradient pair for a story's fallback cover (no cover image): a light and a deeper tone of the book's own colour. */
PH.coverTint = function (seed) {
  var base = PH.COVER_COLORS[PH.hash(String(seed || '')) % PH.COVER_COLORS.length];
  var n = parseInt(base.slice(1), 16), r = n >> 16 & 255, g = n >> 8 & 255, b = n & 255;
  var mix = function (v, t) { return Math.round(v + (255 - v) * t); };
  var lite = 'rgb(' + mix(r, .35) + ',' + mix(g, .35) + ',' + mix(b, .35) + ')';
  var deep = 'rgb(' + Math.round(r * .8) + ',' + Math.round(g * .8) + ',' + Math.round(b * .8) + ')';
  return [lite, deep];
};
PH.coverColor = function (b) { return PH.COVER_COLORS[PH.hash(String(b.id || b.title || '')) % PH.COVER_COLORS.length]; };
/** Book cover, nothing but the image (title and author live under it, never on it). Without an image: a solid colour with a book mark. */
PH.cover = function (b, cls) {
  return '<div class="cover ' + (cls || '') + '" style="background:' + PH.coverColor(b) + '">' +
    '<div class="ph">' + PH.icon('book') + '</div>' +
    '<img loading="lazy" alt="" src="' + PH.esc(b.cover || ('/api/v1/library/' + b.id + '/cover')) + '"></div>';
};
/* A loaded cover keeps its own proportions (the box adopts the image's ratio). */
document.addEventListener('load', function (e) {
  var t = e.target;
  if (t && t.tagName === 'IMG' && t.closest && t.closest('.cover') && t.naturalWidth > 1) {
    var r = t.naturalWidth / t.naturalHeight;
    t.parentNode.style.aspectRatio = Math.min(1, Math.max(0.5, r)).toFixed(3);
    var ph = t.parentNode.querySelector('.ph'); if (ph) ph.style.display = 'none';
  }
}, true);

/* ---------- data cache ---------- */
PH.cache = {};
PH.load = function (key, path, maxAge) {
  var c = PH.cache[key];
  if (c && Date.now() - c.at < (maxAge || 30000)) return Promise.resolve(c.data);
  return PH.api(path).then(function (d) { PH.cache[key] = { at: Date.now(), data: d }; return d; });
};
PH.invalidate = function () { for (var i = 0; i < arguments.length; i++) delete PH.cache[arguments[i]]; };

/* ---------- router ---------- */
PH.routes = {};
PH.parseHash = function () {
  var h = location.hash.replace(/^#\/?/, '');
  var q = {}; var qi = h.indexOf('?');
  if (qi >= 0) { h.slice(qi + 1).split('&').forEach(function (p) { var kv = p.split('='); if (kv[0]) q[decodeURIComponent(kv[0])] = decodeURIComponent(kv[1] || ''); }); h = h.slice(0, qi); }
  var parts = h.split('/').filter(Boolean);
  return { name: parts[0] || 'overview', parts: parts, q: q };
};
PH.go = function (path) { location.hash = '#/' + path; };
PH.section = function (name) {
  return { overview: 'overview', reading: 'reading', book: 'reading', growth: 'overview', recaps: 'overview', recap: 'overview', recaps: 'overview', recap: 'overview', highlights: 'highlights', productivity: 'productivity', note: 'productivity', files: 'files', settings: '' }[name] || '';
};

/* Missing cover images fall back to the typographic placeholder (no inline handlers: CSP blocks them). */
document.addEventListener('error', function (e) {
  var t = e.target;
  if (t && t.tagName === 'IMG' && t.closest && (t.closest('.cover') || t.hasAttribute('data-hide-on-error'))) t.remove();
}, true);
