/* Pocket Hub — Productivity: Notes, Checklist, Focus. Pocket OS on the S4 holds all data. */
'use strict';
(function () {
  var esc = PH.esc, icon = PH.icon;
  var prod = { tab: PH.store.get('prodTab', 'notes'), folder: null, tag: null, q: '', list: PH.store.get('prodList', null) };

  /** Preview without the S4's plain-text markers (# heading, **bold**, - list) and without repeating the title. */
  function cleanPreview(n) {
    var t = String(n.preview || '').replace(/\*\*/g, '').replace(/(^|\s)#{1,3}\s+/g, '$1').replace(/(^|\s)-\s+/g, '$1· ').replace(/\s+/g, ' ').trim();
    if (n.title && t.indexOf(n.title) === 0) t = t.slice(n.title.length).replace(/^[\s·]+/, '');
    return t;
  }
  PH.routes.productivity = function (ctx, el) {
    if (ctx.q.tab) prod.tab = ctx.q.tab;
    el.innerHTML = '<h1 class="h-display">Productivity</h1>' +
      '<div data-recap></div><div class="mt" data-world></div>' +
      '<div class="shortcuts mt" role="navigation" aria-label="Productivity shortcuts">' +
      [['notes', 'note', 'Notes'], ['tasks', 'checks', 'Checklist'], ['focus', 'timer', 'Focus']].map(function (s) { return '<button class="shortcut" data-sc="' + s[0] + '"><span class="c">' + icon(s[1]) + '</span>' + s[2] + '</button>'; }).join('') +
      '<a class="shortcut" href="#/reading"><span class="c">' + icon('bars') + '</span>Reading Stats</a></div>' +
      '<div class="seg mt" data-tabs><button data-t="notes">Notes</button><button data-t="tasks">Checklist</button><button data-t="focus">Focus</button></div><div data-body class="mt"></div>';
    var body = PH.$('[data-body]', el);
    function show() {
      PH.store.set('prodTab', prod.tab);
      PH.$$('[data-t]', el).forEach(function (t) { t.classList.toggle('on', t.getAttribute('data-t') === prod.tab); });
      if (PH._focusTimer) { clearInterval(PH._focusTimer); PH._focusTimer = null; }
      ({ notes: notes, tasks: tasks, focus: focus })[prod.tab](body);
    }
    PH.$$('[data-t]', el).forEach(function (t) { t.onclick = function () { prod.tab = t.getAttribute('data-t'); show(); }; });
    PH.$$('[data-sc]', el).forEach(function (t) { t.onclick = function () { prod.tab = t.getAttribute('data-sc'); show(); PH.$('[data-tabs]', el).scrollIntoView({ behavior: 'smooth', block: 'start' }); }; });
    if (PH.worldHero) { PH.worldHero(PH.$('[data-world]', el), { links: false }); PH.recapPrompt(PH.$('[data-recap]', el)); }
    show();
  };

  /* ---------- Notes ---------- */
  function notes(body) {
    body.innerHTML = '<div class="row"><div class="glass search" style="flex:1">' + icon('search') + '<input data-q placeholder="Search notes" value="' + esc(prod.q) + '"></div>' +
      '<button class="icon-btn dark" data-new aria-label="New note">' + icon('plus') + '</button></div><div class="chips mt" data-chips></div><div data-list class="mt">' + PH.skeleton(2, 120) + '</div>';
    var list = PH.$('[data-list]', body);
    function load() {
      var qs = [];
      if (prod.folder != null) qs.push('folder=' + prod.folder);
      if (prod.tag) qs.push('tag=' + encodeURIComponent(prod.tag));
      if (prod.q) qs.push('q=' + encodeURIComponent(prod.q));
      PH.api('notes' + (qs.length ? '?' + qs.join('&') : '')).then(function (d) {
        PH.$('[data-chips]', body).innerHTML = '<button class="chip' + (prod.folder == null && !prod.tag ? ' on' : '') + '" data-all>All notes</button>' +
          d.folders.map(function (f) { return '<button class="chip' + (prod.folder === f.id ? ' on' : '') + '" data-f="' + f.id + '">' + icon('folder', ' style="width:15px;height:15px"') + esc(f.name) + ' <span class="n">' + f.count + '</span></button>'; }).join('') +
          d.tags.map(function (t) { return '<button class="chip' + (prod.tag === t ? ' on' : '') + '" data-tag="' + esc(t) + '">#' + esc(t) + '</button>'; }).join('') +
          '<button class="chip" data-newf>' + icon('plus', ' style="width:15px;height:15px"') + 'Folder</button>';
        PH.$('[data-all]', body).onclick = function () { prod.folder = null; prod.tag = null; load(); };
        PH.$$('[data-f]', body).forEach(function (c) { c.onclick = function () { var id = +c.getAttribute('data-f'); prod.folder = prod.folder === id ? null : id; prod.tag = null; load(); }; });
        PH.$$('[data-tag]', body).forEach(function (c) { c.onclick = function () { var t = c.getAttribute('data-tag'); prod.tag = prod.tag === t ? null : t; prod.folder = null; load(); }; });
        PH.$('[data-newf]', body).onclick = function () { PH.prompt('New folder', '', 'Create').then(function (n) { if (n && n.trim()) PH.api('notes/folders', { method: 'POST', json: { name: n.trim() } }).then(load, function (e) { PH.toast(e.message); }); }); };
        if (!d.notes.length) { list.innerHTML = '<div class="glass empty"><div class="art">' + icon('note') + '</div><b>No notes here</b>Notes you write here are saved on the S4.</div>'; return; }
        var sorted = d.notes.slice().sort(function (a, b) { return (b.pinned - a.pinned) || (b.modified - a.modified); });
        list.innerHTML = '<div class="notes-grid">' + sorted.map(function (n) {
          return '<a class="glass note-tile tap' + (n.pinned ? ' pinned' : '') + '" href="#/note/' + n.id + '"><h4>' + esc(n.title) + '</h4>' + (cleanPreview(n) ? '<p>' + esc(cleanPreview(n)) + '</p>' : '') +
            '<div class="meta">' + (n.pinned ? '<span>' + icon('pin', ' style="width:12px;height:12px"') + '</span>' : '') + '<span>' + PH.ago(n.modified) + '</span>' + n.tags.slice(0, 3).map(function (t) { return '<span>#' + esc(t) + '</span>'; }).join('') + '</div></a>';
        }).join('') + '</div>';
      }).catch(function (e) { list.innerHTML = PH.errorBox(e); });
    }
    PH.$('[data-q]', body).oninput = PH.debounce(function (e) { prod.q = e.target.value.trim(); load(); }, 250);
    PH.$('[data-new]', body).onclick = function () { PH.go('note/new'); };
    load();
  }

  PH.routes.note = function (ctx, el) {
    var id = ctx.parts[1], isNew = id === 'new';
    el.innerHTML = '<div class="row"><a class="icon-btn" href="#/productivity?tab=notes" aria-label="Back">' + icon('back') + '</a><span class="spacer"></span><span class="faint" data-state style="font-size:13px;font-weight:650"></span>' +
      (isNew ? '' : '<button class="icon-btn" data-pin aria-label="Pin">' + icon('pin') + '</button><button class="icon-btn" data-more aria-label="More">' + icon('more') + '</button>') + '</div>' +
      '<div class="glass pad mt" style="padding:20px"><input class="field" data-title placeholder="Title" style="background:transparent;border:0;font-size:28px;font-weight:800;letter-spacing:-.03em;padding:4px 0;box-shadow:none">' +
      '<textarea class="field" data-body placeholder="Start writing… use #tags, # headings and - lists" style="background:transparent;border:0;min-height:55vh;padding:6px 0;box-shadow:none;font-size:17px;line-height:1.6"></textarea></div>';
    var t = PH.$('[data-title]', el), b = PH.$('[data-body]', el), st = PH.$('[data-state]', el);
    var note = null, saving = false, dirty = false;
    function state(s) { st.textContent = s; }
    var save = PH.debounce(function () {
      if (!dirty) return;
      if (!t.value.trim() && !b.value.trim()) return;
      saving = true; dirty = false; state('Saving…');
      var p = isNew && !note ? PH.api('notes', { method: 'POST', json: { title: t.value, body: b.value } }).then(function (r) { note = { id: r.id }; history.replaceState(null, '', '#/note/' + r.id); })
        : PH.api('notes/' + note.id, { method: 'POST', json: { title: t.value, body: b.value } });
      p.then(function () { saving = false; state('Saved to S4'); }, function (e) { saving = false; dirty = true; state('Not saved'); PH.toast(e.message); });
    }, 700);
    t.oninput = b.oninput = function () { dirty = true; state('Editing'); save(); };
    window.addEventListener('hashchange', function flush() { window.removeEventListener('hashchange', flush); if (dirty) save(); });
    if (!isNew) {
      PH.api('notes/' + id).then(function (n) {
        note = n; t.value = n.rawTitle || ''; b.value = n.body || ''; state('Edited ' + PH.ago(n.modified));
        var pin = PH.$('[data-pin]', el); pin.style.background = n.pinned ? 'var(--y)' : '';
        pin.onclick = function () { PH.api('notes/' + n.id, { method: 'POST', json: { pinned: !n.pinned } }).then(function (r) { n.pinned = r.pinned; pin.style.background = n.pinned ? 'var(--y)' : ''; PH.toast(n.pinned ? 'Pinned' : 'Unpinned'); }); };
        PH.$('[data-more]', el).onclick = function () {
          PH.api('notes/folders').then(function (fd) {
            var s = PH.sheet('<h3>Note</h3><button class="menu-item" data-a="folder">' + icon('folder') + 'Move to folder</button><button class="menu-item" data-a="copy">' + icon('copy') + 'Copy text</button><button class="menu-item danger" data-a="del">' + icon('trash') + 'Delete note</button>');
            PH.$$('[data-a]', s.el).forEach(function (x) { x.onclick = function () {
              var a = x.getAttribute('data-a'); s.close();
              if (a === 'copy') PH.copy((t.value ? t.value + '\n\n' : '') + b.value);
              if (a === 'del') PH.confirm('Delete this note?', 'It will be removed from the S4 too.', 'Delete', true).then(function (ok) { if (ok) PH.api('notes/' + n.id, { method: 'DELETE' }).then(function () { dirty = false; PH.toast('Note deleted'); PH.go('productivity?tab=notes'); }); });
              if (a === 'folder') {
                var fs = PH.sheet('<h3>Move to</h3><button class="menu-item" data-fid="">No folder</button>' + fd.folders.map(function (f) { return '<button class="menu-item" data-fid="' + f.id + '">' + icon('folder') + esc(f.name) + (n.folderId === f.id ? '<span class="spacer"></span>' + icon('check') : '') + '</button>'; }).join(''));
                PH.$$('[data-fid]', fs.el).forEach(function (fb) { fb.onclick = function () { var v = fb.getAttribute('data-fid'); PH.api('notes/' + n.id, { method: 'POST', json: { folderId: v ? +v : null } }).then(function (r) { n.folderId = r.folderId; PH.toast('Moved'); }); fs.close(); }; });
              }
            }; });
          });
        };
      }).catch(function (e) { el.innerHTML = PH.errorBox(e); });
    } else setTimeout(function () { t.focus(); }, 300);
  };

  /* ---------- Checklist ---------- */
  function tasks(body) {
    body.innerHTML = '<div class="chips" data-lists></div><div data-body class="mt">' + PH.skeleton(1, 260) + '</div>';
    var inner = PH.$('[data-body]', body);
    function load() {
      PH.api('checklists').then(function (d) {
        var lists = d.lists;
        if (!lists.length) { inner.innerHTML = '<div class="glass empty">No lists yet.</div>'; return; }
        var cur = lists.filter(function (l) { return l.id === prod.list; })[0] || lists[0];
        prod.list = cur.id; PH.store.set('prodList', cur.id);
        PH.$('[data-lists]', body).innerHTML = lists.map(function (l) { return '<button class="chip' + (l.id === cur.id ? ' on' : '') + '" data-l="' + l.id + '">' + esc(l.name) + ' <span class="n">' + l.open + '</span></button>'; }).join('') +
          '<button class="chip" data-newl>' + icon('plus', ' style="width:15px;height:15px"') + 'List</button>';
        PH.$$('[data-l]', body).forEach(function (c) { c.onclick = function () { prod.list = +c.getAttribute('data-l'); load(); }; });
        PH.$('[data-newl]', body).onclick = function () { PH.prompt('New list', '', 'Create').then(function (n) { if (n && n.trim()) PH.api('checklists', { method: 'POST', json: { name: n.trim() } }).then(function (r) { prod.list = r.id; load(); }, function (e) { PH.toast(e.message); }); }); };
        var open = cur.tasks.filter(function (t) { return !t.done; }), done = cur.tasks.filter(function (t) { return t.done; });
        inner.innerHTML = '<div class="glass pad"><div class="row"><div style="flex:1"><div style="font-size:24px;font-weight:800;letter-spacing:-.03em">' + esc(cur.name) + '</div><div class="faint" style="font-size:13px;font-weight:650">' + open.length + ' open · ' + done.length + ' done</div></div>' +
          '<button class="icon-btn" data-lmore aria-label="List options">' + icon('more') + '</button></div>' +
          '<form class="row mt" data-add><input class="field" data-text placeholder="Add a task" enterkeyhint="done" autocomplete="off"><button class="icon-btn dark" aria-label="Add">' + icon('plus') + '</button></form>' +
          '<div class="mt" data-tasks>' + open.concat(done).map(function (t, i) {
            return '<div class="task' + (t.done ? ' done' : '') + '" data-id="' + t.id + '"><button class="check" data-toggle aria-label="' + (t.done ? 'Mark open' : 'Mark done') + '">' + icon('check', ' stroke-width="3"') + '</button>' +
              '<div class="tt" data-edit>' + esc(t.text) + '</div>' +
              (!t.done ? '<button class="icon-btn" style="width:32px;height:32px;box-shadow:none" data-up aria-label="Move up">' + icon('back', ' style="transform:rotate(90deg);width:16px"') + '</button>' : '') +
              '<button class="x" data-del aria-label="Delete">' + icon('x', ' style="width:18px;height:18px"') + '</button></div>';
          }).join('') + (cur.tasks.length ? '' : '<div class="empty">Nothing on this list.</div>') + '</div></div>';
        PH.$('[data-add]', inner).onsubmit = function (e) {
          e.preventDefault(); var v = PH.$('[data-text]', inner).value.trim(); if (!v) return;
          PH.api('checklists/' + cur.id + '/tasks', { method: 'POST', json: { text: v } }).then(load, function (er) { PH.toast(er.message); });
        };
        PH.$$('.task', inner).forEach(function (row) {
          var id = row.getAttribute('data-id'), t = cur.tasks.filter(function (x) { return String(x.id) === id; })[0];
          PH.$('[data-toggle]', row).onclick = function () { row.classList.toggle('done'); PH.api('checklists/tasks/' + id, { method: 'POST', json: { done: !t.done } }).then(load, function (e) { PH.toast(e.message); load(); }); };
          PH.$('[data-edit]', row).onclick = function () { PH.prompt('Edit task', t.text, 'Save').then(function (v) { if (v != null && v.trim() && v !== t.text) PH.api('checklists/tasks/' + id, { method: 'POST', json: { text: v.trim() } }).then(load); }); };
          PH.$('[data-del]', row).onclick = function () { row.style.opacity = '.3'; PH.api('checklists/tasks/' + id, { method: 'DELETE' }).then(load); };
          var up = PH.$('[data-up]', row); if (up) up.onclick = function () { PH.api('checklists/tasks/' + id, { method: 'POST', json: { move: -1 } }).then(load); };
        });
        PH.$('[data-lmore]', inner).onclick = function () {
          var s = PH.sheet('<h3>' + esc(cur.name) + '</h3><button class="menu-item" data-a="rename">' + icon('edit') + 'Rename list</button><button class="menu-item" data-a="clear">' + icon('check') + 'Clear completed</button><button class="menu-item danger" data-a="del">' + icon('trash') + 'Delete list</button>');
          PH.$$('[data-a]', s.el).forEach(function (x) { x.onclick = function () {
            var a = x.getAttribute('data-a'); s.close();
            if (a === 'rename') PH.prompt('Rename list', cur.name, 'Save').then(function (v) { if (v && v.trim()) PH.api('checklists/' + cur.id, { method: 'POST', json: { name: v.trim() } }).then(load); });
            if (a === 'clear') PH.api('checklists/' + cur.id + '/clear-done', { method: 'POST', json: {} }).then(load);
            if (a === 'del') PH.confirm('Delete “' + cur.name + '”?', 'The list and its tasks are removed from the S4.', 'Delete', true).then(function (ok) { if (ok) PH.api('checklists/' + cur.id, { method: 'DELETE' }).then(function () { prod.list = null; load(); }, function (e) { PH.toast(e.message); }); });
          }; });
        };
      }).catch(function (e) { inner.innerHTML = PH.errorBox(e); });
    }
    load();
  }

  /* ---------- Focus ---------- */
  function clock(ms) { var s = Math.max(0, Math.ceil(ms / 1000)); var m = Math.floor(s / 60); return (m < 10 ? '0' : '') + m + ':' + ((s % 60) < 10 ? '0' : '') + (s % 60); }
  function focus(body) {
    body.innerHTML = PH.skeleton(1, 420);
    function load() {
      Promise.all([PH.api('focus'), PH.api('gamification')]).then(function (r) {
        var f = r[0], g = r[1].focus, t = f.timer;
        var planned = (t.phase === 'focus' ? f.durations.focus : t.phase === 'short' ? f.durations.short : f.durations['long']) * 60000;
        var label = { focus: 'Focus session', short: 'Short break', 'long': 'Long break' }[t.phase];
        var active = t.running || t.paused;
        body.innerHTML = '<div class="two"><div><div class="glass focus-card"><div class="growth" style="border:0;box-shadow:none;background:transparent"><div class="scene"><img alt="" src="' + PH.sceneUrl('focus', 720) + '" data-hide-on-error></div></div>' +
          '<div style="padding:4px 20px 24px">' + (g ? '<div class="eyebrow">' + esc(g.world) + ' · ' + esc(g.stageName) + '</div>' : '') +
          (f.completedAt && !active ? '<div style="font-size:30px;font-weight:800;letter-spacing:-.03em;margin:14px 0 6px">Session complete</div><div class="muted">Nicely done. Your focus world grew on the S4.</div>' +
            '<div class="row mt2" style="justify-content:center"><button class="btn y" data-a="start">' + icon('play') + 'Start ' + esc(label.toLowerCase()) + '</button><button class="btn ghost" data-a="dismiss">Done</button></div>'
          : '<div class="clock mt" data-clock>' + clock(active ? t.remainingMs : planned) + '</div><div class="muted" style="font-weight:600;margin-top:6px">' + label + (t.paused ? ' · paused' : '') + '</div>' +
            '<div class="ring mt" style="max-width:320px;margin-left:auto;margin-right:auto"><div class="bar" style="height:6px"><i data-prog style="width:' + (active ? Math.round((1 - t.remainingMs / planned) * 100) : 0) + '%"></i></div></div>' +
            (t.intention ? '<div class="serif mt" style="font-size:18px">“' + esc(t.intention) + '”</div>' : '') +
            (!active ? '<div class="chips mt" style="justify-content:center;margin:14px 0 0;padding:0">' + [['focus', 'Focus ' + f.durations.focus + 'm'], ['short', 'Short ' + f.durations.short + 'm'], ['long', 'Long ' + f.durations['long'] + 'm']].map(function (p) {
              return '<button class="chip' + (t.phase === p[0] ? ' on' : '') + '" data-phase="' + p[0] + '">' + p[1] + '</button>'; }).join('') + '</div>' : '') +
            '<div class="row mt2" style="justify-content:center">' + (t.running ? '<button class="btn" data-a="pause">' + icon('pause') + 'Pause</button><button class="btn ghost" data-a="reset">' + icon('reset') + 'Reset</button>'
              : t.paused ? '<button class="btn" data-a="resume">' + icon('play') + 'Resume</button><button class="btn ghost" data-a="reset">' + icon('reset') + 'Reset</button>'
              : '<button class="btn y" data-a="start">' + icon('play') + 'Start</button>' + (t.phase === 'focus' ? '<button class="btn ghost" data-a="intention">Intention</button>' : '')) + '</div>') +
          '</div></div></div><div>' +
          '<div class="widgets mt"><div class="glass widget yellow"><div class="lbl">Today</div><div class="val">' + PH.hm(f.today.minutes * 60) + '</div></div><div class="glass widget"><div class="lbl">Sessions today</div><div class="val">' + f.today.sessions + '</div></div>' +
          '<div class="glass widget"><div class="lbl">All time</div><div class="val">' + PH.hm(f.totalMinutes * 60) + '</div></div><div class="glass widget"><div class="lbl">Growth</div><div class="val">' + (g ? g.points : 0) + '<small>pts</small></div></div></div>' +
          '<div class="h-section"><h2>History</h2></div>' + (f.recent.length ? '<div class="glass list">' + f.recent.map(function (s) {
            return '<div class="li-row"><div class="ic">' + icon(s.completed ? 'check' : 'timer') + '</div><div class="tx"><b>' + esc(s.intention || 'Focus') + '</b><span>' + PH.date(s.started, { weekday: 'short', day: 'numeric', month: 'short' }) + ' · ' + new Date(s.started).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) + '</span></div>' +
              '<div class="when" style="font-weight:700;color:var(--ink)">' + s.minutes + ' min' + (s.completed ? '' : ' · ended early') + '</div></div>';
          }).join('') + '</div>' : '<div class="glass empty">Completed sessions appear here.</div>') + '</div></div>';
        PH.$$('[data-a]', body).forEach(function (b) { b.onclick = function () {
          var a = b.getAttribute('data-a');
          if (a === 'intention') return PH.prompt('Intention', t.intention, 'Save', { hint: 'What will you focus on?' }).then(function (v) { if (v != null) act('intention', { text: v }); });
          if (a === 'reset' && t.running) return PH.confirm('Reset this session?', 'Time so far is kept in history but does not count toward growth.', 'Reset').then(function (ok) { if (ok) act('reset'); });
          act(a);
        }; });
        PH.$$('[data-phase]', body).forEach(function (b) { b.onclick = function () { act('phase', { phase: b.getAttribute('data-phase') }); }; });
        if (PH._focusTimer) clearInterval(PH._focusTimer);
        if (t.running) {
          var endAt = Date.now() + t.remainingMs;
          PH._focusTimer = setInterval(function () {
            var c = PH.$('[data-clock]', body); if (!c) { clearInterval(PH._focusTimer); return; }
            var rem = endAt - Date.now(); c.textContent = clock(rem);
            var p = PH.$('[data-prog]', body); if (p) p.style.width = Math.round((1 - rem / planned) * 100) + '%';
            if (rem <= 0) { clearInterval(PH._focusTimer); setTimeout(load, 1500); }
          }, 1000);
        }
      }).catch(function (e) { body.innerHTML = PH.errorBox(e); });
    }
    function act(a, json) { PH.api('focus/' + a, { method: 'POST', json: json || {} }).then(load, function (e) { PH.toast(e.message); }); }
    load();
  }
})();
