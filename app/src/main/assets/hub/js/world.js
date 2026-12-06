/* Pocket Hub — Growth world renderer, Growth view, Weekly Recaps and the recap Instagram Story.
   The browser never computes growth: it draws the world state the S4 built (live or stored in a recap). */
'use strict';
(function () {
  var esc = PH.esc, icon = PH.icon;
  var WW = 240, WH = 180;
  var man = null, imgs = {};

  function manifest() {
    if (man) return Promise.resolve(man);
    return PH.api('world/manifest').then(function (m) { man = m; return m; });
  }
  function img(rel) {
    if (!imgs[rel]) imgs[rel] = new Promise(function (res) {
      var i = new Image(); i.onload = function () { res(i); }; i.onerror = function () { res(null); };
      i.src = '/api/v1/world/asset?p=' + encodeURIComponent('color/' + rel);
    });
    return imgs[rel];
  }

  /** Draws a world state (S4 JSON) at 1x into a 240x180 canvas. Resolves to the canvas, or null without sprites. */
  PH.drawWorld = function (state) {
    return manifest().then(function (m) {
      var c = document.createElement('canvas'); c.width = WW; c.height = WH;
      var x = c.getContext('2d'); x.imageSmoothingEnabled = false;
      var need = [m.backgrounds[state.theme]].concat(state.objects.map(function (o) { var s = m.sprites[o.sprite]; return s && s.img; })).filter(Boolean);
      var uniq = need.filter(function (v, i) { return need.indexOf(v) === i; });
      return Promise.all(uniq.map(img)).then(function () {
        return Promise.all(uniq.map(img)).then(function (loaded) {
          var by = {}; uniq.forEach(function (u, i) { by[u] = loaded[i]; });
          var bg = by[m.backgrounds[state.theme]]; if (bg) x.drawImage(bg, 0, 0);
          state.objects.forEach(function (o) {
            var s = m.sprites[o.sprite]; if (!s || !by[s.img]) return;
            var sc = s.scale || 1, dw = s.w * sc, dh = s.h * sc;
            var ax = o.flip ? dw - s.ax * sc : s.ax * sc, left = o.x - ax, top = o.y - s.ay * sc;
            if (o.flip) { x.save(); x.translate(left + dw, top); x.scale(-1, 1); x.drawImage(by[s.img], s.x, s.y, s.w, s.h, 0, 0, dw, dh); x.restore(); }
            else x.drawImage(by[s.img], s.x, s.y, s.w, s.h, left, top, dw, dh);
          });
          return c;
        });
      });
    }).catch(function () { return null; });
  };

  /** Puts a crisp, pixel-perfect world into an element (CSS-scaled, nearest neighbour). */
  PH.mountWorld = function (holder, state) {
    PH.drawWorld(state).then(function (c) {
      if (!c) { holder.innerHTML = '<img alt="" src="' + PH.sceneUrl('reading', 720) + '" data-hide-on-error>'; return; }
      c.className = 'world-canvas'; c.setAttribute('role', 'img'); c.setAttribute('aria-label', state.stageName || 'Growth world');
      holder.innerHTML = ''; holder.appendChild(c);
    });
  };

  function evText(e) { var l = e.label.charAt(0).toUpperCase() + e.label.slice(1); return l + (e.kind === 'grew' ? ' grew' : ' appeared'); }
  PH.evText = evText;
  function weekLabel(w) {
    var s = new Date(w + 'T12:00:00'), e = new Date(s.getTime() + 6 * 864e5);
    var f = function (d, y) { return d.toLocaleDateString(undefined, y ? { day: 'numeric', month: 'short', year: 'numeric' } : { day: 'numeric', month: 'short' }); };
    return f(s) + ' – ' + f(e, true);
  }
  PH.weekLabel = weekLabel;

  /** World hero used by Growth and Productivity: the world itself is the centrepiece, numbers stay quiet. */
  PH.worldHero = function (holder, opts) {
    opts = opts || {};
    holder.innerHTML = '<div class="world-hero glass"><div class="world-frame skel" data-w></div><div class="world-meta" data-m></div></div>';
    return PH.api('world').then(function (w) {
      PH.mountWorld(PH.$('[data-w]', holder), w);
      PH.$('[data-w]', holder).classList.remove('skel');
      var stages = [0, 30, 180, 600, 1500, 4000];
      var lo = stages[w.stage], hi = stages[w.stage + 1];
      PH.$('[data-m]', holder).innerHTML =
        '<div class="row" style="align-items:baseline"><div style="flex:1;min-width:0"><div class="eyebrow">' + esc({ forest: 'Botanical Forest', aquarium: 'Living Aquarium', farm: 'Farmstead' }[w.theme] || '') + '</div>' +
        '<div class="world-stage">' + esc(w.stageName) + '</div></div><div class="world-week"><b>+' + w.weekPoints + '</b><span>this week</span></div></div>' +
        (hi ? '<div class="world-steps" aria-label="Progress to the next stage">' + [0, 1, 2, 3, 4, 5, 6, 7, 8, 9].map(function (i) { return '<i class="' + ((w.points - lo) / (hi - lo) * 10 > i ? 'on' : '') + '"></i>'; }).join('') + '</div>' : '') +
        '<p class="world-latest">' + esc(w.latest || (w.nextLabel ? 'Next: ' + w.nextLabel + ' in ' + w.pointsToNext + ' growth points.' : 'Fully grown. Everything you add stays.')) + '</p>' +
        (opts.links !== false ? '<div class="row" style="flex-wrap:wrap;gap:8px"><a class="chip" href="#/growth">' + icon('leaf') + 'Growth details</a><a class="chip" href="#/recaps">' + icon('sparkle') + 'Weekly recaps</a></div>' : '');
      return w;
    }).catch(function (e) { holder.innerHTML = PH.errorBox(e); });
  };

  // ---------------------------------------------------------------- Growth view

  PH.routes.growth = function (ctx, el) {
    el.innerHTML = '<div class="row"><a class="icon-btn" href="#/overview" aria-label="Back">' + icon('back') + '</a></div><h1 class="h-display">My world</h1>' +
      '<p class="muted" style="margin:0 2px">Grown on your S4 by reading and completed focus sessions. Pocket Hub shows it exactly as Pocket OS builds it.</p>' +
      '<div data-hero class="mt"></div><div data-body class="mt">' + PH.skeleton(2, 200) + '</div>';
    var themesP = PH.api('gamification/themes');
    PH.worldHero(PH.$('[data-hero]', el), { links: false }).then(function (w) {
      if (!w) return;
      Promise.all([themesP, PH.api('gamification'), PH.api('gamification/milestones'), PH.api('recaps').catch(function () { return { recaps: [] }; })]).then(function (r) {
        var themes = r[0].themes, g = r[1], ms = r[2], rc = r[3];
        var h = '<div class="two"><div>' +
          '<div class="h-section"><h2>Today</h2></div>' + evList(w.today, 'Nothing new yet today. Reading or a completed focus session on the S4 adds growth.') +
          '<div class="h-section"><h2>This week</h2><span class="faint" style="font-size:13px;font-weight:650">+' + w.weekPoints + ' growth</span></div>' + evList(w.week, 'No new growth this week yet. Everything you have grown stays.') +
          '<div class="h-section"><h2>Contributions</h2></div><div class="glass pad"><div class="split" style="margin:0"><div><div class="k">Reading</div><div class="v">' + w.readingPoints + ' pts</div></div><div><div class="k">Focus</div><div class="v">' + w.focusPoints + ' pts</div></div>' +
          '<div><div class="k">World</div><div class="v">' + w.points + ' pts</div></div></div></div>' +
          '</div><div>' +
          '<div class="h-section"><h2>Weekly recaps</h2><a href="#/recaps">All</a></div>' + recapList(rc.recaps.slice(0, 4)) +
          '<div class="h-section"><h2>World theme</h2></div><div class="theme-grid">' + themes.map(function (t) {
            return '<button class="glass theme-card tap' + (t.selected ? ' on' : '') + '" data-theme="' + esc(t.id) + '" aria-pressed="' + t.selected + '"><div class="scene"><img alt="" src="' + PH.sceneUrl('reading', 480, t.id) + '" data-hide-on-error></div>' +
              '<div class="body"><b>' + esc(t.label) + '</b><span>' + esc(t.description) + '</span></div><span class="check">' + icon('check') + '</span></button>';
          }).join('') + '</div><p class="faint" style="font-size:13px;margin:8px 4px">Switching themes never resets your progress. The S4 and Pocket Hub always show the same theme.</p>' +
          '</div></div>';
        h += '<div class="two">' + mlist('Reading milestones', ms.reading) + mlist('Focus milestones', ms.focus) + '</div>';
        PH.$('[data-body]', el).innerHTML = h;
        PH.$$('[data-theme]', el).forEach(function (b) {
          b.onclick = function () {
            if (b.classList.contains('on')) return;
            // Optimistic: the chosen card highlights at once; the S4 is then updated and the world redrawn.
            var prev = PH.$('.theme-card.on', el);
            PH.$$('.theme-card', el).forEach(function (x) { x.classList.toggle('on', x === b); x.setAttribute('aria-pressed', x === b); });
            PH.api('gamification/theme', { method: 'POST', json: { id: b.getAttribute('data-theme') } }).then(function () {
              PH.sceneV = Date.now(); PH.toast('Theme changed on the S4');
              PH.worldHero(PH.$('[data-hero]', el), { links: false });
            }).catch(function (e) {
              PH.$$('.theme-card', el).forEach(function (x) { x.classList.toggle('on', x === prev); });
              PH.toast(e.message);
            });
          };
        });
      }).catch(function (e) { PH.$('[data-body]', el).innerHTML = PH.errorBox(e); });
    });
    function evList(arr, empty) {
      if (!arr || !arr.length) return '<div class="glass empty" style="padding:20px">' + esc(empty) + '</div>';
      return '<div class="glass list">' + arr.slice(-8).reverse().map(function (e) {
        return '<div class="li-row"><div class="ic">' + icon(e.kind === 'grew' ? 'leaf' : 'sparkle') + '</div><div class="tx"><b>' + esc(evText(e)) + '</b><span>at ' + e.at + ' growth points</span></div></div>';
      }).join('') + '</div>';
    }
    function mlist(title, arr) {
      if (!arr || !arr.length) return '<div></div>';
      return '<div><div class="h-section"><h2>' + title + '</h2></div><div class="glass list">' + arr.map(function (m) {
        return '<div class="li-row"><div class="ic" style="' + (m.achievedOn ? 'background:var(--y)' : '') + '">' + icon(m.achievedOn ? 'star' : 'leaf') + '</div><div class="tx"><b' + (m.achievedOn ? '' : ' class="faint"') + '>' + esc(m.title) + '</b><span>' + (m.achievedOn ? 'Unlocked ' + PH.date(new Date(m.achievedOn).getTime()) : 'Not yet') + '</span></div></div>';
      }).join('') + '</div></div>';
    }
  };

  function recapList(arr) {
    if (!arr || !arr.length) return '<div class="glass empty" style="padding:20px">Your first recap appears after your first full Monday–Sunday week.</div>';
    return '<div class="glass list">' + arr.map(function (r) {
      var rd = r.reading;
      return '<a class="li-row tap" href="#/recap/' + esc(r.week) + '"><div class="ic" style="background:var(--y)">' + icon('sparkle') + '</div><div class="tx"><b>' + esc(weekLabel(r.week)) + '</b><span>' +
        esc([rd ? PH.hmText(rd.seconds) + ' read' : null, rd ? rd.booksRead + (rd.booksRead === 1 ? ' book' : ' books') : null, r.growth ? '+' + r.growth.weekPoints + ' growth' : null].filter(Boolean).join(' · ')) +
        '</span></div>' + icon('chev') + '</a>';
    }).join('') + '</div>';
  }

  PH.routes.recaps = function (ctx, el) {
    el.innerHTML = '<div class="row"><a class="icon-btn" href="#/growth" aria-label="Back">' + icon('back') + '</a></div><h1 class="h-display">Weekly recaps</h1>' +
      '<p class="muted" style="margin:0 2px">One recap per Monday–Sunday week, made on your S4 after Sunday ends. Each keeps your world exactly as it stood that week.</p><div data-body class="mt">' + PH.skeleton(3, 70) + '</div>';
    PH.api('recaps').then(function (d) { PH.$('[data-body]', el).innerHTML = recapList(d.recaps); })
      .catch(function (e) { PH.$('[data-body]', el).innerHTML = PH.errorBox(e); });
  };

  // ---------------------------------------------------------------- Recap story (1080 x 1920)

  var SW = 1080, SH = 1920, TOP = 250, BOTTOM = 1580; // Instagram-safe content band

  function fit(x, text, maxW, size, weight, family) {
    var s = size; x.font = weight + ' ' + s + 'px ' + family;
    while (x.measureText(text).width > maxW && s > size * 0.6) { s -= 2; x.font = weight + ' ' + s + 'px ' + family; }
    if (x.measureText(text).width <= maxW) return text;
    var t = text; while (t.length > 1 && x.measureText(t + '…').width > maxW) t = t.slice(0, -1);
    return t + '…';
  }
  function rr(x, X, Y, W, H, R) { x.beginPath(); x.moveTo(X + R, Y); x.arcTo(X + W, Y, X + W, Y + H, R); x.arcTo(X + W, Y + H, X, Y + H, R); x.arcTo(X, Y + H, X, Y, R); x.arcTo(X, Y, X + W, Y, R); x.closePath(); }
  function loadImg(src) { return new Promise(function (res) { var i = new Image(); i.onload = function () { res(i); }; i.onerror = function () { res(null); }; i.src = src; }); }

  /** Renders a stored recap into a 1080x1920 canvas. Only real, stored numbers are drawn. */
  PH.renderRecap = function (r) {
    var books = (r.books || []).slice(0, 4);
    return Promise.all([PH.drawWorld(r.world), loadImg('/icons/mark.svg')].concat(books.map(function (b) { return b.bookId ? loadImg('/api/v1/library/' + encodeURIComponent(b.bookId) + '/cover') : Promise.resolve(null); })))
      .then(function (res) {
        var world = res[0], mark = res[1], covers = res.slice(2);
        var c = document.createElement('canvas'); c.width = SW; c.height = SH;
        var x = c.getContext('2d');
        // Background: Pocket OS yellow, soft white glow behind the world.
        x.fillStyle = '#EDB953'; x.fillRect(0, 0, SW, SH);
        var g = x.createRadialGradient(SW / 2, 700, 80, SW / 2, 700, 900); g.addColorStop(0, 'rgba(255,255,255,.55)'); g.addColorStop(1, 'rgba(255,255,255,0)');
        x.fillStyle = g; x.fillRect(0, 0, SW, SH);
        // 1. Brand + week
        var y = TOP + 10;
        x.fillStyle = '#000'; rr(x, 60, y, 76, 76, 22); x.fill();
        if (mark) { x.save(); x.filter = 'invert(1)'; x.drawImage(mark, 68, y + 8, 60, 60); x.restore(); }
        x.fillStyle = '#000'; x.textBaseline = 'alphabetic';
        x.font = '800 34px "PH Inter"'; x.fillText('POCKET OS', 156, y + 34);
        x.font = '600 34px "PH Inter"'; x.fillText('Weekly Growth Recap · ' + weekLabel(r.week), 156, y + 74);
        // 2. World, the centrepiece (pixel-perfect 4x)
        var wy = y + 120, wx = 60, ww = 960, wh = 720;
        x.save(); rr(x, wx, wy, ww, wh, 36); x.clip();
        if (world) { x.imageSmoothingEnabled = false; x.drawImage(world, wx, wy, ww, wh); } else { x.fillStyle = '#fff'; x.fillRect(wx, wy, ww, wh); }
        x.restore();
        x.lineWidth = 6; x.strokeStyle = '#000'; rr(x, wx, wy, ww, wh, 36); x.stroke();
        // stage tag on the world
        var gr = r.growth || {};
        var tag = (gr.stageName || '') + (gr.weekPoints != null ? '  ·  +' + gr.weekPoints + ' growth' : '');
        x.font = '700 30px "PH Inter"'; var tw = x.measureText(tag).width;
        x.fillStyle = '#fff'; rr(x, wx + 24, wy + wh - 76, tw + 44, 54, 27); x.fill();
        x.fillStyle = '#000'; x.fillText(tag, wx + 46, wy + wh - 39);
        // headline
        y = wy + wh + 82;
        x.fillStyle = '#000'; x.font = '800 60px "PH Inter"';
        x.fillText(fit(x, gr.headline || '', 960, 60, 800, '"PH Inter"'), 60, y);
        // 3. Stats (only those KOReader actually recorded)
        var rd = r.reading, stats = [];
        if (rd) {
          stats.push([PH.hmText(rd.seconds), 'reading']);
          stats.push([String(rd.pages), 'pages']);
          stats.push([rd.days + '/7', 'reading days']);
          stats.push([String(rd.booksCompleted ? rd.booksCompleted : rd.booksRead), rd.booksCompleted ? 'finished' : (rd.booksRead === 1 ? 'book' : 'books')]);
        } else if (r.focus && r.focus.sessions) {
          stats.push([String(r.focus.sessions), 'focus sessions']); stats.push([r.focus.minutes + 'm', 'focused']);
        }
        y += 34;
        if (stats.length) {
          var cw = (960 - (stats.length - 1) * 18) / stats.length;
          stats.forEach(function (s, i) {
            var sx = 60 + i * (cw + 18);
            x.fillStyle = '#fff'; rr(x, sx, y, cw, 132, 28); x.fill();
            x.fillStyle = '#000'; x.font = '800 50px "PH Inter"'; x.fillText(fit(x, s[0], cw - 40, 50, 800, '"PH Inter"'), sx + 22, y + 66);
            x.font = '600 26px "PH Inter"'; x.fillStyle = '#3a3a3a'; x.fillText(s[1], sx + 22, y + 108);
          });
          y += 132 + 34;
        }
        // 4. Books read this week
        var all = r.books || [];
        if (all.length) {
          x.fillStyle = '#000'; x.font = '700 28px "PH Inter"'; x.fillText(all.length === 1 ? 'READ THIS WEEK' : all.length + ' BOOKS READ THIS WEEK', 60, y + 20);
          y += 40;
          var n = books.length, bw = 120, bh = 180, gap = (960 - n * bw) / Math.max(1, n);
          var colW = 960 / n;
          books.forEach(function (b, i) {
            var bx = 60 + i * colW, by = y;
            var cv = covers[i];
            x.save(); rr(x, bx, by, bw, bh, 10); x.clip();
            if (cv) { var s = Math.max(bw / cv.width, bh / cv.height); x.drawImage(cv, bx + (bw - cv.width * s) / 2, by + (bh - cv.height * s) / 2, cv.width * s, cv.height * s); }
            else { x.fillStyle = '#fff'; x.fillRect(bx, by, bw, bh); x.fillStyle = '#000'; x.font = '700 18px "PH Inter"'; x.fillText(fit(x, b.title, bw - 16, 18, 700, '"PH Inter"'), bx + 8, by + 34); }
            x.restore();
            x.lineWidth = 3; x.strokeStyle = '#000'; rr(x, bx, by, bw, bh, 10); x.stroke();
            var tx = bx + bw + 14, tmax = colW - bw - 24;
            if (tmax > 60) {
              x.fillStyle = '#000'; x.font = '700 24px "PH Inter"';
              wrap(x, b.title, tx, by + 30, tmax, 30, 3);
              if (b.status) { x.font = '700 20px "PH Inter"'; x.fillStyle = '#000'; x.fillText(b.status.toUpperCase(), tx, by + bh - 12); }
            }
          });
          y += bh;
          if (all.length > books.length) { x.fillStyle = '#000'; x.font = '600 26px "PH Inter"'; x.fillText('+ ' + (all.length - books.length) + ' more in Pocket Hub', 60, Math.min(y + 42, BOTTOM)); }
        }
        return c;
      });
    function wrap(x, text, X, Y, maxW, lh, maxLines) {
      var words = String(text).split(/\s+/), line = '', n = 0;
      for (var i = 0; i < words.length; i++) {
        var t = line ? line + ' ' + words[i] : words[i];
        if (x.measureText(t).width > maxW && line) {
          if (n === maxLines - 1) { x.fillText(fit(x, line + ' ' + words.slice(i).join(' '), maxW, parseInt(x.font.split(' ')[1], 10), x.font.split(' ')[0], '"PH Inter"'), X, Y + n * lh); return; }
          x.fillText(line, X, Y + n * lh); n++; line = words[i];
        } else line = t;
      }
      if (line) x.fillText(line, X, Y + n * lh);
    }
  };

  PH.routes.recap = function (ctx, el) {
    var week = ctx.parts[1];
    el.innerHTML = '<div class="row"><a class="icon-btn" href="#/recaps" aria-label="Back">' + icon('back') + '</a></div><div data-body>' + PH.skeleton(1, 480) + '</div>';
    var body = PH.$('[data-body]', el);
    Promise.all([PH.api('recaps/' + encodeURIComponent(week)), document.fonts.load('800 40px "PH Inter"'), document.fonts.load('600 40px "PH Inter"'), document.fonts.load('700 40px "PH Inter"')]).then(function (res) {
      var r = res[0];
      PH.store.set('recapSeen', r.week);
      var rd = r.reading, gr = r.growth || {};
      body.innerHTML = '<div class="eyebrow">Weekly recap</div><h1 class="h-display" style="font-size:40px">' + esc(weekLabel(r.week)) + '</h1>' +
        (r.partialFrom ? '<div class="banner">' + icon('sparkle') + 'Partial week: your activity starts ' + esc(PH.date(new Date(r.partialFrom + 'T12:00:00').getTime())) + '.</div>' : '') +
        '<div class="two mt"><div><div class="story-preview" data-prev><div class="skel" style="height:100%"></div></div>' +
        '<div class="mt" style="display:grid;gap:10px"><button class="btn y block" data-export>' + icon('share') + 'Share as Instagram Story</button></div></div><div>' +
        '<div class="glass pad"><div class="stage" style="font-size:24px;font-weight:800">' + esc(gr.headline || '') + '</div><div class="faint" style="font-size:14px">' + esc((gr.stageName || '') + ' · +' + (gr.weekPoints || 0) + ' growth') + '</div>' +
        (rd ? '<div class="split"><div><div class="k">Reading</div><div class="v">' + PH.hmText(rd.seconds) + '</div></div><div><div class="k">Pages</div><div class="v">' + rd.pages + '</div></div><div><div class="k">Reading days</div><div class="v">' + rd.days + ' / 7</div></div><div><div class="k">Books</div><div class="v">' + rd.booksRead + (rd.booksCompleted ? ' · ' + rd.booksCompleted + ' finished' : '') + '</div></div>' +
          (rd.bestRun > 1 ? '<div><div class="k">Best run</div><div class="v">' + rd.bestRun + ' days</div></div>' : '') + '</div>'
          : '<p class="muted" style="font-size:14px">' + esc(r.readingNote || 'No KOReader statistics for this week.') + '</p>') +
        (r.focus && r.focus.sessions ? '<div class="faint" style="font-size:14px;margin-top:10px">Focus: ' + r.focus.sessions + ' completed sessions · ' + r.focus.minutes + ' min</div>' : '') + '</div>' +
        '<div class="h-section"><h2>Books read this week</h2></div>' + ((r.books && r.books.length) ? '<div class="glass list">' + r.books.map(function (b) {
          return '<' + (b.bookId ? 'a href="#/book/' + esc(b.bookId) + '"' : 'div') + ' class="li-row">' + PH.cover({ id: b.bookId || 'x', title: b.title, author: b.author, cover: b.bookId ? null : 'data:,' }, 'xs') +
            '<div class="tx"><b>' + esc(b.title) + '</b><span>' + esc([b.author, PH.hmText(b.seconds), b.pages + ' pages'].filter(Boolean).join(' · ')) + '</span></div><span class="status ' + (b.status === 'completed' ? 'finished' : 'reading') + '">' + esc(b.status) + '</span></' + (b.bookId ? 'a' : 'div') + '>';
        }).join('') + '</div>' : '<div class="glass empty" style="padding:20px">No KOReader reading recorded this week.</div>') +
        ((gr.events && gr.events.length) ? '<div class="h-section"><h2>New in your world</h2></div><div class="glass list">' + gr.events.slice(-10).reverse().map(function (e) {
          return '<div class="li-row"><div class="ic">' + icon(e.kind === 'grew' ? 'leaf' : 'sparkle') + '</div><div class="tx"><b>' + esc(evText(e)) + '</b></div></div>'; }).join('') + '</div>' : '') +
        '</div></div>';
      PH.renderRecap(r).then(function (c) {
        var prev = PH.$('[data-prev]', body); c.className = 'story-canvas'; prev.innerHTML = ''; prev.appendChild(c);
        PH.$('[data-export]', body).onclick = function () { exportStory(c, r); };
      });
    }).catch(function (e) { body.innerHTML = PH.errorBox(e); });
  };

  function exportStory(c, r) {
    c.toBlob(function (blob) {
      var name = 'pocket-os-recap-' + r.week + '.png';
      var file = new File([blob], name, { type: 'image/png' });
      var url = URL.createObjectURL(blob);
      var canShare = !!(navigator.canShare && navigator.canShare({ files: [file] }));
      var s = PH.sheet('<h3>Your recap is ready</h3><img class="export-img" src="' + url + '" alt="Weekly recap story">' +
        '<div class="mt2" style="display:grid;gap:10px">' + (canShare ? '<button class="btn y block" data-share>' + icon('share') + 'Share…</button>' : '') +
        '<a class="btn block' + (canShare ? ' ghost' : ' y') + '" href="' + url + '" download="' + name + '">' + icon('download') + 'Save image</a></div>' +
        '<p class="muted" style="font-size:14px;margin-top:16px">' + (canShare ? 'In the share sheet, choose Instagram, then Story.' :
          'On iPhone: press and hold the image above, choose <b>Save to Photos</b>, then open Instagram, tap <b>+</b> › <b>Story</b> and pick it.') +
        ' Pocket Hub never posts for you. 1080 × 1920 PNG.</p>');
      var sb = PH.$('[data-share]', s.el);
      if (sb) sb.onclick = function () { navigator.share({ files: [file], title: 'My week in Pocket OS' }).catch(function () {}); };
    }, 'image/png');
  }

  /** Gentle prompt on Overview once a finished week has a recap the user hasn't opened. */
  PH.recapPrompt = function (holder) {
    PH.api('recaps').then(function (d) {
      var last = d.recaps && d.recaps[0];
      if (!last || last.week !== d.lastComplete || PH.store.get('recapSeen', '') === last.week) return;
      holder.innerHTML = '<a class="glass recap-cta tap" href="#/recap/' + esc(last.week) + '"><span class="ic">' + icon('sparkle') + '</span><span><b>Your weekly recap is ready</b><br><span class="faint">' + esc(weekLabel(last.week)) + ' · share it as a Story</span></span>' + icon('chev') + '</a>';
    }).catch(function () {});
  };
})();
