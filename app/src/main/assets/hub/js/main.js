/* Pocket Hub — app shell, navigation, router, pairing, settings, boot */
'use strict';
(function () {
  var esc = PH.esc, icon = PH.icon;

  var NAV = [
    { id: 'overview', label: 'Overview', icon: 'home' },
    { id: 'reading', label: 'Reading', icon: 'book' },
    { id: 'highlights', label: 'Highlights', icon: 'quote' },
    { id: 'productivity', label: 'Productivity', icon: 'checks' },
    { id: 'files', label: 'Files', icon: 'folder' }
  ];

  /* ---------- shell ---------- */
  function shell() {
    var root = PH.$('#root');
    var side = '<aside class="side"><a class="brand" href="#/overview" style="height:auto;padding:0;background:none;box-shadow:none">' + PH.logo() +
      '<span>Pocket Hub<small>Pocket OS · XTEINK S4</small></span></a>' +
      NAV.map(function (n) { return '<a href="#/' + n.id + '" data-nav="' + n.id + '">' + icon(n.icon) + n.label + '</a>'; }).join('') +
      '<button class="btn create" data-create>' + icon('plus') + 'Create</button>' +
      '<a href="#/settings" data-nav="settings">' + icon('gear') + 'Settings</a>' +
      '<div class="foot">Your personal space, beyond the screen.</div></aside>';
    var top = '<header class="topbar"><a class="brand" href="#/overview">' + PH.logo() + '<span>Pocket Hub</span></a><span class="sp"></span>' +
      '<div class="device-pill" data-dev title="Connection to your S4"><span class="dot wait" data-dot></span><span data-devtxt>S4</span></div>' +
      '<a class="icon-btn" href="#/settings" aria-label="Settings">' + icon('gear') + '</a></header>';
    var nav = '<nav class="nav" aria-label="Main"><div class="pill">' +
      NAV.map(function (n) { return '<a href="#/' + n.id + '" data-nav="' + n.id + '" aria-label="' + n.label + '">' + icon(n.icon) + '</a>'; }).join('') +
      '</div><button class="fab" data-create aria-label="Create">' + icon('plus') + '</button></nav>';
    root.innerHTML = '<div class="app">' + side + '<main class="main">' + top + '<div data-banner></div><div class="page" data-page></div></main></div>' + nav;
    PH.$$('[data-create]', root).forEach(function (b) { b.onclick = quickSheet; });
    PH.shellReady = true;
    updateConn();
    refreshDevice();
  }

  function updateConn() {
    var dot = PH.$('[data-dot]'), txt = PH.$('[data-devtxt]'), ban = PH.$('[data-banner]');
    if (!dot) return;
    var s = PH.conn.state, d = PH.conn.device;
    dot.className = 'dot' + (s === 'offline' ? ' off' : s === 'online' ? '' : ' wait');
    var bat = d && d.battery != null ? ' · ' + d.battery + '%' + (d.charging ? ' ⚡' : '') : '';
    txt.textContent = s === 'offline' ? 'S4 offline' : 'S4' + bat;
    ban.innerHTML = s === 'offline'
      ? '<div class="banner">' + icon('cloudoff') + '<span>Your S4 is not reachable. Pocket Hub runs only while its screen is open on the S4: open it there, and check you are on the same Wi-Fi. Reconnecting automatically…</span></div>'
      : '';
  }
  function refreshDevice() {
    PH.api('device').then(function (d) { PH.conn.device = d; updateConn(); }).catch(function () {});
  }
  document.addEventListener('ph:conn', updateConn);
  setInterval(function () { if (PH.shellReady && !document.hidden && PH.conn.state !== 'offline') refreshDevice(); }, 20000); // also the session heartbeat: the S4 closes Pocket Hub when it stops hearing from this page
  document.addEventListener('visibilitychange', function () {
    if (!document.hidden && PH.shellReady) { refreshDevice(); }
  });

  /* ---------- router ---------- */
  PH.route = function () {
    if (!PH.shellReady) { if (!PH.pairing) boot(); return; }
    var ctx = PH.parseHash();
    PH.wash(null);
    if (PH._focusTimer) { clearInterval(PH._focusTimer); PH._focusTimer = null; }
    var sec = PH.section(ctx.name);
    PH.$$('[data-nav]').forEach(function (a) { var on = a.getAttribute('data-nav') === sec || a.getAttribute('data-nav') === ctx.name; a.classList.toggle('on', on); if (on) a.setAttribute('aria-current', 'page'); else a.removeAttribute('aria-current'); });
    var fn = PH.routes[ctx.name] || PH.routes.overview;
    var old = PH.$('[data-page]');
    var page = document.createElement('div'); page.className = 'page'; page.setAttribute('data-page', '');
    old.replaceWith(page);
    if (PH._lastRoute !== location.hash) window.scrollTo(0, 0);
    PH._lastRoute = location.hash;
    document.title = (ctx.name === 'overview' ? '' : (NAV.filter(function (n) { return n.id === sec; })[0] || { label: '' }).label + ' · ').replace(/^ · $/, '') + 'Pocket Hub';
    try { fn(ctx, page); } catch (e) { console.error(e); page.innerHTML = PH.errorBox(e, true); var r = PH.$('[data-retry]', page); if (r) r.onclick = PH.route; }
  };
  window.addEventListener('hashchange', function () { if (!PH.pairing) PH.route(); });

  /* ---------- quick actions ---------- */
  var QA = [
    { id: 'note', label: 'Add note', icon: 'note' },
    { id: 'task', label: 'Add task', icon: 'checks' },
    { id: 'focus', label: 'Start focus', icon: 'timer' },
    { id: 'upload', label: 'Upload files', icon: 'upload' },
    { id: 'story', label: 'Create story', icon: 'share' }
  ];
  PH.QA = QA;
  function quickSheet() {
    var s = PH.sheet('<h3>Create</h3><div class="quick mt">' + QA.map(function (q, i) {
      return '<button class="qa' + (i === 4 ? ' primary' : '') + '" data-q="' + q.id + '"><span class="c">' + icon(q.icon) + '</span>' + q.label + '</button>';
    }).join('') + '</div>');
    PH.$$('[data-q]', s.el).forEach(function (b) { b.onclick = function () { s.close(); PH.quick(b.getAttribute('data-q')); }; });
  }
  PH.quickSheet = quickSheet;

  PH.quick = function (a) {
    if (a === 'note') return PH.go('note/new');
    if (a === 'focus') return PH.go('productivity?tab=focus');
    if (a === 'story') return PH.go('studio');
    if (a === 'upload') { PH.go('files?tab=uploads'); setTimeout(function () { if (PH.pickFiles) PH.pickFiles(); }, 60); return; }
    if (a === 'task') {
      PH.api('checklists').then(function (d) {
        var lists = d.lists || [];
        var cur = PH.store.get('prodList', null);
        var list = lists.filter(function (l) { return l.id === cur; })[0] || lists[0];
        if (!list) return PH.toast('Create a checklist first in Productivity');
        return PH.prompt('Add task to “' + list.name + '”', '', 'Add').then(function (v) {
          if (!v || !v.trim()) return;
          return PH.api('checklists/' + list.id + '/tasks', { method: 'POST', json: { text: v.trim() } }).then(function () { PH.toast('Task added on the S4'); PH.invalidate('overview'); if (PH.parseHash().name === 'productivity') PH.route(); });
        });
      }).catch(function (e) { PH.toast(e.message); });
    }
  };

  /* ---------- pairing ---------- */
  PH.renderPairing = function (msg) {
    PH.pairing = true; PH.shellReady = false;
    var root = PH.$('#root');
    root.innerHTML = '<div class="pair"><div class="logo">' + icon('logo') + '</div><h1>Pocket Hub</h1>' +
      '<p>Open <b>Pocket Hub</b> on your S4, tap <b>Start</b>, then scan the QR code or enter the 6-digit code.</p>' +
      '<form class="code-in" data-form autocomplete="off">' + [0, 1, 2, 3, 4, 5].map(function (i) { return '<input inputmode="numeric" pattern="[0-9]*"' + (i === 0 ? ' autocomplete="one-time-code"' : '') + ' aria-label="Digit ' + (i + 1) + '" data-d="' + i + '">'; }).join('') + '</form>' +
      '<button class="btn" data-pair style="min-width:220px">Pair this browser</button>' +
      '<p class="faint" data-msg style="min-height:22px;margin-top:14px;font-size:14px">' + esc(msg || '') + '</p>' +
      '<div class="tagline">Your personal space, beyond the screen.</div></div>';
    var ins = PH.$$('[data-d]', root);
    ins.forEach(function (inp, i) {
      inp.addEventListener('input', function () {
        var v = inp.value.replace(/\D/g, '');
        if (v.length > 1) { v.split('').slice(0, 6 - i).forEach(function (c, j) { ins[i + j].value = c; }); (ins[Math.min(5, i + v.length)]).focus(); }
        else { inp.value = v; if (v && i < 5) ins[i + 1].focus(); }
        if (code().length === 6) submit();
      });
      inp.addEventListener('keydown', function (e) { if (e.key === 'Backspace' && !inp.value && i > 0) { ins[i - 1].focus(); ins[i - 1].value = ''; } });
      inp.addEventListener('paste', function (e) {
        var t = (e.clipboardData || window.clipboardData).getData('text').replace(/\D/g, '').slice(0, 6);
        if (t) { e.preventDefault(); t.split('').forEach(function (c, j) { if (ins[j]) ins[j].value = c; }); if (t.length === 6) submit(); }
      });
    });
    function code() { return ins.map(function (x) { return x.value; }).join(''); }
    PH.$('[data-form]', root).onsubmit = function (e) { e.preventDefault(); submit(); };
    PH.$('[data-pair]', root).onclick = submit;
    var busy = false;
    function submit(secret) {
      if (busy) return;
      var c = typeof secret === 'string' ? secret : code();
      if (!c || (typeof secret !== 'string' && c.length !== 6)) { setMsg('Enter all six digits.'); return; }
      busy = true; setMsg('Pairing…');
      pair(c).then(function () { busy = false; }, function (e) { busy = false; setMsg(e.offline ? 'Your S4 is not reachable. Is Pocket Hub open on the S4?' : e.message); ins.forEach(function (x) { x.value = ''; }); ins[0].focus(); });
    }
    function setMsg(t) { PH.$('[data-msg]', root).textContent = t; }
    var m = location.hash.match(/pair=([A-Za-z0-9_-]+)/);
    if (m) { history.replaceState(null, '', location.pathname + '#/overview'); submit(m[1]); }
    else setTimeout(function () { ins[0].focus(); }, 200);
  };

  function deviceName() {
    var ua = navigator.userAgent;
    var dev = /iPhone/.test(ua) ? 'iPhone' : /iPad/.test(ua) ? 'iPad' : /Android/.test(ua) ? 'Android' : /Mac/.test(ua) ? 'Mac' : /Windows/.test(ua) ? 'Windows PC' : /Linux/.test(ua) ? 'Linux PC' : 'Browser';
    var br = /Edg\//.test(ua) ? 'Edge' : /CriOS|Chrome\//.test(ua) ? 'Chrome' : /FxiOS|Firefox\//.test(ua) ? 'Firefox' : /Safari\//.test(ua) ? 'Safari' : '';
    return dev + (br ? ' · ' + br : '') + (navigator.standalone || matchMedia('(display-mode: standalone)').matches ? ' (Home Screen)' : '');
  }

  function pair(secret) {
    return PH.api('pair', { method: 'POST', json: { code: secret, name: deviceName() } }).then(function (r) {
      PH.store.set('token', r.token);
      PH.pairing = false;
      PH.toast('Paired with your S4');
      if (!/^#\//.test(location.hash) || /pair=/.test(location.hash)) location.hash = '#/overview';
      startApp();
    });
  }

  /* ---------- offline screen (never shows pairing just because the S4 is unreachable) ---------- */
  function offlineScreen() {
    PH.shellReady = false;
    var root = PH.$('#root');
    root.innerHTML = '<div class="pair"><div class="logo">' + icon('logo') + '</div><h1>Pocket Hub</h1>' +
      '<p>Your S4 is not reachable right now. On the S4, open <b>Pocket Hub</b> (it starts by itself, and closes when you leave that screen or this page goes quiet for a few minutes), and make sure this device is on the same Wi-Fi.</p>' +
      '<button class="btn" data-retry style="min-width:200px">' + icon('refresh') + 'Try again</button>' +
      '<p class="faint" style="margin-top:14px;font-size:13px">Retrying automatically. Your pairing is kept.</p>' +
      '<div class="tagline">Your personal space, beyond the screen.</div></div>';
    PH.$('[data-retry]', root).onclick = boot;
    clearTimeout(PH._offT); PH._offT = setTimeout(boot, 6000);
  }

  function startApp() {
    clearTimeout(PH._offT);
    shell();
    PH.route();
  }

  function boot() {
    fetch('/api/v1/health', { cache: 'no-store', credentials: 'same-origin' }).then(function (r) { return r.json(); }).then(function (h) {
      PH.setConn('online');
      PH.health = h;
      var hasPairHash = /pair=/.test(location.hash);
      if (hasPairHash) return PH.renderPairing();
      if (h.authenticated || PH.token()) { PH.pairing = false; startApp(); }
      else PH.renderPairing();
    }).catch(function () {
      PH.conn.state = 'offline';
      if (PH.token() && !/pair=/.test(location.hash)) offlineScreen();
      else if (/pair=/.test(location.hash)) offlineScreen();
      else offlineScreen();
    });
  }

  /* ---------- settings ---------- */
  PH.routes.settings = function (ctx, el) {
    var standalone = navigator.standalone || matchMedia('(display-mode: standalone)').matches;
    var ios = /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
    el.innerHTML = '<h1 class="h-display">Settings</h1>' +
      '<section class="mt2"><div class="eyebrow">Your S4</div><div class="glass pad" data-dev>' + PH.skeleton(1, 120) + '</div></section>' +
      '<section class="mt2"><div class="eyebrow">This browser</div><div class="glass pad">' +
      '<label class="li-row" style="cursor:default"><span style="flex:1"><b>Your name</b><br><span class="faint" style="font-size:13px">Used only for the greeting, stored in this browser.</span></span>' +
      '<input class="field" data-name style="max-width:180px" placeholder="Optional"></label>' +
      '<button class="li-row" data-prog style="width:100%;text-align:left"><span style="flex:1"><b>Show reading progress</b><br><span class="faint" style="font-size:13px">Percentages and bars in your library.</span></span><span class="chip ' + (PH.showProgress() ? 'on' : '') + '" data-progv>' + (PH.showProgress() ? 'On' : 'Off') + '</span></button>' +
      '<div class="li-row"><span style="flex:1"><b>Session</b><br><span class="faint" style="font-size:13px" data-sess>Paired</span></span><button class="btn ghost sm danger" data-unpair>Unpair</button></div>' +
      '</div></section>' +
      '<section class="mt2"><div class="eyebrow">Add to Home Screen</div><div class="glass pad" style="padding:18px 20px">' +
      (standalone ? '<p style="margin:0"><b>Installed.</b> You are using Pocket Hub from your Home Screen.</p>' :
        ios ? '<ol style="margin:0;padding-left:20px;line-height:1.7"><li>In Safari, tap the <b>Share</b> button.</li><li>Choose <b>Add to Home Screen</b>.</li><li>Open Pocket Hub from the new icon and pair once more with a fresh code (the Home Screen app keeps its own sign-in).</li></ol>' :
          '<ol style="margin:0;padding-left:20px;line-height:1.7"><li>Open the browser menu.</li><li>Choose <b>Install app</b> or <b>Add to Home screen</b>.</li><li>Pair once more if asked.</li></ol>') +
      '<p class="faint" style="font-size:13px;margin:12px 0 0">The app opens your S4 at its current Wi-Fi address. If your router gives the S4 a new address, open the new link from the S4 again. Reserving a fixed address for the S4 in your router avoids this.</p></div></section>' +
      '<section class="mt2"><div class="eyebrow">Privacy &amp; security</div><div class="glass pad" style="padding:18px 20px;font-size:14px;line-height:1.6">' +
      '<p style="margin:0">Pocket Hub runs only while you start it on the S4, only on your local Wi-Fi, and stops after 30 minutes without use. Nothing is sent to the internet. Your KOReader library, positions and highlights are read, never changed. Photos you use in Share Studio stay in this browser.</p></div></section>' +
      '<section class="mt2"><div class="eyebrow">About</div><div class="glass pad" style="padding:18px 20px;font-size:14px;line-height:1.6" data-about></div></section>';
    var nm = PH.$('[data-name]', el); nm.value = PH.store.get('name', '');
    nm.addEventListener('input', PH.debounce(function () { PH.store.set('name', nm.value.trim()); }, 300));
    PH.$('[data-prog]', el).onclick = function () {
      var v = !PH.showProgress(); PH.store.set('showProgress', v);
      var c = PH.$('[data-progv]', el); c.textContent = v ? 'On' : 'Off'; c.classList.toggle('on', v);
    };
    PH.$('[data-unpair]', el).onclick = function () {
      PH.confirm('Unpair this browser?', 'You will need a new code from the S4 to connect again.', 'Unpair', true).then(function (ok) {
        if (!ok) return;
        PH.api('session', { method: 'DELETE' }).catch(function () {}).then(function () { PH.store.del('token'); PH.cache = {}; location.hash = ''; PH.renderPairing('Unpaired.'); });
      });
    };
    PH.api('session').then(function (s) {
      var x = s.session || {}; var e = PH.$('[data-sess]', el);
      if (e) e.textContent = (x.name || 'This browser') + (x.created ? ' · paired ' + PH.date(x.created) : '') + (PH.health && PH.health.sessionDays ? ' · stays signed in while used within ' + PH.health.sessionDays + ' days' : '');
    }).catch(function () {});
    PH.api('device').then(function (d) {
      PH.conn.device = d; updateConn();
      var rows = [
        ['Device', d.name + (d.model ? ' (' + d.model + ')' : '')],
        ['Battery', d.battery != null ? d.battery + '%' + (d.charging ? ', charging' : '') : 'Not reported'],
        ['Storage', d.storageFree != null ? PH.size(d.storageFree) + ' free of ' + PH.size(d.storageTotal) : 'Not reported'],
        ['Address', d.address || location.host],
        ['Pocket OS', d.app || '–'],
        ['Android', d.android || '–'],
        ['Hub running since', d.serverStartedAt ? PH.ago(d.serverStartedAt) : '–']
      ];
      PH.$('[data-dev]', el).innerHTML = rows.map(function (r) { return '<div class="li-row" style="cursor:default"><span class="muted" style="flex:1">' + esc(r[0]) + '</span><b style="text-align:right">' + esc(r[1]) + '</b></div>'; }).join('');
      PH.$('[data-about]', el).innerHTML = '<p style="margin:0"><b>Pocket Hub</b> · companion to Pocket OS ' + esc(d.app || '') + ' on the XTEINK S4. Pocket OS is based on inkOS and is free software under the GPL-3.0.</p>' +
        '<p class="faint" style="margin:10px 0 0">Typefaces Inter, Newsreader, Cormorant Garamond, DM Sans and Caveat are used under the SIL Open Font License. <a href="/fonts/LICENSES.txt" target="_blank" rel="noopener" style="text-decoration:underline">Font licences</a></p>';
    }).catch(function (e) { PH.$('[data-dev]', el).innerHTML = PH.errorBox(e); });
  };

  /* ---------- service worker (secure contexts only) ---------- */
  if ('serviceWorker' in navigator && window.isSecureContext && location.protocol === 'https:') {
    navigator.serviceWorker.register('/sw.js').catch(function () {});
  }

  boot();
})();
