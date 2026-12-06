/* Pocket Hub — Overview, Reading, Book, Highlights, Growth */
'use strict';
(function () {
  var esc = PH.esc, icon = PH.icon;

  var STATUS = { reading: 'Reading', finished: 'Finished', on_hold: 'On hold', not_started: 'Not started', unknown: 'Status unknown' };
  PH.STATUS = STATUS;

  function greeting() {
    var h = new Date().getHours();
    var g = h < 5 ? 'Good night' : h < 12 ? 'Good morning' : h < 18 ? 'Good afternoon' : 'Good evening';
    var n = PH.store.get('name', '');
    return g + (n ? ',<br><span class="soft">' + esc(n) + '</span>' : '');
  }

  function sceneUrl(kind, w, theme) {
    return '/api/v1/gamification/scene.png?kind=' + kind + '&w=' + (w || 720) + '&bg=transparent' + (theme ? '&theme=' + theme : '') + '&v=' + (PH.sceneV || 0);
  }
  PH.sceneUrl = sceneUrl;

  function skeleton(n, h) { var s = ''; for (var i = 0; i < n; i++) s += '<div class="skel" style="height:' + (h || 90) + 'px;margin-bottom:12px"></div>'; return s; }
  PH.skeleton = skeleton;

  PH.errorBox = function (e, retry) {
    return '<div class="empty glass"><div class="art">' + icon(e && e.offline ? 'cloudoff' : 'sparkle') + '</div><b>' + (e && e.offline ? 'S4 not reachable' : 'Something went wrong') + '</b>' +
      esc(e && e.message || '') + (retry ? '<div class="mt"><button class="btn ghost sm" data-retry>' + icon('refresh') + 'Try again</button></div>' : '') + '</div>';
  };

  function feedIcon(k) { return { reading: 'book', highlight: 'quote', note: 'note', focus: 'timer', milestone: 'leaf', file: 'file', task: 'checks' }[k] || 'sparkle'; }
  function feedText(a) {
    switch (a.kind) {
      case 'reading': return ['Read <b>' + esc(a.title) + '</b>', a.detail];
      case 'highlight': return ['Highlighted in ' + esc(a.title), a.detail ? '“' + a.detail + '”' : ''];
      case 'note': return ['Edited note', a.title];
      case 'focus': return ['Completed ' + esc(a.title), a.detail];
      case 'milestone': return ['Milestone unlocked', a.title + (a.detail ? ' · ' + a.detail : '')];
      case 'file': return ['Added to ' + esc(a.detail || 'S4'), a.title];
      default: return [esc(a.title), a.detail];
    }
  }
  PH.feedRow = function (a) {
    var t = feedText(a);
    return '<div class="li-row"><div class="ic">' + icon(feedIcon(a.kind)) + '</div><div class="tx"><b>' + t[0] + '</b><span>' + esc(t[1] || '') + '</span></div><div class="when">' + PH.ago(a.at) + '</div></div>';
  };

  PH.quoteCard = function (h, opts) {
    opts = opts || {};
    var fav = PH.meta && PH.meta.highlights[h.id] && PH.meta.highlights[h.id].fav;
    return '<article class="glass quote-card tap" data-hl="' + esc(h.id) + '">' +
      (h.kind === 'bookmark' && !h.text ? '<div class="q faint">Bookmark' + (h.page ? ' · page ' + h.page : '') + '</div>' :
        '<div class="q' + (opts.clamp ? ' clamp' : '') + '">' + esc(h.text) + '</div>') +
      (h.note ? '<div class="note">' + esc(h.note) + '</div>' : '') +
      '<div class="src">' + (opts.cover !== false ? '<div class="mini">' + PH.cover({ id: h.bookId, title: h.title || '', author: h.author }) + '</div>' : '') +
      '<div style="min-width:0;flex:1"><b>' + esc(h.title || '') + '</b><div style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis">' + esc(h.author || '') +
      (h.page ? ' · p. ' + h.page : '') + (h.datetime ? ' · ' + PH.date(PH.koDate(h.datetime)) : '') + '</div></div>' +
      (fav ? '<span style="color:#b8860b">' + icon('star', ' style="width:18px;height:18px;fill:currentColor"') + '</span>' : '') + '</div></article>';
  };

  /* ================= OVERVIEW ================= */
  PH.routes.overview = function (ctx, el) {
    var d = new Date();
    el.innerHTML = '<div class="eyebrow">' + esc(d.toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'long' })) + '</div>' +
      '<h1 class="h-display">' + greeting() + '</h1><div data-body>' + skeleton(1, 104) + skeleton(1, 150) + skeleton(1, 240) + '</div>';
    var body = PH.$('[data-body]', el);
    Promise.all([PH.api('overview'), PH.loadMeta()]).then(function (r) {
      var o = r[0]; PH.cache.overview = { at: Date.now(), data: o };
      var rt = o.readingToday || {}, ft = o.focusToday || {};
      var h = '';
      h += '<div class="widgets mt">' +
        widget('Reading today', 'book', rt.seconds != null ? PH.hm(rt.seconds) : '–', 'yellow') +
        widget('Focus today', 'timer', ft.minutes != null ? PH.hm(ft.minutes * 60) : '–') +
        widget('Pages read', 'bars', rt.pages != null ? rt.pages : '–') +
        widget('Focus sessions', 'checks', ft.sessions != null ? ft.sessions : '–') + '</div>';

      h += '<div class="two">';
      // left column
      h += '<div>';
      if (o['continue']) {
        var b = o['continue'];
        var p = PH.pct(b.percent);
        h += '<div class="h-section"><h2>Continue reading</h2><a href="#/reading">Library</a></div>' +
          '<a class="glass continue tap" href="#/book/' + esc(b.id) + '">' + PH.cover(b) + '<div style="min-width:0">' +
          '<span class="status ' + esc(b.status) + '">' + esc(STATUS[b.status] || '') + '</span>' +
          '<div class="t">' + esc(b.title) + '</div><div class="muted" style="font-size:14px">' + esc(b.author || '') + '</div>' +
          (p != null && PH.showProgress() ? '<div class="bar mt"><i style="width:' + p + '%"></i></div><div class="row faint" style="font-size:12px;font-weight:650;margin-top:6px"><span>' + p + '%' + (b.currentPage && b.pages ? ' · page ' + b.currentPage + ' of ' + b.pages : '') + '</span><span class="spacer"></span><span>' + PH.ago(b.lastRead) + '</span></div>'
            : '<div class="faint mt" style="font-size:12px;font-weight:650">Last read ' + PH.ago(b.lastRead) + '</div>') +
          '</div></a>';
      }
      // growth
      var g = o.growth || {}, gr = g.reading, gf = g.focus;
      if (gr || gf) {
        var main = gr || gf;
        h += '<div class="h-section"><h2>My growth</h2><a href="#/growth">Details</a></div>' +
          '<a class="glass growth tap" href="#/growth" style="display:block"><div class="scene"><img alt="' + esc(main.world) + '" src="' + sceneUrl(main.kind, 720) + '" data-hide-on-error></div>' +
          '<div class="body"><div class="eyebrow">' + esc(main.world) + '</div><div class="stage">' + esc(main.stageName) + '</div>' +
          (main.nextStageName ? '<div class="bar y mt"><i style="width:' + Math.round(main.stageProgress * 100) + '%"></i></div><div class="faint" style="font-size:13px;margin-top:6px">' + main.pointsToNext + ' growth points to ' + esc(main.nextStageName.toLowerCase()) + '</div>' : '<div class="faint">Fully grown</div>') +
          '<div class="split"><div><div class="k">Reading</div><div class="v">' + (gr ? gr.points + ' pts' : '–') + '</div></div><div><div class="k">Focus</div><div class="v">' + (gf ? gf.points + ' pts' : '–') + '</div></div></div></div></a>';
      }
      h += '</div><div>';
      // quick actions
      h += '<div class="h-section"><h2>Quick actions</h2></div><div class="quick">' +
        qa('Note', 'note', 'note') + qa('Task', 'checks', 'task') + qa('Focus', 'timer', 'focus') + qa('Upload', 'upload', 'upload') + qa('Story', 'sparkle', 'story', true) + '</div>';
      // highlights
      h += '<div class="h-section"><h2>Recent highlights</h2><a href="#/highlights">View all</a></div>';
      if (o.highlights && o.highlights.length) {
        h += '<div class="hscroll">' + o.highlights.map(function (x) { return PH.quoteCard(x, { clamp: true }); }).join('') + '</div>';
      } else h += '<div class="glass empty"><div class="art">' + icon('quote') + '</div><b>No highlights yet</b>Highlights you make in KOReader on the S4 appear here.</div>';
      // activity
      h += '<div class="h-section"><h2>Recent activity</h2></div>';
      h += (o.activity && o.activity.length) ? '<div class="glass list feed">' + o.activity.map(PH.feedRow).join('') + '</div>'
        : '<div class="glass empty">Nothing yet. Read, focus or write a note on the S4.</div>';
      h += '</div></div>';
      body.innerHTML = h;
      PH.$$('[data-hl]', body).forEach(function (n) { n.onclick = function () { PH.openHighlight(n.getAttribute('data-hl'), o.highlights); }; });
      PH.$$('[data-qa]', body).forEach(function (n) { n.onclick = function () { PH.quick(n.getAttribute('data-qa')); }; });
    }).catch(function (e) { body.innerHTML = PH.errorBox(e, true); var r = PH.$('[data-retry]', body); if (r) r.onclick = PH.route; });

    function widget(lbl, ic, val, cls) { return '<div class="glass widget ' + (cls || '') + '"><div class="lbl">' + lbl + icon(ic) + '</div><div class="val num">' + val + '</div></div>'; }
    function qa(lbl, ic, act, primary) { return '<button class="qa' + (primary ? ' primary' : '') + '" data-qa="' + act + '"><span class="c">' + icon(ic) + '</span>' + lbl + '</button>'; }
  };

  PH.showProgress = function () { return PH.store.get('showProgress', true); };

  /* ================= READING (library) ================= */
  var lib = { filter: 'all', sort: PH.store.get('libSort', 'recent'), view: PH.store.get('libView', 'grid'), q: '' };

  PH.routes.reading = function (ctx, el) {
    el.innerHTML = '<div class="row"><h1 class="h-display" style="flex:1">Library</h1><button class="icon-btn" data-refresh aria-label="Refresh">' + icon('refresh') + '</button></div>' +
      '<div data-stats></div>' +
      '<div class="glass search mt">' + icon('search') + '<input data-q placeholder="Search title or author" value="' + esc(lib.q) + '" enterkeyhint="search"></div>' +
      '<div class="chips mt" data-filters></div>' +
      '<div class="row mt" style="font-size:14px"><button class="btn ghost sm" data-sort>' + icon('list') + '<span data-sortlbl></span></button><span class="spacer"></span>' +
      '<button class="btn ghost sm" data-prog>' + icon('bars') + (PH.showProgress() ? 'Progress on' : 'Progress off') + '</button>' +
      '<button class="icon-btn" data-view aria-label="Switch view">' + icon(lib.view === 'grid' ? 'list' : 'grid') + '</button></div>' +
      '<div data-list class="mt2">' + skeleton(2, 220) + '</div><div class="faint center mt2" style="font-size:12px" data-sync></div>';
    var list = PH.$('[data-list]', el);
    var books = [];
    var SORTS = { recent: 'Recently read', added: 'Recently added', title: 'Title', author: 'Author', progress: 'Reading progress' };

    function load(refresh) {
      return PH.api('library' + (refresh ? '?refresh=1' : '')).then(function (d) {
        books = d.books; PH.cache.library = { at: Date.now(), data: d };
        PH.$('[data-sync]', el).textContent = (d.lastSync ? 'Last synced from the S4 ' + PH.ago(d.lastSync) : '') + (d.koreader ? '' : ' · KOReader folder not found on the S4');
        draw();
      }).catch(function (e) { list.innerHTML = PH.errorBox(e, true); var r = PH.$('[data-retry]', list); if (r) r.onclick = function () { load(); }; });
    }
    function draw() {
      var counts = { all: books.length, reading: 0, finished: 0, not_started: 0 };
      books.forEach(function (b) { if (counts[b.status] != null) counts[b.status]++; });
      PH.$('[data-filters]', el).innerHTML = [['all', 'All'], ['reading', 'Currently reading'], ['finished', 'Finished'], ['not_started', 'Not started']].map(function (f) {
        return '<button class="chip' + (lib.filter === f[0] ? ' on' : '') + '" data-f="' + f[0] + '">' + f[1] + ' <span class="n">' + counts[f[0]] + '</span></button>';
      }).join('');
      PH.$$('[data-f]', el).forEach(function (c) { c.onclick = function () { lib.filter = c.getAttribute('data-f'); draw(); }; });
      PH.$('[data-sortlbl]', el).textContent = SORTS[lib.sort];
      var q = lib.q.trim().toLowerCase();
      var arr = books.filter(function (b) {
        return (lib.filter === 'all' || b.status === lib.filter) && (!q || (b.title + ' ' + (b.author || '')).toLowerCase().indexOf(q) >= 0);
      });
      var by = {
        recent: function (a, b) { return (b.lastRead || 0) - (a.lastRead || 0) || a.title.localeCompare(b.title); },
        added: function (a, b) { return (b.added || 0) - (a.added || 0); },
        title: function (a, b) { return a.title.localeCompare(b.title); },
        author: function (a, b) { return (a.author || '~').localeCompare(b.author || '~') || a.title.localeCompare(b.title); },
        progress: function (a, b) { return (b.percent == null ? -1 : b.percent) - (a.percent == null ? -1 : a.percent); }
      };
      arr.sort(by[lib.sort]);
      var prog = PH.showProgress();
      if (!arr.length) { list.innerHTML = '<div class="glass empty"><div class="art">' + icon('book') + '</div><b>' + (books.length ? 'No matching books' : 'No books found') + '</b>' + (books.length ? 'Try another filter or search.' : 'Books on the S4 and in KOReader history appear here.') + '</div>'; return; }
      if (lib.view === 'grid') {
        list.innerHTML = '<div class="lib-grid">' + arr.map(function (b) {
          var p = PH.pct(b.percent);
          return '<a class="lib-item tap" href="#/book/' + esc(b.id) + '"><div style="position:relative">' + (b.status === 'finished' ? '<span class="badge fin">Finished</span>' : !b.onDevice ? '<span class="badge">Not on S4</span>' : '') + PH.cover(b) + '</div>' +
            '<div class="meta"><div class="tt">' + esc(b.title) + '</div><div class="au">' + esc(b.author || '') + '</div>' +
            (prog && p != null && b.status !== 'finished' ? '<div class="bar"><i style="width:' + p + '%"></i></div><div class="pct">' + p + '%</div>' : '') + '</div></a>';
        }).join('') + '</div>';
      } else {
        list.innerHTML = '<div class="glass list lib-list">' + arr.map(function (b) {
          var p = PH.pct(b.percent);
          return '<a class="li tap" href="#/book/' + esc(b.id) + '">' + PH.cover(b) + '<div style="min-width:0"><div style="font-weight:650;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">' + esc(b.title) + '</div>' +
            '<div class="muted" style="font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">' + esc(b.author || '') + '</div>' +
            '<div class="faint" style="font-size:12px;margin-top:3px">' + esc(STATUS[b.status]) + (b.lastRead ? ' · ' + PH.ago(b.lastRead) : '') + ' · ' + esc(b.format.toUpperCase()) + '</div>' +
            (prog && p != null ? '<div class="bar" style="margin-top:7px;height:4px"><i style="width:' + p + '%"></i></div>' : '') + '</div>' +
            '<div class="faint num" style="font-size:13px;font-weight:700">' + (prog && p != null ? p + '%' : '') + '</div></a>';
        }).join('') + '</div>';
      }
    }
    PH.$('[data-q]', el).oninput = PH.debounce(function (e) { lib.q = e.target.value; draw(); }, 120);
    PH.$('[data-view]', el).onclick = function () { lib.view = lib.view === 'grid' ? 'list' : 'grid'; PH.store.set('libView', lib.view); PH.route(); };
    PH.$('[data-prog]', el).onclick = function () { PH.store.set('showProgress', !PH.showProgress()); PH.route(); };
    PH.$('[data-refresh]', el).onclick = function () { PH.toast('Syncing library from the S4…'); load(true).then(function () { PH.toast('Library up to date'); }); };
    PH.$('[data-sort]', el).onclick = function () {
      var s = PH.sheet('<h3>Sort by</h3>' + Object.keys(SORTS).map(function (k) { return '<button class="menu-item" data-s="' + k + '">' + SORTS[k] + (lib.sort === k ? '<span class="spacer"></span>' + icon('check') : '') + '</button>'; }).join(''));
      PH.$$('[data-s]', s.el).forEach(function (b) { b.onclick = function () { lib.sort = b.getAttribute('data-s'); PH.store.set('libSort', lib.sort); s.close(); draw(); }; });
    };
    // reading stats strip
    PH.load('reading', 'reading', 60000).then(function (r) {
      if (!r.days) return;
      var max = Math.max.apply(null, r.days.map(function (d) { return d.seconds; }).concat([1]));
      PH.$('[data-stats]', el).innerHTML = '<div class="glass pad"><div class="row"><div><div class="eyebrow">Reading stats</div><div style="font-size:22px;font-weight:800;letter-spacing:-.03em" class="num">' + PH.hmText(r.totalSeconds) + ' <span class="faint" style="font-size:14px;font-weight:600">all time</span></div></div><span class="spacer"></span>' +
        '<div style="text-align:right"><div class="eyebrow">Streak</div><div style="font-size:22px;font-weight:800" class="num">' + (r.currentStreak || 0) + '<span class="faint" style="font-size:14px"> days</span></div></div></div>' +
        '<div style="display:flex;align-items:flex-end;gap:4px;height:46px;margin-top:14px">' + r.days.map(function (d) {
          var h = d.seconds ? Math.max(8, Math.round(d.seconds / max * 100)) : 4;
          return '<div title="' + esc(d.date) + '" style="flex:1;height:' + h + '%;border-radius:4px;background:' + (d.seconds ? '#0d0d0f' : 'rgba(13,13,15,.1)') + '"></div>';
        }).join('') + '</div><div class="row faint" style="font-size:11px;font-weight:650;margin-top:6px"><span>14 days ago</span><span class="spacer"></span><span>Today</span></div></div>';
    }).catch(function () {});
    load(false);
  };

  /* ================= BOOK DETAIL ================= */
  PH.routes.book = function (ctx, el) {
    var id = ctx.parts[1];
    el.innerHTML = '<div class="row"><a class="icon-btn" href="#/reading" aria-label="Back">' + icon('back') + '</a></div><div data-body>' + skeleton(1, 360) + '</div>';
    var body = PH.$('[data-body]', el);
    Promise.all([PH.api('library/' + encodeURIComponent(id)), PH.loadMeta()]).then(function (r) {
      var b = r[0]; var tab = 'highlights';
      var p = PH.pct(b.percent);
      var hls = b.annotations.filter(function (a) { return a.kind === 'highlight'; });
      var bms = b.annotations.filter(function (a) { return a.kind === 'bookmark'; });
      body.innerHTML = '<section class="hero"><div class="bgimg" style="background-image:url(\'/api/v1/library/' + esc(b.id) + '/cover\')"></div><div class="in">' + PH.cover(b) +
        '<h1>' + esc(b.title) + '</h1><div class="muted">' + esc(b.author || 'Unknown author') + '</div>' +
        '<div class="row mt" style="justify-content:center"><span class="status ' + esc(b.status) + '">' + esc(STATUS[b.status]) + '</span>' + (b.onDevice ? '' : '<span class="status">Not on the S4</span>') + '</div>' +
        (PH.showProgress() && p != null ? '<div style="width:70%;max-width:320px" class="mt"><div class="bar"><i style="width:' + p + '%"></i></div><div class="faint num" style="font-size:12px;font-weight:650;margin-top:6px">' + p + '%' + (b.currentPage && b.pages ? ' · page ' + b.currentPage + ' of ' + b.pages : '') + '</div></div>' : '') +
        '<div class="row mt2" style="justify-content:center;flex-wrap:wrap"><button class="btn y" data-share>' + icon('sparkle') + 'Share book</button>' +
        (b.file ? '<a class="btn ghost" href="/api/v1/files/download?dir=' + encodeURIComponent(b.file.dir) + '&path=' + encodeURIComponent(b.file.path) + '">' + icon('download') + 'Download</a>' : '') + '</div></div></section>' +
        '<div class="stats">' + stat('Last read', b.lastRead ? PH.ago(b.lastRead) : '–') + stat('Time read', b.readSeconds != null ? PH.hmText(b.readSeconds) : '–') + stat('Pages read', b.pagesRead != null ? b.pagesRead : '–') +
        stat('Highlights', hls.length) + stat('Bookmarks', bms.length) + stat('Format', esc(b.format.toUpperCase()) + (b.size ? ' · ' + PH.size(b.size) : '')) + '</div>' +
        '<div class="seg mt2" data-tabs><button data-t="highlights">Highlights · ' + hls.length + '</button><button data-t="bookmarks">Bookmarks · ' + bms.length + '</button></div><div data-ann class="mt"></div>' +
        (!b.sidecar && b.status !== 'not_started' ? '<p class="faint center" style="font-size:13px">KOReader has no notes file for this book on the S4, so progress and highlights are unavailable.</p>' : '');
      function drawTab() {
        PH.$$('[data-t]', body).forEach(function (t) { t.classList.toggle('on', t.getAttribute('data-t') === tab); });
        var arr = (tab === 'highlights' ? hls : bms).map(function (a) { a.title = b.title; a.author = b.author; return a; });
        PH.$('[data-ann]', body).innerHTML = arr.length ? '<div style="display:grid;gap:12px">' + arr.map(function (a) { return PH.quoteCard(a, { cover: false }); }).join('') + '</div>'
          : '<div class="glass empty">' + (tab === 'highlights' ? 'No highlights in this book yet.' : 'No bookmarks in this book yet.') + '</div>';
        PH.$$('[data-hl]', body).forEach(function (n) { n.onclick = function () { PH.openHighlight(n.getAttribute('data-hl'), arr); }; });
      }
      PH.$$('[data-t]', body).forEach(function (t) { t.onclick = function () { tab = t.getAttribute('data-t'); drawTab(); }; });
      PH.$('[data-share]', body).onclick = function () { PH.go('studio?book=' + b.id); };
      drawTab();
    }).catch(function (e) { body.innerHTML = PH.errorBox(e); });
    function stat(k, v) { return '<div><div class="k">' + k + '</div><div class="v num">' + v + '</div></div>'; }
  };

  /* ================= HIGHLIGHTS ================= */
  PH.meta = null;
  PH.loadMeta = function () {
    if (PH.meta) return Promise.resolve(PH.meta);
    return PH.api('hub-meta').then(function (m) { PH.meta = m; m.highlights = m.highlights || {}; m.collections = m.collections || []; return m; })
      .catch(function () { PH.meta = { highlights: {}, collections: [] }; return PH.meta; });
  };
  PH.saveMeta = function () {
    return PH.api('hub-meta', { method: 'POST', json: PH.meta }).then(function (m) { PH.meta = m; return m; })
      .catch(function (e) { PH.toast(e.message); });
  };
  function hmeta(id) { var m = PH.meta.highlights[id]; if (!m) { m = PH.meta.highlights[id] = { fav: false, tags: [] }; } return m; }

  var hl = { mode: 'all', q: '', col: null };
  PH.routes.highlights = function (ctx, el) {
    el.innerHTML = '<div class="row"><h1 class="h-display" style="flex:1">Highlights</h1><button class="icon-btn" data-refresh aria-label="Refresh">' + icon('refresh') + '</button></div>' +
      '<div class="faint" data-sub style="margin:-2px 2px 4px;font-size:14px"></div>' +
      '<div class="glass search mt">' + icon('search') + '<input data-q placeholder="Search passages, books, authors, notes" value="' + esc(hl.q) + '" enterkeyhint="search"></div>' +
      '<div class="chips mt" data-modes></div><div class="chips" data-cols style="margin-top:6px"></div><div data-list class="mt">' + skeleton(3, 140) + '</div>';
    var items = [], list = PH.$('[data-list]', el);
    var MODES = [['all', 'All'], ['recent', 'Recently added'], ['books', 'By book'], ['authors', 'By author'], ['notes', 'With notes'], ['bookmarks', 'Bookmarks'], ['fav', 'Favorites']];
    function load(refresh) {
      return Promise.all([PH.api('highlights' + (refresh ? '?refresh=1' : '')), PH.loadMeta()]).then(function (r) {
        items = r[0].items; PH.cache.highlights = { at: Date.now(), data: r[0] };
        var nh = items.filter(function (i) { return i.kind === 'highlight'; }).length;
        PH.$('[data-sub]', el).textContent = nh + ' passages from ' + unique(items.map(function (i) { return i.bookId; })).length + ' books' + (r[0].lastSync ? ' · synced ' + PH.ago(r[0].lastSync) : '');
        draw();
      }).catch(function (e) { list.innerHTML = PH.errorBox(e); });
    }
    function unique(a) { var s = {}; return a.filter(function (x) { return s[x] ? false : (s[x] = true); }); }
    function draw() {
      PH.$('[data-modes]', el).innerHTML = MODES.map(function (m) { return '<button class="chip' + (hl.mode === m[0] ? ' on' : '') + '" data-m="' + m[0] + '">' + m[1] + '</button>'; }).join('');
      PH.$$('[data-m]', el).forEach(function (c) { c.onclick = function () { hl.mode = c.getAttribute('data-m'); draw(); }; });
      var cols = PH.meta.collections;
      PH.$('[data-cols]', el).innerHTML = cols.map(function (c) { return '<button class="chip' + (hl.col === c.id ? ' on' : '') + '" data-c="' + esc(c.id) + '">' + icon('folder', ' style="width:15px;height:15px"') + esc(c.name) + ' <span class="n">' + c.items.length + '</span></button>'; }).join('') +
        '<button class="chip" data-newcol>' + icon('plus', ' style="width:15px;height:15px"') + 'Collection</button>';
      PH.$$('[data-c]', el).forEach(function (c) { c.onclick = function () { hl.col = hl.col === c.getAttribute('data-c') ? null : c.getAttribute('data-c'); draw(); }; });
      PH.$('[data-newcol]', el).onclick = function () { PH.newCollection().then(draw); };
      var q = hl.q.trim().toLowerCase();
      var arr = items.filter(function (i) {
        if (hl.mode === 'bookmarks') { if (i.kind !== 'bookmark') return false; } else if (i.kind !== 'highlight') return false;
        if (hl.mode === 'notes' && !i.note) return false;
        if (hl.mode === 'fav' && !(PH.meta.highlights[i.id] && PH.meta.highlights[i.id].fav)) return false;
        if (hl.col) { var c = cols.filter(function (x) { return x.id === hl.col; })[0]; if (!c || c.items.indexOf(i.id) < 0) return false; }
        if (q) { var tags = (PH.meta.highlights[i.id] || {}).tags || []; if ((i.text + ' ' + (i.note || '') + ' ' + i.title + ' ' + (i.author || '') + ' ' + tags.join(' ')).toLowerCase().indexOf(q) < 0) return false; }
        return true;
      });
      if (hl.mode === 'recent') arr.sort(function (a, b) { return (b.datetime || '').localeCompare(a.datetime || ''); });
      if (!arr.length) { list.innerHTML = '<div class="glass empty"><div class="art">' + icon('quote') + '</div><b>' + (items.length ? 'Nothing here' : 'No highlights yet') + '</b>' + (items.length ? 'Try another view or search.' : 'Highlight a passage in KOReader on the S4, then refresh.') + '</div>'; return; }
      var html = '';
      if (hl.mode === 'books' || hl.mode === 'authors') {
        var groups = {}, order = [];
        arr.forEach(function (i) { var k = hl.mode === 'books' ? i.bookId : (i.author || 'Unknown author'); if (!groups[k]) { groups[k] = []; order.push(k); } groups[k].push(i); });
        order.sort(function (a, b) { return (groups[a][0][hl.mode === 'books' ? 'title' : 'author'] || '').localeCompare(groups[b][0][hl.mode === 'books' ? 'title' : 'author'] || ''); });
        order.forEach(function (k) {
          var g = groups[k];
          html += '<div class="h-section"><h2 style="font-size:17px">' + esc(hl.mode === 'books' ? g[0].title : k) + '</h2><span class="faint" style="font-size:13px;font-weight:650">' + g.length + '</span></div>' +
            '<div style="display:grid;gap:12px">' + g.map(function (i) { return PH.quoteCard(i, { cover: hl.mode !== 'books' }); }).join('') + '</div>';
        });
      } else html = '<div style="display:grid;gap:12px">' + arr.map(function (i) { return PH.quoteCard(i); }).join('') + '</div>';
      list.innerHTML = html;
      PH.$$('[data-hl]', list).forEach(function (n) { n.onclick = function () { PH.openHighlight(n.getAttribute('data-hl'), items, draw); }; });
    }
    PH.$('[data-q]', el).oninput = PH.debounce(function (e) { hl.q = e.target.value; draw(); }, 150);
    PH.$('[data-refresh]', el).onclick = function () { PH.toast('Reading highlights from KOReader…'); load(true).then(function () { PH.toast('Highlights up to date'); }); };
    load(false);
  };

  PH.newCollection = function () {
    return PH.prompt('New collection', '', 'Create').then(function (name) {
      if (!name || !name.trim()) return;
      PH.meta.collections.push({ id: PH.uid(), name: name.trim().slice(0, 60), items: [], created: Date.now() });
      return PH.saveMeta();
    });
  };

  PH.openHighlight = function (id, pool, onChange) {
    var h = (pool || []).filter(function (x) { return x.id === id; })[0];
    if (!h) return;
    PH.loadMeta().then(function () {
      var m = hmeta(h.id);
      var s = PH.sheet('<div class="eyebrow">' + (h.kind === 'bookmark' ? 'Bookmark' : 'Highlight') + (h.chapter ? ' · ' + esc(h.chapter) : '') + '</div>' +
        '<div class="serif" style="font-size:22px;line-height:1.5;margin:12px 0 14px;white-space:pre-wrap">' + esc(h.text || '') + '</div>' +
        (h.note ? '<div class="note" style="font-size:15px;padding:12px 14px;border-radius:16px;background:rgba(237,185,83,.18);margin-bottom:14px;white-space:pre-wrap">' + esc(h.note) + '</div>' : '') +
        '<a class="row tap" href="#/book/' + esc(h.bookId) + '" data-close style="gap:12px"><div style="width:42px">' + PH.cover({ id: h.bookId, title: h.title || '', author: h.author }) + '</div><div style="flex:1;min-width:0"><b>' + esc(h.title || '') + '</b><div class="muted" style="font-size:14px">' + esc(h.author || '') + '</div>' +
        '<div class="faint" style="font-size:12px">' + [h.page ? 'Page ' + h.page : '', h.datetime ? PH.date(PH.koDate(h.datetime), { day: 'numeric', month: 'long', year: 'numeric' }) : ''].filter(Boolean).join(' · ') + '</div></div>' + icon('chev', ' style="width:18px;opacity:.4"') + '</a>' +
        '<div class="row wrap mt" data-tags></div>' +
        '<div class="mt2">' +
        (h.text ? '<button class="menu-item" data-a="story">' + icon('sparkle') + 'Create Instagram Story</button><button class="menu-item" data-a="copy">' + icon('copy') + 'Copy passage</button>' : '') +
        '<button class="menu-item" data-a="fav">' + icon('star') + '<span data-favlbl></span></button>' +
        '<button class="menu-item" data-a="tags">' + icon('tag') + 'Edit tags</button>' +
        '<button class="menu-item" data-a="col">' + icon('folder') + 'Add to collection</button></div>');
      function paint() {
        PH.$('[data-favlbl]', s.el).textContent = m.fav ? 'Remove from favorites' : 'Add to favorites';
        PH.$('[data-tags]', s.el).innerHTML = m.tags.map(function (t) { return '<span class="tag">#' + esc(t) + '</span>'; }).join('');
      }
      paint();
      PH.$$('[data-a]', s.el).forEach(function (b) {
        b.onclick = function () {
          var a = b.getAttribute('data-a');
          if (a === 'story') { s.close(); PH.go('studio?hl=' + h.id); }
          if (a === 'copy') PH.copy('“' + h.text + '”\n— ' + (h.title || '') + (h.author ? ', ' + h.author : ''));
          if (a === 'fav') { m.fav = !m.fav; paint(); PH.saveMeta().then(function () { if (onChange) onChange(); }); }
          if (a === 'tags') PH.prompt('Tags', m.tags.join(', '), 'Save', { hint: 'Separate tags with commas.' }).then(function (v) {
            if (v == null) return; m.tags = v.split(',').map(function (t) { return t.trim().replace(/^#/, ''); }).filter(Boolean).slice(0, 30); paint(); PH.saveMeta().then(function () { if (onChange) onChange(); });
          });
          if (a === 'col') {
            var cs = PH.sheet('<h3>Collections</h3>' + PH.meta.collections.map(function (c) { var on = c.items.indexOf(h.id) >= 0; return '<button class="menu-item" data-c="' + esc(c.id) + '">' + icon('folder') + esc(c.name) + '<span class="spacer"></span>' + (on ? icon('check') : '') + '</button>'; }).join('') +
              '<button class="menu-item" data-new>' + icon('plus') + 'New collection</button>');
            PH.$$('[data-c]', cs.el).forEach(function (cb) { cb.onclick = function () {
              var c = PH.meta.collections.filter(function (x) { return x.id === cb.getAttribute('data-c'); })[0];
              var i = c.items.indexOf(h.id); if (i >= 0) c.items.splice(i, 1); else c.items.push(h.id);
              PH.saveMeta().then(function () { PH.toast(i >= 0 ? 'Removed from ' + c.name : 'Added to ' + c.name); if (onChange) onChange(); }); cs.close();
            }; });
            PH.$('[data-new]', cs.el).onclick = function () { cs.close(); PH.newCollection().then(function () { var c = PH.meta.collections[PH.meta.collections.length - 1]; if (c) { c.items.push(h.id); PH.saveMeta().then(function () { if (onChange) onChange(); }); } }); };
          }
        };
      });
    });
  };

  /* ================= GROWTH ================= */
  PH.routes.growth = function (ctx, el) {
    el.innerHTML = '<div class="row"><a class="icon-btn" href="#/overview" aria-label="Back">' + icon('back') + '</a></div><h1 class="h-display">My growth</h1><p class="muted" style="margin:0 2px">Progress is earned on the S4. Pocket Hub shows it exactly as Pocket OS calculates it.</p><div data-body class="mt">' + skeleton(2, 260) + '</div>';
    var body = PH.$('[data-body]', el);
    Promise.all([PH.api('gamification'), PH.api('gamification/themes'), PH.api('gamification/milestones')]).then(function (r) {
      var g = r[0], themes = r[1].themes, ms = r[2];
      var h = '<div class="h-section"><h2>World theme</h2></div><div class="hscroll" style="grid-auto-columns:min(70%,260px)">' + themes.map(function (t) {
        return '<button class="glass growth tap" data-theme="' + esc(t.id) + '" style="text-align:left;' + (t.selected ? 'outline:3px solid #0d0d0f;outline-offset:-3px' : '') + '"><div class="scene"><img alt="" src="' + sceneUrl('reading', 480, t.id) + '" data-hide-on-error></div><div class="body" style="padding:12px 14px"><b>' + esc(t.label) + '</b><div class="faint" style="font-size:12px">' + esc(t.description) + '</div></div></button>';
      }).join('') + '</div>';
      h += '<div class="two">' + world(g.reading, 'Reading') + world(g.focus, 'Focus') + '</div>';
      h += '<div class="two">' + mlist('Reading milestones', ms.reading) + mlist('Focus milestones', ms.focus) + '</div>';
      body.innerHTML = h;
      PH.$$('[data-theme]', body).forEach(function (b) {
        b.onclick = function () {
          PH.api('gamification/theme', { method: 'POST', json: { id: b.getAttribute('data-theme') } }).then(function () { PH.sceneV = Date.now(); PH.toast('Theme changed on the S4'); PH.route(); }).catch(function (e) { PH.toast(e.message); });
        };
      });
    }).catch(function (e) { body.innerHTML = PH.errorBox(e); });
    function world(w, label) {
      if (!w) return '<div class="glass empty">' + label + ' growth appears after your first ' + label.toLowerCase() + ' session.</div>';
      var max = Math.max.apply(null, w.weekly.map(function (x) { return x.points; }).concat([1]));
      return '<div><div class="h-section"><h2>' + esc(w.world) + '</h2><span class="faint" style="font-size:13px;font-weight:650">' + w.points + ' pts</span></div>' +
        '<div class="glass growth"><div class="scene"><img alt="" src="' + sceneUrl(w.kind, 720) + '" data-hide-on-error></div><div class="body"><div class="stage">' + esc(w.stageName) + '</div>' +
        (w.nextStageName ? '<div class="bar y mt"><i style="width:' + Math.round(w.stageProgress * 100) + '%"></i></div><div class="faint" style="font-size:13px;margin-top:6px">' + w.pointsToNext + ' points to ' + esc(w.nextStageName.toLowerCase()) + '</div>' : '') +
        '<div class="split"><div><div class="k">Active days</div><div class="v">' + w.activeDays + '</div></div><div><div class="k">Last 7 days</div><div class="v">' + w.activeLast7 + '</div></div>' +
        '<div><div class="k">' + (w.kind === 'focus' ? 'Focus time' : 'Reading time') + '</div><div class="v">' + PH.hmText(w.totalMinutes * 60) + '</div></div><div><div class="k">Milestones</div><div class="v">' + w.milestonesUnlocked + ' / ' + w.milestonesTotal + '</div></div></div>' +
        '<div class="eyebrow mt2">Weekly growth</div><div style="display:flex;align-items:flex-end;gap:6px;height:44px;margin-top:8px">' + w.weekly.map(function (x) {
          return '<div style="flex:1;height:' + (x.points ? Math.max(10, Math.round(x.points / max * 100)) : 4) + '%;border-radius:5px;background:' + (x.points ? '#0d0d0f' : 'rgba(13,13,15,.1)') + '"></div>';
        }).join('') + '</div></div></div></div>';
    }
    function mlist(title, arr) {
      if (!arr || !arr.length) return '<div></div>';
      return '<div><div class="h-section"><h2>' + title + '</h2></div><div class="glass list">' + arr.map(function (m) {
        return '<div class="li-row"><div class="ic" style="' + (m.achievedOn ? 'background:var(--y)' : '') + '">' + icon(m.achievedOn ? 'star' : 'leaf') + '</div><div class="tx"><b' + (m.achievedOn ? '' : ' class="faint"') + '>' + esc(m.title) + '</b><span>' + (m.achievedOn ? 'Unlocked ' + PH.date(new Date(m.achievedOn).getTime()) : 'Not yet') + '</span></div></div>';
      }).join('') + '</div></div>';
    }
  };
})();
