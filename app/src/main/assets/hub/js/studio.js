/* Pocket Hub — Share Studio: Instagram Story creator (1080×1920). Everything renders locally in the browser;
   photos never leave the phone. Only the passage the user picked, and their own words, are used. */
'use strict';
(function () {
  var esc = PH.esc, icon = PH.icon;
  var W = 1080, H = 1920, SAFE_TOP = 250, SAFE_BOTTOM = 340;
  var FONTS = {
    inter: { label: 'Modern Sans', family: 'PH Inter', reg: 400, bold: 800, italic: true },
    newsreader: { label: 'Editorial Serif', family: 'PH Newsreader', reg: 400, bold: 600, italic: true },
    cormorant: { label: 'Elegant Serif', family: 'PH Cormorant', reg: 500, bold: 700, italic: true },
    dmsans: { label: 'Minimal', family: 'PH DM Sans', reg: 400, bold: 700, italic: true },
    caveat: { label: 'Handwritten', family: 'PH Caveat', reg: 500, bold: 700, italic: false }
  };
  var TEMPLATES = {
    editorial: { label: 'Book Editorial', bg: '#FFFFFF', font: 'inter', size: 52, italic: true, align: 'center', color: '#111111', lineH: 1.38 },
    minimal: { label: 'Minimal Quote', bg: '#EDB953', font: 'newsreader', size: 70, italic: false, align: 'left', color: '#000000', lineH: 1.28 },
    journal: { label: 'Reading Journal', bg: '#F5F1E8', font: 'newsreader', size: 50, italic: true, align: 'left', color: '#1d1a14', lineH: 1.42 },
    cover: { label: 'Cover Focus', bg: '#111111', font: 'inter', size: 46, italic: false, align: 'center', color: '#FFFFFF', lineH: 1.4 }
  };
  var SWATCHES = ['#FFFFFF', '#EDB953', '#000000', '#F5F1E8', '#E9E4DA', '#D9D4CB', '#2A2826', '#DDE3EA', '#F3E1E6'];
  var TEXT_SW = ['#111111', '#000000', '#FFFFFF', '#5a3f08', '#EDB953', '#6b6b6b'];

  function defaults(tpl) {
    var t = TEMPLATES[tpl];
    return {
      template: tpl,
      bg: { type: 'color', color: t.bg, fit: 'cover', zoom: 1, x: 0, y: 0, blur: 0, dim: 0, overlay: 'none', photo: null },
      font: t.font, size: t.size, color: t.color, align: t.align, bold: false, italic: t.italic, lineH: t.lineH, letter: 0, width: 840, textY: 0,
      layout: { coverScale: 1, coverY: 0, titleY: 0, showCover: true, showTitle: true, showAuthor: true, divider: true, quoteMark: true, spacing: 1, showPage: false }
    };
  }

  function lum(hex) {
    var m = /^#?([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})/i.exec(hex || '#ffffff'); if (!m) return 1;
    return (0.299 * parseInt(m[1], 16) + 0.587 * parseInt(m[2], 16) + 0.114 * parseInt(m[3], 16)) / 255;
  }
  function fontStr(st, size, opts) {
    opts = opts || {};
    var f = FONTS[opts.font || st.font] || FONTS.inter;
    var bold = opts.bold != null ? opts.bold : st.bold;
    var italic = (opts.italic != null ? opts.italic : st.italic) && f.italic;
    return (italic ? 'italic ' : '') + (bold ? f.bold : (opts.weight || f.reg)) + ' ' + Math.round(size) + 'px "' + f.family + '"';
  }

  /* ---------- text layout ---------- */
  function measure(ctx, s, ls) { return ctx.measureText(s).width + (ls ? ls * Math.max(0, s.length - 1) : 0); }
  function wrap(ctx, text, maxW, ls) {
    var out = [];
    String(text || '').split('\n').forEach(function (para) {
      if (!para.trim()) { out.push(''); return; }
      var words = para.split(/\s+/).filter(Boolean), line = '';
      words.forEach(function (w) {
        var test = line ? line + ' ' + w : w;
        if (measure(ctx, test, ls) <= maxW) { line = test; return; }
        if (line) out.push(line);
        while (measure(ctx, w, ls) > maxW && w.length > 1) { // break very long words, never drop characters
          var k = w.length; while (k > 1 && measure(ctx, w.slice(0, k), ls) > maxW) k--;
          out.push(w.slice(0, k)); w = w.slice(k);
        }
        line = w;
      });
      out.push(line);
    });
    return out;
  }
  function drawLine(ctx, s, x, y, align, ls) {
    if (!ls) { ctx.textAlign = align; ctx.fillText(s, x, y); return; }
    var w = measure(ctx, s, ls), cx = align === 'center' ? x - w / 2 : align === 'right' ? x - w : x;
    ctx.textAlign = 'left';
    for (var i = 0; i < s.length; i++) { ctx.fillText(s[i], cx, y); cx += ctx.measureText(s[i]).width + ls; }
  }
  /** Draws a wrapped block; returns its bottom y. */
  function block(ctx, text, o) {
    ctx.font = o.font; ctx.fillStyle = o.color;
    var lines = wrap(ctx, text, o.width, o.ls || 0), lh = o.size * o.lineH;
    var x = o.align === 'center' ? o.cx : o.align === 'right' ? o.cx + o.width / 2 : o.cx - o.width / 2;
    ctx.textBaseline = 'alphabetic';
    lines.forEach(function (l, i) { drawLine(ctx, l, x, o.y + o.size + i * lh, o.align, o.ls || 0); });
    return o.y + o.size + (lines.length - 1) * lh + o.size * 0.3;
  }

  /* ---------- background ---------- */
  var blurCache = {};
  function drawBg(ctx, st, coverImg) {
    var b = st.bg;
    ctx.fillStyle = b.type === 'color' ? b.color : '#111'; ctx.fillRect(0, 0, W, H);
    var img = b.type === 'photo' ? b.img : (b.type === 'cover' ? coverImg : null);
    if (b.type === 'color' && st.template === 'editorial' && lum(b.color) > 0.95) { // the reference's soft top haze
      var g = ctx.createLinearGradient(0, 0, 0, 900); g.addColorStop(0, 'rgba(0,0,0,0.045)'); g.addColorStop(1, 'rgba(0,0,0,0)'); ctx.fillStyle = g; ctx.fillRect(0, 0, W, 900);
    }
    if (img && img.naturalWidth) {
      var src = img, blur = b.type === 'cover' ? Math.max(18, b.blur) : b.blur;
      if (blur > 0) {
        var key = (img.src || '').slice(-40) + '|' + blur;
        if (!blurCache[key]) {
          var f = Math.max(0.02, 1 / (1 + blur / 3)), c1 = document.createElement('canvas');
          c1.width = Math.max(8, Math.round(img.naturalWidth * f)); c1.height = Math.max(8, Math.round(img.naturalHeight * f));
          var x1 = c1.getContext('2d'); x1.imageSmoothingQuality = 'high'; x1.drawImage(img, 0, 0, c1.width, c1.height);
          var c2 = document.createElement('canvas'); c2.width = Math.max(8, Math.round(c1.width / 2)); c2.height = Math.max(8, Math.round(c1.height / 2));
          c2.getContext('2d').drawImage(c1, 0, 0, c2.width, c2.height);
          x1.clearRect(0, 0, c1.width, c1.height); x1.drawImage(c2, 0, 0, c1.width, c1.height);
          blurCache = {}; blurCache[key] = c1;
        }
        src = blurCache[key];
      }
      var iw = img.naturalWidth, ih = img.naturalHeight;
      var fit = b.type === 'cover' ? 'cover' : b.fit;
      var s = (fit === 'cover' ? Math.max(W / iw, H / ih) : Math.min(W / iw, H / ih)) * (b.type === 'cover' ? 1.1 : b.zoom);
      var dw = iw * s, dh = ih * s;
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(src, (W - dw) / 2 + (b.type === 'cover' ? 0 : b.x), (H - dh) / 2 + (b.type === 'cover' ? 0 : b.y), dw, dh);
      var dim = b.type === 'cover' ? Math.max(0.45, b.dim) : b.dim;
      if (dim > 0) { ctx.fillStyle = 'rgba(0,0,0,' + dim + ')'; ctx.fillRect(0, 0, W, H); }
    }
    if (b.overlay === 'light' || b.overlay === 'dark') {
      var gr = ctx.createLinearGradient(0, H * 0.25, 0, H);
      var c = b.overlay === 'light' ? '255,255,255' : '0,0,0';
      gr.addColorStop(0, 'rgba(' + c + ',0)'); gr.addColorStop(0.35, 'rgba(' + c + ',0.55)'); gr.addColorStop(1, 'rgba(' + c + ',0.75)');
      ctx.fillStyle = gr; ctx.fillRect(0, 0, W, H);
    }
  }

  function roundRect(ctx, x, y, w, h, r) { ctx.beginPath(); ctx.moveTo(x + r, y); ctx.arcTo(x + w, y, x + w, y + h, r); ctx.arcTo(x + w, y + h, x, y + h, r); ctx.arcTo(x, y + h, x, y, r); ctx.arcTo(x, y, x + w, y, r); ctx.closePath(); }

  /** Book cover with a soft realistic shadow; placeholder shows only real title/author. */
  function drawCover(ctx, img, x, y, w, data) {
    var h = img && img.naturalWidth ? w * img.naturalHeight / img.naturalWidth : w * 1.5;
    ctx.save();
    ctx.shadowColor = 'rgba(0,0,0,0.30)'; ctx.shadowBlur = w * 0.13; ctx.shadowOffsetY = w * 0.06;
    roundRect(ctx, x, y, w, h, w * 0.018); ctx.fillStyle = '#ece6da'; ctx.fill();
    ctx.restore();
    ctx.save(); roundRect(ctx, x, y, w, h, w * 0.018); ctx.clip();
    if (img && img.naturalWidth) ctx.drawImage(img, x, y, w, h);
    else {
      var t = PH.coverTint(data.title || ''); var g = ctx.createLinearGradient(x, y, x + w, y + h); g.addColorStop(0, t[0]); g.addColorStop(1, t[1]);
      ctx.fillStyle = g; ctx.fillRect(x, y, w, h);
      ctx.fillStyle = '#1b1608';
      block(ctx, data.title || '', { font: '600 ' + Math.round(w * 0.11) + 'px "PH Newsreader"', color: '#1b1608', size: w * 0.11, lineH: 1.12, width: w * 0.78, cx: x + w / 2, y: y + h * 0.12, align: 'center' });
      ctx.font = '600 ' + Math.round(w * 0.06) + 'px "PH Inter"'; ctx.textAlign = 'center'; ctx.fillText(data.author || '', x + w / 2, y + h * 0.88);
    }
    var sp = ctx.createLinearGradient(x, 0, x + w * 0.09, 0); sp.addColorStop(0, 'rgba(0,0,0,0.18)'); sp.addColorStop(0.45, 'rgba(255,255,255,0.12)'); sp.addColorStop(1, 'rgba(0,0,0,0)');
    ctx.fillStyle = sp; ctx.fillRect(x, y, w * 0.09, h);
    ctx.restore();
    return h;
  }

  /* ---------- templates ---------- */
  /** Starting layout for long passages: shrink type (then the cover) until the text fits the safe area. Never cuts text. */
  function autoFit(st, data) {
    var c = document.createElement('canvas'); c.width = 1080; c.height = 1920;
    for (var i = 0; i < 40 && render(c, st, data).overflow; i++) {
      if (st.size > 34) st.size -= 2;
      else if (st.layout.coverScale > 0.55) st.layout.coverScale = Math.round((st.layout.coverScale - 0.1) * 100) / 100;
      else break;
    }
    return st;
  }

  function render(canvas, st, data, opts) {
    opts = opts || {};
    var ctx = canvas.getContext('2d');
    var k = canvas.width / W;
    ctx.setTransform(k, 0, 0, k, 0, 0);
    ctx.clearRect(0, 0, W, H);
    drawBg(ctx, st, data.coverImg);
    var L = st.layout, sp = L.spacing;
    var dark = st.bg.type !== 'color' ? lum(st.color) > 0.6 : lum(st.bg.color) < 0.45;
    var sub = dark ? 'rgba(255,255,255,0.72)' : 'rgba(0,0,0,0.55)';
    var strong = dark ? '#FFFFFF' : '#0d0d0f';
    var text = data.text || '', reflection = data.reflection || '';
    var bottom = 0, cx = W / 2;
    var mainFont = fontStr(st, st.size);
    var tw = Math.min(st.width, 980);
    var t = st.template;
    if (st.bg.overlay === 'card') {
      ctx.save(); ctx.fillStyle = dark ? 'rgba(0,0,0,0.5)' : 'rgba(255,255,255,0.82)';
      roundRect(ctx, 60, SAFE_TOP - 20, W - 120, H - SAFE_TOP - SAFE_BOTTOM + 40, 48); ctx.fill(); ctx.restore();
    }

    if (t === 'editorial') {
      var y = SAFE_TOP + 70 + L.coverY;
      if (L.showCover) { var cw = 400 * L.coverScale; y += drawCover(ctx, data.coverImg, cx - cw / 2, y, cw, data) + 78 * sp; }
      y += L.titleY;
      if (L.showTitle && data.title) y = block(ctx, data.title, { font: '800 64px "PH Inter"', color: strong, size: 64, lineH: 1.12, width: 900, cx: cx, y: y, align: 'center' }) + 4 * sp;
      if (L.showAuthor && data.author) y = block(ctx, data.author, { font: '400 42px "PH Inter"', color: sub, size: 42, lineH: 1.2, width: 900, cx: cx, y: y, align: 'center' }) + 40 * sp;
      if (L.divider) { ctx.fillStyle = dark ? 'rgba(255,255,255,0.45)' : 'rgba(0,0,0,0.35)'; ctx.fillRect(cx - 40, y + 10, 80, 3); y += 60 * sp; }
      if (L.quoteMark && text) { ctx.font = '800 120px "PH Newsreader"'; ctx.fillStyle = strong; ctx.textAlign = 'center'; ctx.fillText('“', cx, y + 100); y += 110 * sp; }
      y += st.textY;
      if (text) bottom = block(ctx, text, { font: mainFont, color: st.color, size: st.size, lineH: st.lineH, width: tw, cx: cx, y: y, align: st.align, ls: st.letter });
      else bottom = y;
      if (reflection) bottom = block(ctx, reflection, { font: fontStr(st, st.size * 0.62, { italic: false, bold: false }), color: sub, size: st.size * 0.62, lineH: 1.4, width: tw, cx: cx, y: bottom + 30 * sp, align: st.align });
      if (L.showPage && data.page) bottom = block(ctx, 'Page ' + data.page, { font: '600 30px "PH Inter"', color: sub, size: 30, lineH: 1.2, width: tw, cx: cx, y: bottom + 16, align: st.align });
    } else if (t === 'minimal') {
      var left = (W - tw) / 2, y2 = SAFE_TOP + 90 + st.textY;
      if (L.quoteMark) { ctx.font = '600 300px "PH Newsreader"'; ctx.fillStyle = strong; ctx.textAlign = 'left'; ctx.fillText('“', left - 10, y2 + 210); y2 += 230 * sp; }
      bottom = block(ctx, text || reflection, { font: mainFont, color: st.color, size: st.size, lineH: st.lineH, width: tw, cx: cx, y: y2, align: st.align, ls: st.letter });
      if (text && reflection) bottom = block(ctx, reflection, { font: fontStr(st, st.size * 0.55, { italic: true, bold: false }), color: sub, size: st.size * 0.55, lineH: 1.4, width: tw, cx: cx, y: bottom + 34 * sp, align: st.align });
      var ay = Math.max(bottom + 70 * sp, H - SAFE_BOTTOM - 150) + L.titleY;
      if (L.divider) { ctx.fillStyle = strong; ctx.fillRect(st.align === 'center' ? cx - 40 : st.align === 'right' ? left + tw - 80 : left, ay - 30, 80, 5); }
      if (L.showTitle && data.title) ay = block(ctx, data.title, { font: '800 44px "PH Inter"', color: strong, size: 44, lineH: 1.15, width: tw, cx: cx, y: ay, align: st.align });
      if (L.showAuthor && data.author) ay = block(ctx, data.author + (L.showPage && data.page ? ' · p. ' + data.page : ''), { font: '400 36px "PH Inter"', color: sub, size: 36, lineH: 1.2, width: tw, cx: cx, y: ay - 4, align: st.align });
      bottom = Math.max(bottom, ay);
    } else if (t === 'journal') {
      var lx = 110, ry = SAFE_TOP + 40;
      ctx.fillStyle = sub; ctx.font = '700 28px "PH Inter"'; drawLine(ctx, 'READING JOURNAL', lx, ry + 28, 'left', 6);
      ctx.textAlign = 'right'; ctx.font = '600 28px "PH Inter"'; ctx.fillText(new Date().toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' }), W - lx, ry + 28);
      ctx.fillStyle = dark ? 'rgba(255,255,255,0.3)' : 'rgba(0,0,0,0.2)'; ctx.fillRect(lx, ry + 56, W - 2 * lx, 2);
      ry += 100 + L.coverY;
      var ch = 0, cw2 = 230 * L.coverScale;
      if (L.showCover) ch = drawCover(ctx, data.coverImg, lx, ry, cw2, data);
      var tx = L.showCover ? lx + cw2 + 44 : lx, tW = W - tx - lx, ty = ry + 10 + L.titleY;
      if (L.showTitle && data.title) ty = block(ctx, data.title, { font: '700 52px "PH Newsreader"', color: strong, size: 52, lineH: 1.14, width: tW, cx: tx + tW / 2, y: ty, align: 'left' });
      if (L.showAuthor && data.author) ty = block(ctx, data.author, { font: '400 34px "PH Inter"', color: sub, size: 34, lineH: 1.2, width: tW, cx: tx + tW / 2, y: ty + 6, align: 'left' });
      if (L.showPage && data.page) ty = block(ctx, 'Page ' + data.page, { font: '600 28px "PH Inter"', color: sub, size: 28, lineH: 1.2, width: tW, cx: tx + tW / 2, y: ty + 8, align: 'left' });
      var y3 = Math.max(ry + ch, ty) + 70 * sp + st.textY, jw = Math.min(tw, W - 2 * lx - 40);
      if (text) {
        var top = y3;
        bottom = block(ctx, text, { font: mainFont, color: st.color, size: st.size, lineH: st.lineH, width: jw, cx: lx + 40 + jw / 2, y: y3, align: st.align, ls: st.letter });
        ctx.fillStyle = '#EDB953'; ctx.fillRect(lx, top + 8, 10, bottom - top - 10);
        y3 = bottom + 60 * sp;
      }
      if (reflection || !text) {
        ctx.fillStyle = sub; ctx.font = '700 26px "PH Inter"'; drawLine(ctx, 'MY THOUGHTS', lx, y3 + 26, 'left', 5);
        y3 += 50;
        var rs = 58, rlh = 1.32;
        ctx.font = '500 ' + rs + 'px "PH Caveat"';
        var rl = wrap(ctx, reflection || '', W - 2 * lx, 0);
        ctx.fillStyle = dark ? 'rgba(255,255,255,0.18)' : 'rgba(0,0,0,0.12)';
        var nLines = Math.max(rl.length, 3);
        for (var i = 0; i < nLines; i++) ctx.fillRect(lx, y3 + rs + i * rs * rlh + 14, W - 2 * lx, 2);
        bottom = block(ctx, reflection || '', { font: '500 ' + rs + 'px "PH Caveat"', color: st.color, size: rs, lineH: rlh, width: W - 2 * lx, cx: cx, y: y3, align: 'left' });
        bottom = Math.max(bottom, y3 + rs + (nLines - 1) * rs * rlh + 20);
      }
    } else if (t === 'cover') {
      var y4 = SAFE_TOP + 40 + L.coverY;
      if (L.showCover) { var cw3 = 600 * L.coverScale; y4 += drawCover(ctx, data.coverImg, cx - cw3 / 2, y4, cw3, data) + 70 * sp; }
      y4 += L.titleY;
      if (L.showTitle && data.title) y4 = block(ctx, data.title, { font: '800 60px "PH Inter"', color: strong, size: 60, lineH: 1.12, width: 900, cx: cx, y: y4, align: 'center' });
      if (L.showAuthor && data.author) y4 = block(ctx, data.author, { font: '400 38px "PH Inter"', color: sub, size: 38, lineH: 1.2, width: 900, cx: cx, y: y4 + 4, align: 'center' }) + 30 * sp;
      if (L.divider && (text || reflection)) { ctx.fillStyle = sub; ctx.fillRect(cx - 40, y4 + 6, 80, 3); y4 += 44 * sp; }
      bottom = block(ctx, text || reflection, { font: mainFont, color: st.color, size: st.size, lineH: st.lineH, width: tw, cx: cx, y: y4 + st.textY, align: st.align, ls: st.letter });
      if (text && reflection) bottom = block(ctx, reflection, { font: fontStr(st, st.size * 0.7, { italic: true }), color: sub, size: st.size * 0.7, lineH: 1.4, width: tw, cx: cx, y: bottom + 24, align: st.align });
    }

    PH.story.footer(ctx, dark);
    if (opts.guides) {
      ctx.save(); ctx.fillStyle = 'rgba(237,185,83,0.16)'; ctx.fillRect(0, 0, W, SAFE_TOP); ctx.fillRect(0, H - SAFE_BOTTOM, W, SAFE_BOTTOM);
      ctx.setLineDash([18, 14]); ctx.strokeStyle = 'rgba(237,185,83,0.9)'; ctx.lineWidth = 3;
      ctx.beginPath(); ctx.moveTo(0, SAFE_TOP); ctx.lineTo(W, SAFE_TOP); ctx.moveTo(0, H - SAFE_BOTTOM); ctx.lineTo(W, H - SAFE_BOTTOM); ctx.stroke(); ctx.restore();
    }
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    return { overflow: bottom > H - SAFE_BOTTOM + 4, bottom: bottom };
  }
  PH.storyRender = render; // exposed for tests

  /* ---------- editor ---------- */
  PH.closeStudio = function () {
    if (PH._studioClose) PH._studioClose();
    PH.$$('body > .studio, #sheet-layer > *').forEach(function (n) { n.parentNode.removeChild(n); });
    document.body.classList.remove('studio-open');
  };
  PH.routes.studio = function (ctx, el) {
    var q = ctx.q;
    if (!q.hl && !q.book) return chooser(el);
    el.innerHTML = PH.skeleton(1, 500);
    var srcKey = q.hl ? 'hl:' + q.hl : 'book:' + q.book;
    var openedAt = location.hash;
    var backTo = q.hl ? 'highlights' : 'book/' + encodeURIComponent(q.book);
    var data = { title: '', author: '', text: '', reflection: '', page: null, bookId: null, coverImg: null };
    var getSource = q.hl
      ? PH.load('highlights', 'highlights', 60000).then(function (d) {
        var h = d.items.filter(function (x) { return x.id === q.hl; })[0]; if (!h) throw new Error('Highlight not found');
        data.title = h.title; data.author = h.author || ''; data.text = h.text; data.reflection = ''; data.note = h.note || ''; data.page = h.page; data.bookId = h.bookId;
      })
      : PH.api('library/' + encodeURIComponent(q.book)).then(function (b) { data.title = b.title; data.author = b.author || ''; data.bookId = b.id; data.text = ''; });
    var fontsReady = Promise.all(Object.keys(FONTS).map(function (k) { var f = FONTS[k]; return Promise.all([document.fonts.load(f.reg + ' 40px "' + f.family + '"'), document.fonts.load(f.bold + ' 40px "' + f.family + '"'), f.italic ? document.fonts.load('italic ' + f.reg + ' 40px "' + f.family + '"') : null]); })).catch(function () {});
    Promise.all([getSource, fontsReady]).then(function () {
      var img = new Image();
      img.onload = function () { data.coverImg = img; start(); };
      img.onerror = function () { start(); };
      img.src = '/api/v1/library/' + encodeURIComponent(data.bookId) + '/cover';
    }).catch(function (e) { el.innerHTML = PH.errorBox(e); });

    function start() {
      var draft = PH.store.get('draft:' + srcKey, null);
      var st = draft && draft.st ? draft.st : autoFit(defaults('editorial'), data);
      if (draft) { data.text = draft.text != null ? draft.text : data.text; data.reflection = draft.reflection || ''; }
      if (st.bg.photo) { var pi = new Image(); pi.onload = function () { st.bg.img = pi; draw(); }; pi.src = st.bg.photo; }
      var hist = [], fut = [], tool = null, guides = true;
      // The user may have left while fonts/cover were loading: never open the editor over another page.
      if (location.hash !== openedAt) return;
      PH.closeStudio();
      document.body.classList.add('studio-open');
      var root = document.createElement('div'); root.className = 'studio';
      root.innerHTML = '<div class="bar-top"><button class="icon-btn" data-x aria-label="Close">' + icon('x') + '</button><span class="spacer"></span>' +
        '<button class="icon-btn" data-undo aria-label="Undo">' + icon('undo') + '</button><button class="icon-btn" data-redo aria-label="Redo">' + icon('redo') + '</button>' +
        '<button class="btn y sm" data-export>' + icon('share') + 'Export</button></div>' +
        '<div class="stage"><div class="warn" data-warn hidden>Text doesn’t fit the safe area. Make it smaller or shorter.</div><canvas width="1080" height="1920" data-c></canvas></div>' +
        '<div class="tools">' + [['template', 'layout', 'Template'], ['text', 'text', 'Text'], ['font', 'edit', 'Style'], ['bg', 'palette', 'Background'], ['layout', 'grid', 'Layout'], ['guides', 'phone', 'Safe zone']].map(function (t) {
          return '<button class="tool" data-tool="' + t[0] + '"><span class="c">' + icon(t[1]) + '</span>' + t[2] + '</button>'; }).join('') + '</div>';
      document.body.appendChild(root);
      var canvas = PH.$('[data-c]', root);
      // One exit path: the X button, Escape and any route change all close the overlay and leave the studio.
      // history.back() is not used: it can be a no-op (fresh tab, pairing redirect) or leave Pocket Hub entirely.
      PH._studioClose = function () {
        document.body.classList.remove('studio-open');
        if (root.parentNode) root.parentNode.removeChild(root);
        window.removeEventListener('hashchange', onHash);
        document.removeEventListener('keydown', onKey);
        PH._studioClose = null;
      };
      function onHash() { if (location.hash !== openedAt) PH.closeStudio(); }
      function onKey(e) { if (e.key === 'Escape' && !document.querySelector('#sheet-layer .sheet.open')) leave(); }
      function leave() { PH.closeStudio(); if (location.hash === '#/' + backTo) PH.route(); else PH.go(backTo); }
      window.addEventListener('hashchange', onHash);
      document.addEventListener('keydown', onKey);
      PH.$('[data-x]', root).onclick = leave;

      function snapshot() { var s = JSON.stringify(strip(st)); if (hist[hist.length - 1] !== s) { hist.push(s); if (hist.length > 60) hist.shift(); fut = []; } }
      function strip(s) { var c = JSON.parse(JSON.stringify(s, function (k, v) { return k === 'img' ? undefined : v; })); return c; }
      var persist = PH.debounce(function () {
        try { PH.store.set('draft:' + srcKey, { st: strip(st), text: data.text, reflection: data.reflection, at: Date.now() }); }
        catch (e) { var c = strip(st); c.bg.photo = null; PH.store.set('draft:' + srcKey, { st: c, text: data.text, reflection: data.reflection }); }
      }, 500);
      var commit = PH.debounce(snapshot, 350);
      function draw() {
        var r = render(canvas, st, data, { guides: guides });
        PH.$('[data-warn]', root).hidden = !r.overflow;
        persist(); commit();
      }
      PH.$('[data-undo]', root).onclick = function () { if (hist.length < 2) return; fut.push(hist.pop()); restore(hist[hist.length - 1]); };
      PH.$('[data-redo]', root).onclick = function () { if (!fut.length) return; var s = fut.pop(); hist.push(s); restore(s); };
      function restore(s) { var img = st.bg.img; st = JSON.parse(s); if (st.bg.photo && img) st.bg.img = img; render(canvas, st, data, { guides: guides }); persist(); }

      // drag photo to reposition
      var drag = null;
      canvas.addEventListener('pointerdown', function (e) { if (st.bg.type !== 'photo') return; drag = { x: e.clientX, y: e.clientY, bx: st.bg.x, by: st.bg.y, k: W / canvas.getBoundingClientRect().width }; canvas.setPointerCapture(e.pointerId); });
      canvas.addEventListener('pointermove', function (e) { if (!drag) return; st.bg.x = drag.bx + (e.clientX - drag.x) * drag.k; st.bg.y = drag.by + (e.clientY - drag.y) * drag.k; render(canvas, st, data, { guides: guides }); });
      canvas.addEventListener('pointerup', function () { if (drag) { drag = null; draw(); } });

      PH.$$('[data-tool]', root).forEach(function (b) { b.onclick = function () { openTool(b.getAttribute('data-tool')); }; });

      function ctl(label, val, min, max, step, key, fmt) {
        return '<div class="ctl"><div class="top"><span>' + label + '</span><span data-v="' + key + '">' + (fmt ? fmt(val) : val) + '</span></div><input type="range" min="' + min + '" max="' + max + '" step="' + step + '" value="' + val + '" data-r="' + key + '"></div>';
      }
      function setPath(path, v) { var o = st, ks = path.split('.'); for (var i = 0; i < ks.length - 1; i++) o = o[ks[i]]; o[ks[ks.length - 1]] = v; }
      function getPath(path) { var o = st; path.split('.').forEach(function (k) { o = o[k]; }); return o; }
      function toggle(label, key) { var on = getPath(key); return '<button class="menu-item" data-tg="' + key + '">' + label + '<span class="spacer"></span><span class="chip' + (on ? ' on' : '') + '" style="height:30px">' + (on ? 'On' : 'Off') + '</span></button>'; }
      function wireSheet(s, fmts) {
        PH.$$('[data-r]', s.el).forEach(function (r) { r.oninput = function () { var k = r.getAttribute('data-r'); setPath(k, parseFloat(r.value)); var v = PH.$('[data-v="' + k + '"]', s.el); if (v) v.textContent = fmts && fmts[k] ? fmts[k](parseFloat(r.value)) : r.value; draw(); }; });
        PH.$$('[data-tg]', s.el).forEach(function (b) { b.onclick = function () { var k = b.getAttribute('data-tg'); setPath(k, !getPath(k)); var c = PH.$('.chip', b); c.classList.toggle('on'); c.textContent = getPath(k) ? 'On' : 'Off'; draw(); }; });
      }
      var pct = function (v) { return Math.round(v * 100) + '%'; };

      function openTool(name) {
        if (name === 'guides') { guides = !guides; draw(); PH.toast(guides ? 'Safe zone shown (not exported)' : 'Safe zone hidden'); return; }
        var s;
        if (name === 'template') {
          s = PH.sheet('<h3>Template</h3><div class="tpl-grid">' + Object.keys(TEMPLATES).map(function (k) { return '<button class="tpl' + (st.template === k ? ' on' : '') + '" data-tpl="' + k + '"><canvas width="270" height="480"></canvas>' + TEMPLATES[k].label + '</button>'; }).join('') + '</div>' +
            '<button class="btn ghost block mt" data-reset>' + icon('reset') + 'Reset layout</button>');
          PH.$$('[data-tpl]', s.el).forEach(function (b) {
            var k = b.getAttribute('data-tpl'), d = autoFit(defaults(k), data); render(PH.$('canvas', b), d, data);
            b.onclick = function () { var keep = st.bg.type === 'photo' ? st.bg : null; st = autoFit(defaults(k), data); if (keep) st.bg = keep; draw(); s.close(); };
          });
          PH.$('[data-reset]', s.el).onclick = function () { var keep = st.bg.type === 'photo' ? st.bg : null; st = autoFit(defaults(st.template), data); if (keep) st.bg = keep; draw(); s.close(); PH.toast('Layout reset'); };
        }
        if (name === 'text') {
          s = PH.sheet('<h3>Text</h3>' +
            (q.hl ? '<label class="lab">Passage</label><textarea class="field" data-t="text" rows="5"></textarea><p class="faint" style="font-size:12px;margin:6px 4px 0">The passage you highlighted. Edit only if you want to.</p>' +
              '<label class="lab">Your reflection (optional)</label><textarea class="field" data-t="reflection" rows="3" placeholder="What this passage means to you"></textarea>' +
              (data.note ? '<button class="btn ghost sm mt" data-usenote>' + icon('note') + 'Use my KOReader note</button>' : '')
              : '<label class="lab">Your thoughts on this book</label><textarea class="field" data-t="text" rows="5" placeholder="A review, a takeaway, a recommendation… or nothing at all"></textarea>') +
            '<div class="mt">' + toggle('Show title', 'layout.showTitle') + toggle('Show author', 'layout.showAuthor') + (data.page ? toggle('Show page number', 'layout.showPage') : '') + '</div>');
          PH.$$('[data-t]', s.el).forEach(function (ta) { var k = ta.getAttribute('data-t'); ta.value = data[k] || ''; ta.oninput = function () { data[k] = ta.value; draw(); }; });
          var un = PH.$('[data-usenote]', s.el); if (un) un.onclick = function () { data.reflection = data.note; PH.$('[data-t="reflection"]', s.el).value = data.note; draw(); };
          wireSheet(s);
        }
        if (name === 'font') {
          s = PH.sheet('<h3>Style</h3>' + Object.keys(FONTS).map(function (k) { return '<button class="font-opt' + (st.font === k ? ' on' : '') + '" data-f="' + k + '" style="font-family:\'' + FONTS[k].family + '\'">' + FONTS[k].label + (st.font === k ? icon('check', ' style="width:20px"') : '') + '</button>'; }).join('') +
            '<div class="row mt" style="justify-content:space-between">' + ['left', 'center', 'right'].map(function (a) { return '<button class="chip' + (st.align === a ? ' on' : '') + '" data-al="' + a + '">' + a[0].toUpperCase() + a.slice(1) + '</button>'; }).join('') +
            '<button class="chip' + (st.bold ? ' on' : '') + '" data-b style="font-weight:800">B</button><button class="chip' + (st.italic ? ' on' : '') + '" data-i style="font-style:italic">I</button></div>' +
            '<label class="lab">Text colour</label><div class="swatches">' + TEXT_SW.map(function (c) { return '<button class="sw' + (st.color === c ? ' on' : '') + '" data-col="' + c + '" style="background:' + c + '" aria-label="' + c + '"></button>'; }).join('') +
            '<label class="sw" style="display:grid;place-items:center;background:conic-gradient(red,yellow,lime,cyan,blue,magenta,red)"><input type="color" data-colc value="' + st.color + '" style="opacity:0;width:1px;height:1px"></label></div>' +
            '<div class="mt">' + ctl('Size', st.size, 28, 110, 1, 'size') + ctl('Line spacing', st.lineH, 1, 2, 0.02, 'lineH') + ctl('Letter spacing', st.letter, -2, 12, 0.5, 'letter') + ctl('Text width', st.width, 500, 980, 10, 'width') + '</div>');
          PH.$$('[data-f]', s.el).forEach(function (b) { b.onclick = function () { st.font = b.getAttribute('data-f'); if (!FONTS[st.font].italic) st.italic = false; draw(); s.close(); openTool('font'); }; });
          PH.$$('[data-al]', s.el).forEach(function (b) { b.onclick = function () { st.align = b.getAttribute('data-al'); PH.$$('[data-al]', s.el).forEach(function (x) { x.classList.toggle('on', x === b); }); draw(); }; });
          PH.$('[data-b]', s.el).onclick = function (e) { st.bold = !st.bold; e.currentTarget.classList.toggle('on'); draw(); };
          PH.$('[data-i]', s.el).onclick = function (e) { st.italic = !st.italic; e.currentTarget.classList.toggle('on'); draw(); };
          PH.$$('[data-col]', s.el).forEach(function (b) { b.onclick = function () { st.color = b.getAttribute('data-col'); PH.$$('[data-col]', s.el).forEach(function (x) { x.classList.toggle('on', x === b); }); draw(); }; });
          PH.$('[data-colc]', s.el).oninput = function (e) { st.color = e.target.value; draw(); };
          wireSheet(s);
        }
        if (name === 'bg') {
          var b = st.bg;
          s = PH.sheet('<h3>Background</h3><div class="swatches">' + SWATCHES.map(function (c) { return '<button class="sw' + (b.type === 'color' && b.color === c ? ' on' : '') + '" data-bgc="' + c + '" style="background:' + c + '"></button>'; }).join('') +
            '<label class="sw" style="display:grid;place-items:center;background:conic-gradient(red,yellow,lime,cyan,blue,magenta,red)"><input type="color" data-bgcc value="' + (b.color || '#ffffff') + '" style="opacity:0;width:1px;height:1px"></label></div>' +
            '<div class="row mt wrap"><button class="btn ghost sm" data-photo>' + icon('image') + (b.type === 'photo' ? 'Change photo' : 'Use a photo') + '</button>' + (data.coverImg ? '<button class="btn ghost sm" data-coverbg>' + icon('book') + 'Blurred cover</button>' : '') + '</div>' +
            (b.type === 'photo' ? '<div class="row mt"><button class="chip' + (b.fit === 'cover' ? ' on' : '') + '" data-fit="cover">Fill</button><button class="chip' + (b.fit === 'contain' ? ' on' : '') + '" data-fit="contain">Fit</button><span class="faint" style="font-size:13px">Drag the preview to reposition</span></div>' +
              ctl('Zoom', b.zoom, 0.5, 3, 0.01, 'bg.zoom', pct) + ctl('Blur', b.blur, 0, 40, 1, 'bg.blur') : '') +
            (b.type !== 'color' ? ctl('Dim', b.dim, 0, 0.8, 0.01, 'bg.dim', pct) : '') +
            '<label class="lab">Readability</label><div class="row wrap">' + [['none', 'None'], ['light', 'Light fade'], ['dark', 'Dark fade'], ['card', 'Card']].map(function (o) { return '<button class="chip' + (b.overlay === o[0] ? ' on' : '') + '" data-ov="' + o[0] + '">' + o[1] + '</button>'; }).join('') + '</div>' +
            '<p class="faint" style="font-size:12px;margin-top:14px">Photos stay on this device. Nothing is uploaded.</p>');
          PH.$$('[data-bgc]', s.el).forEach(function (x) { x.onclick = function () { st.bg.type = 'color'; st.bg.color = x.getAttribute('data-bgc'); autoColor(); draw(); s.close(); openTool('bg'); }; });
          PH.$('[data-bgcc]', s.el).oninput = function (e) { st.bg.type = 'color'; st.bg.color = e.target.value; autoColor(); draw(); };
          PH.$('[data-photo]', s.el).onclick = function () {
            var inp = document.createElement('input'); inp.type = 'file'; inp.accept = 'image/*';
            inp.onchange = function () { var f = inp.files[0]; if (f) loadPhoto(f, function () { s.close(); openTool('bg'); }); };
            inp.click();
          };
          var cb = PH.$('[data-coverbg]', s.el); if (cb) cb.onclick = function () { st.bg.type = 'cover'; st.color = '#FFFFFF'; draw(); s.close(); openTool('bg'); };
          PH.$$('[data-fit]', s.el).forEach(function (x) { x.onclick = function () { st.bg.fit = x.getAttribute('data-fit'); PH.$$('[data-fit]', s.el).forEach(function (y) { y.classList.toggle('on', y === x); }); draw(); }; });
          PH.$$('[data-ov]', s.el).forEach(function (x) { x.onclick = function () { st.bg.overlay = x.getAttribute('data-ov'); PH.$$('[data-ov]', s.el).forEach(function (y) { y.classList.toggle('on', y === x); }); draw(); }; });
          wireSheet(s, { 'bg.zoom': pct, 'bg.dim': pct });
        }
        if (name === 'layout') {
          var L = st.layout;
          s = PH.sheet('<h3>Layout</h3>' + ctl('Cover size', L.coverScale, 0.5, 1.6, 0.01, 'layout.coverScale', pct) + ctl('Cover position', L.coverY, -200, 300, 2, 'layout.coverY') +
            ctl('Title position', L.titleY, -200, 300, 2, 'layout.titleY') + ctl('Text position', st.textY, -300, 400, 2, 'textY') + ctl('Spacing', L.spacing, 0.5, 1.8, 0.01, 'layout.spacing', pct) +
            toggle('Book cover', 'layout.showCover') + toggle('Divider', 'layout.divider') + toggle('Quote mark', 'layout.quoteMark'));
          wireSheet(s, { 'layout.coverScale': pct, 'layout.spacing': pct });
        }
      }
      function autoColor() { if (st.bg.type === 'color') st.color = lum(st.bg.color) < 0.45 ? '#FFFFFF' : (st.template === 'editorial' ? '#111111' : '#000000'); }
      function loadPhoto(f, done) {
        var url = URL.createObjectURL(f), im = new Image();
        im.onload = function () {
          var max = 1600, k = Math.min(1, max / Math.max(im.naturalWidth, im.naturalHeight));
          var c = document.createElement('canvas'); c.width = Math.round(im.naturalWidth * k); c.height = Math.round(im.naturalHeight * k);
          c.getContext('2d').drawImage(im, 0, 0, c.width, c.height); URL.revokeObjectURL(url);
          var dataUrl = c.toDataURL('image/jpeg', 0.86), small = new Image();
          small.onload = function () { st.bg = { type: 'photo', fit: 'cover', zoom: 1, x: 0, y: 0, blur: 0, dim: 0.15, overlay: st.bg.overlay || 'none', photo: dataUrl, img: small }; st.color = '#FFFFFF'; draw(); if (done) done(); };
          small.src = dataUrl;
        };
        im.onerror = function () { PH.toast('This photo format isn’t supported here'); };
        im.src = url;
      }

      PH.$('[data-export]', root).onclick = function () {
        var out = document.createElement('canvas'); out.width = W; out.height = H;
        var r = render(out, st, data, { guides: false });
        out.toBlob(function (blob) {
          if (!blob) return PH.toast('Could not create the image');
          var file = new File([blob], 'pocket-story.png', { type: 'image/png' });
          var url = URL.createObjectURL(blob);
          var canShare = navigator.canShare && navigator.canShare({ files: [file] });
          var s = PH.sheet('<h3>Your Story is ready</h3>' + (r.overflow ? '<div class="banner">' + icon('sparkle') + 'Some text sits outside Instagram’s safe area.</div>' : '') +
            '<img class="export-img" src="' + url + '" alt="Story image">' +
            '<div class="mt2" style="display:grid;gap:10px">' + (canShare ? '<button class="btn y block" data-share>' + icon('share') + 'Share to Instagram…</button>' : '') +
            '<a class="btn block' + (canShare ? ' ghost' : ' y') + '" href="' + url + '" download="pocket-story.png">' + icon('download') + 'Save image</a></div>' +
            '<p class="muted" style="font-size:14px;margin-top:16px">' + (canShare ? 'Choose Instagram in the share sheet, then Story.' :
              'On iPhone: press and hold the image above, choose <b>Save to Photos</b>, then open Instagram, tap <b>+</b> › <b>Story</b> and pick it.') +
            ' Pocket Hub never posts for you.</p>', { onClose: function () { setTimeout(function () { URL.revokeObjectURL(url); }, 1000); } });
          var sb = PH.$('[data-share]', s.el);
          if (sb) sb.onclick = function () { navigator.share({ files: [file], title: data.title }).catch(function () {}); };
        }, 'image/png');
      };
      autoColor.bind(null);
      draw();
      if (!draft && q.book) setTimeout(function () { if (root.parentNode) openTool('text'); }, 400);
    }
  };

  /* Global entry: choose a highlight or a book to start from. */
  function chooser(el) {
    el.innerHTML = '<h1 class="h-display">Share Studio</h1><p class="muted" style="margin:0 2px">Turn a highlight or a book into an Instagram Story.</p>' +
      '<div class="seg mt" data-tabs><button data-t="hl" class="on">Highlights</button><button data-t="book">Books</button></div><div data-list class="mt">' + PH.skeleton(3, 120) + '</div>';
    var list = PH.$('[data-list]', el);
    function show(t) {
      PH.$$('[data-t]', el).forEach(function (b) { b.classList.toggle('on', b.getAttribute('data-t') === t); });
      if (t === 'hl') PH.load('highlights', 'highlights', 60000).then(function (d) {
        var arr = d.items.filter(function (i) { return i.kind === 'highlight'; }).sort(function (a, b) { return (b.datetime || '').localeCompare(a.datetime || ''); }).slice(0, 60);
        list.innerHTML = arr.length ? '<div style="display:grid;gap:12px">' + arr.map(function (h) { return PH.quoteCard(h, { clamp: true }); }).join('') + '</div>' : '<div class="glass empty">No highlights yet. Try a book instead.</div>';
        PH.$$('[data-hl]', list).forEach(function (n) { n.onclick = function () { PH.go('studio?hl=' + n.getAttribute('data-hl')); }; });
      }).catch(function (e) { list.innerHTML = PH.errorBox(e); });
      else PH.load('library', 'library', 60000).then(function (d) {
        list.innerHTML = '<div class="lib-grid">' + d.books.slice(0, 60).map(function (b) { return '<a class="lib-item tap" href="#/studio?book=' + esc(b.id) + '">' + PH.cover(b) + '<div class="meta"><div class="tt">' + esc(b.title) + '</div><div class="au">' + esc(b.author || '') + '</div></div></a>'; }).join('') + '</div>';
      }).catch(function (e) { list.innerHTML = PH.errorBox(e); });
    }
    PH.$$('[data-t]', el).forEach(function (b) { b.onclick = function () { show(b.getAttribute('data-t')); }; });
    show('hl');
  }
})();
