/* Pocket Hub — Files: recent, browse, uploads, previews, safe rename, selective download. */
'use strict';
(function () {
  var esc = PH.esc, icon = PH.icon;
  var fs = { tab: 'recent', root: 'Books', path: '', q: '', select: false, picked: {} };
  var queue = PH.uploads = PH.uploads || [];
  var KIND_ICON = { book: 'book', image: 'image', audio: 'audio', video: 'video', archive: 'archive', document: 'doc', folder: 'folder', other: 'file' };

  function raw(e) { return '/api/v1/files/raw?dir=' + encodeURIComponent(e.root) + '&path=' + encodeURIComponent(e.path); }
  function dl(e) { return '/api/v1/files/download?dir=' + encodeURIComponent(e.root) + '&path=' + encodeURIComponent(e.path); }
  function rowHtml(e, sel) {
    var thumb = e.kind === 'image' ? '<img class="thumb" loading="lazy" alt="" src="' + raw(e) + '" data-hide-on-error>' : '<div class="ic">' + icon(KIND_ICON[e.kind] || 'file') + '</div>';
    return '<div class="li-row tap" data-e="' + esc(e.root + '/' + e.path) + '">' + (sel ? '<span class="sel' + (fs.picked[e.root + '/' + e.path] ? ' on' : '') + '">' + icon('check', ' stroke-width="3"') + '</span>' : '') + thumb +
      '<div class="tx"><b>' + esc(e.name) + '</b><span>' + (e.dir ? 'Folder' : PH.size(e.size)) + ' · ' + PH.ago(e.modified) + (fs.tab === 'recent' ? ' · ' + esc(e.root) : '') + '</span></div>' + (e.dir ? icon('chev', ' style="width:18px;opacity:.4"') : '') + '</div>';
  }

  PH.routes.files = function (ctx, el) {
    if (ctx.q.tab) fs.tab = ctx.q.tab;
    el.innerHTML = '<div class="row"><h1 class="h-display" style="flex:1">Files</h1><button class="icon-btn dark" data-up aria-label="Upload">' + icon('upload') + '</button></div>' +
      '<div class="faint" data-space style="margin:-2px 2px 6px;font-size:14px"></div>' +
      '<div class="seg mt" data-tabs><button data-t="recent">Recent</button><button data-t="browse">Browse</button><button data-t="uploads">Uploads</button></div><div data-body class="mt"></div>';
    var body = PH.$('[data-body]', el);
    PH.$('[data-up]', el).onclick = function () { fs.tab = 'uploads'; show(); PH.pickFiles(); };
    PH.api('files').then(function (d) { if (d.free != null) PH.$('[data-space]', el).textContent = PH.size(d.free) + ' free on the S4 · up to ' + PH.size(d.maxUpload) + ' per file'; PH.fileTypes = d.types; }).catch(function () {});
    function show() {
      PH.$$('[data-t]', el).forEach(function (t) { t.classList.toggle('on', t.getAttribute('data-t') === fs.tab); });
      ({ recent: recent, browse: browse, uploads: uploads })[fs.tab](body);
    }
    PH.$$('[data-t]', el).forEach(function (t) { t.onclick = function () { fs.tab = t.getAttribute('data-t'); fs.select = false; fs.picked = {}; show(); }; });
    PH.filesRefresh = show;
    show();
  };

  function wire(container, entries, onFolder) {
    PH.$$('[data-e]', container).forEach(function (n) {
      var e = entries.filter(function (x) { return x.root + '/' + x.path === n.getAttribute('data-e'); })[0];
      n.onclick = function () {
        if (!e) return;
        if (fs.select && !e.dir) { var k = e.root + '/' + e.path; if (fs.picked[k]) delete fs.picked[k]; else fs.picked[k] = e; PH.$('.sel', n).classList.toggle('on'); updateSelBar(container); return; }
        if (e.dir) onFolder(e); else detail(e);
      };
    });
  }
  function selBar() {
    return '<div class="row mt" data-selbar>' + (fs.select ? '<span class="faint" data-selcount style="font-size:14px;font-weight:650">0 selected</span><span class="spacer"></span><button class="btn sm" data-dlsel>' + icon('download') + 'Download</button><button class="btn ghost sm" data-selx>Cancel</button>'
      : '<span class="spacer"></span><button class="btn ghost sm" data-selon>' + icon('checks') + 'Select</button>') + '</div>';
  }
  function updateSelBar(c) { var n = Object.keys(fs.picked).length; var s = PH.$('[data-selcount]', c); if (s) s.textContent = n + ' selected'; }
  function wireSel(c, redraw) {
    var on = PH.$('[data-selon]', c); if (on) on.onclick = function () { fs.select = true; redraw(); };
    var x = PH.$('[data-selx]', c); if (x) x.onclick = function () { fs.select = false; fs.picked = {}; redraw(); };
    var d = PH.$('[data-dlsel]', c); if (d) d.onclick = function () {
      var list = Object.keys(fs.picked).map(function (k) { return fs.picked[k]; });
      if (!list.length) return PH.toast('Select files first');
      list.forEach(function (e, i) { setTimeout(function () { var a = document.createElement('a'); a.href = dl(e); a.download = e.name; document.body.appendChild(a); a.click(); a.remove(); }, i * 700); });
      PH.toast('Downloading ' + list.length + ' file' + (list.length > 1 ? 's' : ''));
    };
  }

  function recent(body) {
    body.innerHTML = '<div class="glass search">' + icon('search') + '<input data-q placeholder="Search all files" value="' + esc(fs.q) + '" enterkeyhint="search"></div>' + selBar() + '<div data-list class="mt">' + PH.skeleton(4, 56) + '</div>';
    var list = PH.$('[data-list]', body);
    function load() {
      PH.api('files/recent' + (fs.q ? '?q=' + encodeURIComponent(fs.q) : '')).then(function (d) {
        var es = d.entries;
        list.innerHTML = es.length ? '<div class="glass list">' + es.map(function (e) { return rowHtml(e, fs.select); }).join('') + '</div>' : '<div class="glass empty"><div class="art">' + icon('folder') + '</div><b>No files</b>' + (fs.q ? 'Nothing matches “' + esc(fs.q) + '”.' : 'Upload something to get started.') + '</div>';
        wire(list, es, function (e) { fs.tab = 'browse'; fs.root = e.root; fs.path = e.path; PH.filesRefresh(); });
      }).catch(function (e) { list.innerHTML = PH.errorBox(e); });
    }
    PH.$('[data-q]', body).oninput = PH.debounce(function (e) { fs.q = e.target.value.trim(); load(); }, 300);
    wireSel(body, function () { recent(body); });
    load();
  }

  function browse(body) {
    body.innerHTML = '<div class="chips" data-roots></div><div class="crumbs" data-crumbs></div>' + selBar() + '<div data-list class="mt">' + PH.skeleton(4, 56) + '</div>';
    var list = PH.$('[data-list]', body);
    PH.api('files').then(function (d) {
      PH.$('[data-roots]', body).innerHTML = d.roots.map(function (r) { return '<button class="chip' + (fs.root === r.dir ? ' on' : '') + '" data-r="' + esc(r.dir) + '">' + esc(r.dir) + (r.exists ? ' <span class="n">' + r.count + '</span>' : '') + '</button>'; }).join('');
      PH.$$('[data-r]', body).forEach(function (c) { c.onclick = function () { fs.root = c.getAttribute('data-r'); fs.path = ''; browse(body); }; });
    }).catch(function () {});
    var parts = fs.path ? fs.path.split('/') : [];
    PH.$('[data-crumbs]', body).innerHTML = '<button data-p="">' + esc(fs.root) + '</button>' + parts.map(function (p, i) { return '<span class="faint">/</span><button data-p="' + esc(parts.slice(0, i + 1).join('/')) + '">' + esc(p) + '</button>'; }).join('');
    PH.$$('[data-p]', body).forEach(function (b) { b.onclick = function () { fs.path = b.getAttribute('data-p'); browse(body); }; });
    wireSel(body, function () { browse(body); });
    PH.api('files?dir=' + encodeURIComponent(fs.root) + '&path=' + encodeURIComponent(fs.path)).then(function (d) {
      var es = d.entries;
      var h = es.length ? '<div class="glass list">' + es.map(function (e) { return rowHtml(e, fs.select); }).join('') + '</div>' : '<div class="glass empty"><div class="art">' + icon('folder') + '</div><b>Empty folder</b>Upload files into ' + esc(fs.root) + '.</div>';
      if (fs.root === 'Books' && es.some(function (e) { return /\.epub$/i.test(e.name); })) h = '<button class="btn ghost sm" data-organize style="margin-bottom:12px">' + icon('sparkle') + 'Organize book file names</button>' + h;
      list.innerHTML = h;
      wire(list, es, function (e) { fs.path = e.path; browse(body); });
      var o = PH.$('[data-organize]', list); if (o) o.onclick = function () { organize(es.filter(function (e) { return /\.epub$/i.test(e.name); })); };
    }).catch(function (e) { list.innerHTML = PH.errorBox(e); });
  }

  function detail(e) {
    var preview = '';
    if (e.kind === 'image') preview = '<img src="' + raw(e) + '" alt="" style="width:100%;max-height:52vh;object-fit:contain;border-radius:18px;background:rgba(0,0,0,.04)">';
    else if (e.kind === 'audio') preview = '<audio controls preload="metadata" src="' + raw(e) + '" style="width:100%"></audio>';
    else if (e.kind === 'video') preview = '<video controls playsinline preload="metadata" src="' + raw(e) + '" style="width:100%;border-radius:18px;background:#000;max-height:50vh"></video>';
    var s = PH.sheet((preview ? preview : '<div class="empty" style="padding:10px"><div class="art">' + icon(KIND_ICON[e.kind] || 'file') + '</div></div>') +
      '<h3 style="margin-top:16px;word-break:break-word">' + esc(e.name) + '</h3><div class="faint" data-meta style="font-size:14px;margin-top:-8px">' + PH.size(e.size) + ' · ' + esc(e.root) + (e.path.indexOf('/') > 0 ? '/' + esc(e.path.slice(0, e.path.lastIndexOf('/'))) : '') + ' · ' + PH.date(e.modified, { day: 'numeric', month: 'short', year: 'numeric' }) + '</div>' +
      '<div data-extra></div><div class="mt"><a class="menu-item" href="' + dl(e) + '" download="' + esc(e.name) + '">' + icon('download') + 'Download</a>' +
      (/pdf|txt|md/i.test(e.name.split('.').pop()) ? '<a class="menu-item" href="' + raw(e) + '" target="_blank" rel="noopener">' + icon('link') + 'Open in browser</a>' : '') +
      '<button class="menu-item" data-a="rename">' + icon('edit') + 'Rename</button><button class="menu-item danger" data-a="del">' + icon('trash') + 'Delete from S4</button></div>');
    PH.api('files/meta?dir=' + encodeURIComponent(e.root) + '&path=' + encodeURIComponent(e.path)).then(function (m) {
      var bits = [];
      if (m.width) bits.push(m.width + ' × ' + m.height);
      if (m.title) bits.push('<b>' + esc(m.title) + '</b>' + (m.author ? ' · ' + esc(m.author) : ''));
      var x = PH.$('[data-extra]', s.el);
      x.innerHTML = (bits.length ? '<p class="muted" style="margin:8px 0">' + bits.join('<br>') + '</p>' : '') +
        (m.proposed && m.proposed !== e.name ? '<div class="banner">' + icon('sparkle') + '<div style="flex:1;min-width:0">Suggested name<br><b style="word-break:break-word">' + esc(m.proposed) + '</b>' + (m.proposedConflict ? '<br><span class="faint">A file with this name already exists.</span>' : '') + '</div>' + (m.proposedConflict ? '' : '<button class="btn sm" data-apply>Use</button>') + '</div>' : '');
      var ap = PH.$('[data-apply]', x); if (ap) ap.onclick = function () { rename(e, m.proposed).then(function (ok) { if (ok) s.close(); }); };
    }).catch(function () {});
    PH.$$('[data-a]', s.el).forEach(function (b) { b.onclick = function () {
      var a = b.getAttribute('data-a');
      if (a === 'rename') PH.prompt('Rename', e.name, 'Rename', { hint: 'The extension stays the same. Existing files are never overwritten.' }).then(function (v) { if (v && v.trim() && v !== e.name) rename(e, v.trim()).then(function (ok) { if (ok) s.close(); }); });
      if (a === 'del') PH.confirm('Delete “' + e.name + '”?', 'This removes the file from the S4. It cannot be undone.', 'Delete', true).then(function (ok) {
        if (ok) PH.api('files/delete', { method: 'POST', json: { dir: e.root, path: e.path } }).then(function () { PH.toast('Deleted'); s.close(); PH.invalidate('library'); PH.filesRefresh(); }, function (er) { PH.toast(er.message); });
      });
    }; });
  }

  function rename(e, name) {
    return PH.api('files/rename', { method: 'POST', json: { dir: e.root, path: e.path, name: name } }).then(function () { PH.toast('Renamed'); PH.invalidate('library'); PH.filesRefresh(); return true; },
      function (er) { PH.toast(er.message); return false; });
  }

  /* Metadata-based naming: preview every proposal, user picks, nothing is overwritten. */
  function organize(books) {
    var s = PH.sheet('<h3>Organize book names</h3><p class="muted" style="margin-top:-6px">Proposed as “Title - Author”, from each book’s own metadata. Review, edit or untick before renaming.</p><div data-list>' + PH.skeleton(3, 60) + '</div>', { full: true });
    var props = [];
    var i = 0;
    (function next() {
      if (i >= books.length) return draw();
      var e = books[i++];
      PH.api('files/meta?dir=' + encodeURIComponent(e.root) + '&path=' + encodeURIComponent(e.path)).then(function (m) {
        if (m.proposed && m.proposed !== e.name) props.push({ e: e, name: m.proposed, on: !m.proposedConflict, conflict: m.proposedConflict });
      }).catch(function () {}).then(next);
    })();
    function draw() {
      var l = PH.$('[data-list]', s.el);
      if (!props.length) { l.innerHTML = '<div class="empty"><b>All tidy</b>Every book already matches its metadata, or has no title metadata.</div>'; return; }
      l.innerHTML = props.map(function (p, k) {
        return '<div class="up-item"><div class="row"><button class="sel' + (p.on ? ' on' : '') + '" data-k="' + k + '">' + icon('check', ' stroke-width="3"') + '</button><div style="flex:1;min-width:0"><div class="faint" style="font-size:12px;word-break:break-word">' + esc(p.e.name) + '</div>' +
          '<input class="field" data-n="' + k + '" value="' + esc(p.name) + '" style="margin-top:6px;padding:9px 12px;font-size:15px">' + (p.conflict ? '<div style="font-size:12px;color:#b3261e;margin-top:4px">A file with this name exists. Edit it to rename.</div>' : '') + '</div></div></div>';
      }).join('') + '<button class="btn block mt2" data-go>Rename selected</button>';
      PH.$$('[data-k]', l).forEach(function (b) { b.onclick = function () { var p = props[+b.getAttribute('data-k')]; p.on = !p.on; b.classList.toggle('on', p.on); }; });
      PH.$$('[data-n]', l).forEach(function (inp) { inp.oninput = function () { props[+inp.getAttribute('data-n')].name = inp.value; }; });
      PH.$('[data-go]', l).onclick = function () {
        var todo = props.filter(function (p) { return p.on; }), ok = 0, fail = [];
        (function run() {
          var p = todo.shift();
          if (!p) { PH.toast(ok + ' renamed' + (fail.length ? ', ' + fail.length + ' skipped' : '')); s.close(); PH.invalidate('library'); PH.filesRefresh(); return; }
          PH.api('files/rename', { method: 'POST', json: { dir: p.e.root, path: p.e.path, name: p.name.trim() } }).then(function () { ok++; }, function () { fail.push(p); }).then(run);
        })();
      };
    }
  }

  /* ---------- uploads ---------- */
  function uploads(body) {
    var roots = ['Books', 'Download', 'Documents', 'Pictures', 'Pocket OS'];
    var dest = PH.store.get('upDest', 'Books');
    body.innerHTML = '<div class="glass pad"><div class="drop" data-drop>' + '<div class="art" style="margin:0 auto 10px;width:56px;height:56px;border-radius:18px;display:grid;place-items:center;background:#fff">' + icon('upload') + '</div>' +
      '<b>Send files to the S4</b><div class="muted" style="font-size:14px;margin:4px 0 14px">Books, documents, photos, audio, video and archives</div>' +
      '<button class="btn y" data-pick>' + icon('plus') + 'Choose files</button></div>' +
      '<label class="lab">Save to</label><div class="chips" style="margin:0;padding:0">' + roots.map(function (r) { return '<button class="chip' + (dest === r ? ' on' : '') + '" data-d="' + esc(r) + '">' + esc(r) + '</button>'; }).join('') + '</div></div>' +
      '<div data-q class="mt"></div>';
    PH.$$('[data-d]', body).forEach(function (c) { c.onclick = function () { PH.store.set('upDest', c.getAttribute('data-d')); uploads(body); }; });
    PH.$('[data-pick]', body).onclick = function () { PH.pickFiles(); };
    var drop = PH.$('[data-drop]', body);
    drop.ondragover = function (e) { e.preventDefault(); drop.classList.add('over'); };
    drop.ondragleave = function () { drop.classList.remove('over'); };
    drop.ondrop = function (e) { e.preventDefault(); drop.classList.remove('over'); PH.enqueue(e.dataTransfer.files); };
    PH.drawQueue = function () {
      var q = PH.$('[data-q]', body); if (!q || !document.body.contains(q)) return;
      if (!queue.length) { q.innerHTML = ''; return; }
      var total = queue.reduce(function (s, u) { return s + u.file.size; }, 0), sent = queue.reduce(function (s, u) { return s + (u.state === 'done' || u.state === 'dup' ? u.file.size : u.loaded); }, 0);
      var failed = queue.filter(function (u) { return u.state === 'error'; }).length;
      q.innerHTML = '<div class="glass pad"><div class="row"><b style="flex:1">' + queue.filter(function (u) { return u.state === 'done' || u.state === 'dup'; }).length + ' of ' + queue.length + ' sent</b><span class="faint num" style="font-size:13px">' + PH.size(sent) + ' / ' + PH.size(total) + '</span></div>' +
        '<div class="bar y mt"><i style="width:' + (total ? Math.round(sent / total * 100) : 0) + '%"></i></div>' +
        '<div class="mt">' + queue.map(function (u, k) {
          var st = { wait: 'Waiting', up: Math.round(u.loaded / Math.max(1, u.file.size) * 100) + '%', done: 'Saved as ' + (u.name || u.file.name), dup: 'Already on the S4', error: u.error }[u.state];
          return '<div class="up-item"><div class="row"><div style="flex:1;min-width:0"><div style="font-weight:620;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">' + esc(u.file.name) + '</div><div class="faint" style="font-size:12px">' + PH.size(u.file.size) + ' → ' + esc(u.dest) + ' · ' + esc(st) + '</div></div>' +
            (u.state === 'error' ? '<button class="btn ghost sm" data-retry="' + k + '">Retry</button>' : u.state === 'done' ? icon('check', ' style="width:20px"') : '') + '</div>' +
            (u.state === 'up' ? '<div class="bar" style="margin-top:6px;height:4px"><i style="width:' + Math.round(u.loaded / Math.max(1, u.file.size) * 100) + '%"></i></div>' : '') + '</div>';
        }).join('') + '</div>' + '<div class="row mt">' + (failed ? '<button class="btn sm" data-retryall>Retry ' + failed + ' failed</button>' : '') + '<span class="spacer"></span><button class="btn ghost sm" data-clear>Clear finished</button></div></div>';
      PH.$$('[data-retry]', q).forEach(function (b) { b.onclick = function () { var u = queue[+b.getAttribute('data-retry')]; u.state = 'wait'; u.loaded = 0; pump(); }; });
      var ra = PH.$('[data-retryall]', q); if (ra) ra.onclick = function () { queue.forEach(function (u) { if (u.state === 'error') { u.state = 'wait'; u.loaded = 0; } }); pump(); };
      PH.$('[data-clear]', q).onclick = function () { for (var i = queue.length - 1; i >= 0; i--) if (queue[i].state === 'done' || queue[i].state === 'dup') queue.splice(i, 1); PH.drawQueue(); };
    };
    PH.drawQueue();
  }

  PH.pickFiles = function () {
    var inp = document.createElement('input'); inp.type = 'file'; inp.multiple = true;
    inp.onchange = function () { PH.enqueue(inp.files); };
    inp.click();
  };
  PH.enqueue = function (files) {
    var dest = PH.store.get('upDest', 'Books');
    Array.prototype.forEach.call(files || [], function (f) {
      var ext = (f.name.split('.').pop() || '').toLowerCase();
      var u = { file: f, dest: dest, state: 'wait', loaded: 0 };
      if (PH.fileTypes && PH.fileTypes.indexOf(ext) < 0) { u.state = 'error'; u.error = 'This file type can’t be sent to the S4'; }
      queue.push(u);
    });
    if (PH.drawQueue) PH.drawQueue();
    pump();
  };
  var active = 0;
  function pump() {
    while (active < 2) {
      var u = queue.filter(function (x) { return x.state === 'wait'; })[0];
      if (!u) break;
      send(u);
    }
    if (PH.drawQueue) PH.drawQueue();
  }
  function send(u) {
    active++; u.state = 'up'; u.loaded = 0;
    var x = new XMLHttpRequest();
    x.open('POST', '/api/v1/files/upload?dir=' + encodeURIComponent(u.dest) + '&name=' + encodeURIComponent(u.file.name));
    x.setRequestHeader('X-Pocket-Hub', '1');
    var t = PH.token(); if (t) x.setRequestHeader('Authorization', 'Bearer ' + t);
    var draw = PH.debounce(function () { if (PH.drawQueue) PH.drawQueue(); }, 120);
    x.upload.onprogress = function (e) { if (e.lengthComputable) { u.loaded = e.loaded; draw(); } };
    x.onload = function () {
      active--; var j = {}; try { j = JSON.parse(x.responseText); } catch (e) {}
      if (x.status === 401) { u.state = 'error'; u.error = 'Pair again to upload'; PH.onUnauthorized(); }
      else if (x.status >= 400) { u.state = 'error'; u.error = j.error || 'Upload failed'; }
      else { u.state = j.status === 'duplicate' ? 'dup' : 'done'; u.name = j.name; if (u.dest === 'Books') PH.invalidate('library', 'overview'); }
      pump();
      if (!queue.some(function (q) { return q.state === 'wait' || q.state === 'up'; })) PH.toast('Uploads finished');
    };
    x.onerror = function () { active--; u.state = 'error'; u.error = 'Connection lost'; PH.setConn('offline'); pump(); };
    x.send(u.file);
  }
})();
