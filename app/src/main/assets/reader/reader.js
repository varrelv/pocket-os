/*
 * Pocket Reader page engine. Runs inside each chapter document.
 * - Paginates with CSS columns (one column = one screen), no animation.
 * - Positions are KOReader/crengine xpointers: /body/DocFragment[N]/body/<path>/text()[k].offset
 *   (element index among same-name siblings, [n] only when there is more than one; offsets in collapsed-space
 *   code points). Reading-aid wrappers (<pk-*>) are invisible to the path maths, so aids never move positions.
 * - Highlights are drawn as an overlay; the book's DOM is never rewritten for them.
 */
(function () {
  'use strict';
  var B = window.PocketBridge;
  var P = window.Pocket = {};
  var S = { frag: 1, page: 0, pages: 1, W: 0, H: 0, settings: {}, annotations: [], ready: false };
  var html = document.documentElement;

  function log(m) { try { B && B.log(String(m)); } catch (e) {} }

  // ---------------------------------------------------------------- layout
  function scroller() { return document.scrollingElement || html; }

  function measure() {
    S.W = window.innerWidth; S.H = window.innerHeight;
    var sc = scroller();
    S.pages = Math.max(1, Math.round((sc.scrollWidth) / S.W));
    if (sc.scrollWidth - S.pages * S.W > S.W / 4) S.pages++;
  }

  function show(p) {
    S.page = Math.max(0, Math.min(p, S.pages - 1));
    scroller().scrollLeft = S.page * S.W;
    report();
  }

  function report() {
    if (!B) return;
    B.onPage(JSON.stringify({ page: S.page, pages: S.pages, xp: positionXp(), frag: S.frag }));
  }

  P.next = function () { if (S.page < S.pages - 1) show(S.page + 1); else B.onEdge(1); };
  P.prev = function () { if (S.page > 0) show(S.page - 1); else B.onEdge(-1); };
  P.goPage = function (p) { show(p); };
  P.goFraction = function (f) { show(Math.floor(Math.max(0, Math.min(0.9999, f)) * S.pages)); };
  P.goEnd = function () { show(S.pages - 1); };
  P.goAnchor = function (id) {
    var el = document.getElementById(id) || document.getElementsByName(id)[0];
    if (el) show(pageOfNode(el, 0)); else show(0);
  };
  P.goXp = function (xp) { var r = resolveXp(xp); show(r ? pageOfNode(r.node, r.offset) : 0); };

  // ---------------------------------------------------------------- settings -> CSS
  function css(s) {
    var m = s.margin, mt = s.marginTop;
    var out = [];
    out.push('html{height:100vh!important;width:100vw!important;margin:0!important;box-sizing:border-box!important;');
    out.push('padding:' + mt + 'px ' + m + 'px!important;overflow:hidden!important;');
    out.push('column-width:calc(100vw - ' + (2 * m) + 'px)!important;column-gap:' + (2 * m) + 'px!important;column-fill:auto!important;');
    out.push('font-size:' + s.fontSize + 'px!important;-webkit-text-size-adjust:none!important;}');
    out.push('body{margin:0!important;padding:0!important;max-width:none!important;width:auto!important;height:auto!important;background:transparent!important;}');
    out.push('img,svg,video{max-width:100%!important;max-height:calc(100vh - ' + (2 * mt + 4) + 'px)!important;object-fit:contain;break-inside:avoid;}');
    out.push('table{max-width:100%!important;font-size:0.9em;border-collapse:collapse;} td,th{padding:2px 4px;}');
    out.push('pre{white-space:pre-wrap!important;}');
    out.push('a{color:inherit;}');
    var fam = s.fontFamily;
    var sel = 'body,body p,body div,body li,body span,body td,body blockquote,body dd,body dt';
    if (fam && fam !== 'book') out.push(sel + '{font-family:' + fam + '!important;}');
    if (s.lineHeight && s.lineHeight !== 'book') out.push(sel + ',body h1,body h2,body h3,body h4{line-height:' + s.lineHeight + '!important;}');
    if (s.align === 'justify') out.push('body p,body div,body li{text-align:justify!important;}');
    if (s.align === 'left') out.push('body p,body div,body li{text-align:left!important;}');
    if (s.wordSpacing) out.push('body{word-spacing:' + (s.wordSpacing * 0.06) + 'em!important;}');
    if (s.letterSpacing) out.push('body{letter-spacing:' + (s.letterSpacing * 0.012) + 'em!important;}');
    if (s.paraSpacing && s.paraSpacing !== 'book') out.push('body p{margin-top:0!important;margin-bottom:' + s.paraSpacing + 'em!important;}');
    if (s.indent) out.push('body p+p{text-indent:1.4em!important;}');
    if (s.weight === 'medium') out.push('body{font-weight:500;-webkit-text-stroke:0.25px currentColor;}');
    if (s.weight === 'bold') out.push('body{font-weight:600;-webkit-text-stroke:0.45px currentColor;}');
    var ink = s.theme === 'dark' ? '#fff' : (s.darkness === 'normal' ? '#222' : '#000');
    var paper = s.theme === 'dark' ? '#000' : '#fff';
    out.push('html,body{color:' + ink + '!important;background:' + paper + '!important;}');
    if (!s.publisher) out.push('body *{color:inherit!important;background-color:transparent!important;}');
    if (s.darkness === 'darker') out.push('body{-webkit-text-stroke:0.35px currentColor;}');
    if (s.hyphenate) out.push('body,body p{-webkit-hyphens:auto!important;hyphens:auto!important;}');
    else out.push('body,body p{-webkit-hyphens:manual!important;hyphens:manual!important;}');
    if (s.images === 'gray') out.push('img,svg image{filter:grayscale(1);}');
    if (s.images === 'bw') out.push('img,svg image{filter:grayscale(1) contrast(3);}');
    if (s.images === 'hide' || s.images === 'placeholder') out.push('img,svg{display:none!important;}');
    if (s.theme === 'dark') out.push('img{filter:invert(1) grayscale(1);}');
    if (s.ruled) {
      var shade = s.ruled === 'dark' ? '#666' : (s.ruled === 'medium' ? '#999' : '#ccc');
      var lh = (s.lineHeight && s.lineHeight !== 'book') ? s.lineHeight : 1.5;
      out.push('body p,body li{background-image:linear-gradient(to bottom,transparent calc(' + lh + 'em - 1px),' + shade + ' calc(' + lh + 'em - 1px),' + shade + ' ' + lh + 'em)!important;background-size:100% ' + lh + 'em!important;line-height:' + lh + '!important;}');
    }
    out.push('pk-b{font-weight:bold;} pk-d::before{content:"\\00B7";opacity:.55;margin:0 .05em;} pk-alt{display:block;font-style:italic;border:1px dashed #888;padding:2px 4px;margin:4px 0;}');
    out.push('pk-hl{position:absolute;pointer-events:none;z-index:2;} pk-hl.l{background:rgba(0,0,0,.16);} pk-hl.u{border-bottom:2px solid #000;} pk-hl.s{background:rgba(0,0,0,.30);}');
    out.push('pk-hl.x{border-bottom:1px solid #000;} pk-sel{position:absolute;pointer-events:none;outline:2px solid #000;}');
    (s.userFonts || []).forEach(function (f) { out.push('@font-face{font-family:"' + f.name + '";src:url("' + f.url + '");}'); });
    return out.join('\n');
  }

  P.apply = function (json) {
    S.settings = JSON.parse(json);
    var st = document.getElementById('pk-user');
    if (!st) { st = document.createElement('style'); st.id = 'pk-user'; (document.head || html).appendChild(st); }
    st.textContent = css(S.settings);
    if (S.settings.lang && !html.getAttribute('lang')) html.setAttribute('lang', S.settings.lang);
    aids(S.settings);
    placeholders(S.settings.images === 'placeholder');
  };

  // ---------------------------------------------------------------- reading aids (wrapped text, path-neutral)
  var SKIP = { SCRIPT: 1, STYLE: 1, PRE: 1, CODE: 1, svg: 1, SVG: 1 };
  function unwrapAids() {
    var ws = document.querySelectorAll('pk-t');
    for (var i = 0; i < ws.length; i++) { var w = ws[i]; w.parentNode.replaceChild(document.createTextNode(w.getAttribute('data-o')), w); }
  }

  function aids(s) {
    unwrapAids();
    var bold = s.bionic ? s.bionic : (s.focus ? 0.5 : 0);
    if (!bold && !s.guideDots) return;
    var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
    var list = [], n;
    while ((n = walker.nextNode())) {
      if (!/\S/.test(n.nodeValue)) continue;
      var p = n.parentNode, skip = false;
      while (p && p !== document.body) { if (SKIP[p.nodeName] || (p.localName && p.localName.indexOf('pk-') === 0)) { skip = true; break; } p = p.parentNode; }
      if (!skip) list.push(n);
    }
    list.forEach(function (t) {
      var text = t.nodeValue, w = document.createElement('pk-t');
      w.setAttribute('data-o', text);
      var re = /(\s+)|([^\s]+)/g, m;
      while ((m = re.exec(text))) {
        if (m[1]) {
          if (s.guideDots && m.index > 0 && re.lastIndex < text.length) w.appendChild(document.createElement('pk-d'));
          w.appendChild(document.createTextNode(m[1]));
        } else {
          var word = m[2], letters = word.replace(/[^\p{L}\p{N}]/gu, '').length;
          var k = bold ? Math.max(1, Math.round(letters * bold)) : 0;
          if (k > 0 && letters > 1) {
            // Bold the first k letters (punctuation stays with the plain part).
            var i = 0, seen = 0;
            while (i < word.length && seen < k) { if (/[\p{L}\p{N}]/u.test(word[i])) seen++; i++; }
            var b = document.createElement('pk-b'); b.appendChild(document.createTextNode(word.slice(0, i)));
            w.appendChild(b);
            if (i < word.length) w.appendChild(document.createTextNode(word.slice(i)));
          } else w.appendChild(document.createTextNode(word));
        }
      }
      t.parentNode.replaceChild(w, t);
    });
  }

  function placeholders(on) {
    var old = document.querySelectorAll('pk-alt');
    for (var i = 0; i < old.length; i++) old[i].parentNode.removeChild(old[i]);
    if (!on) return;
    var imgs = document.querySelectorAll('img');
    for (var j = 0; j < imgs.length; j++) {
      var a = document.createElement('pk-alt');
      a.textContent = '[' + (imgs[j].getAttribute('alt') || 'Image') + ']';
      imgs[j].parentNode.insertBefore(a, imgs[j].nextSibling);
    }
  }

  // ---------------------------------------------------------------- xpointers
  function isOurs(n) { return n.nodeType === 1 && n.localName && n.localName.indexOf('pk-') === 0 && n.localName !== 'pk-t'; }
  function isWrap(n) { return n.nodeType === 1 && n.localName === 'pk-t'; }
  function logicalText(n) { return isWrap(n) ? n.getAttribute('data-o') : n.nodeValue; }

  /** Text children crengine keeps: non-blank text, and blank text in mixed content. */
  function textKids(parent) {
    var kids = parent.childNodes, out = [], mixed = false, i;
    for (i = 0; i < kids.length; i++) {
      var k = kids[i];
      if ((k.nodeType === 3 || isWrap(k)) && /\S/.test(logicalText(k))) { mixed = true; break; }
    }
    for (i = 0; i < kids.length; i++) {
      var c = kids[i];
      if (c.nodeType === 3 || isWrap(c)) { if (mixed || /\S/.test(logicalText(c))) out.push(c); }
    }
    return out;
  }
  function elemKids(parent, name) {
    var out = [], kids = parent.childNodes;
    for (var i = 0; i < kids.length; i++) {
      var c = kids[i];
      if (c.nodeType === 1 && !isWrap(c) && !isOurs(c) && (!name || c.localName.toLowerCase() === name)) out.push(c);
    }
    return out;
  }

  function cpLen(s) { var n = 0; for (var i = 0; i < s.length; i++) { var c = s.charCodeAt(i); if (c < 0xD800 || c > 0xDBFF) n++; } return n; }
  /** UTF-16 offset in raw text -> crengine offset (code points, whitespace runs collapsed). */
  function toCr(text, off) { return cpLen(text.slice(0, off).replace(/\s+/g, ' ')); }
  function fromCr(text, cr) {
    var i = 0, n = 0;
    while (i < text.length && n < cr) {
      if (/\s/.test(text[i])) { while (i < text.length && /\s/.test(text[i])) i++; n++; continue; }
      var c = text.charCodeAt(i); i += (c >= 0xD800 && c <= 0xDBFF) ? 2 : 1; n++;
    }
    return i;
  }

  /** Normalise a DOM point to (logical node, raw offset) where logical is a text node or a pk-t wrapper. */
  function logical(node, off) {
    if (node.nodeType === 3) {
      var p = node.parentNode, w = null;
      if (isWrap(p)) w = p; else if (p && p.parentNode && isWrap(p.parentNode)) w = p.parentNode;
      if (!w && p && isOurs(p)) return { node: p, off: -2 }; // inside pk-alt etc.: not book text
      if (!w) return { node: node, off: off };
      var sum = 0, walker = document.createTreeWalker(w, NodeFilter.SHOW_TEXT, null, false), t;
      while ((t = walker.nextNode())) { if (t === node) return { node: w, off: sum + off }; sum += t.nodeValue.length; }
      return { node: w, off: sum };
    }
    if (isOurs(node)) return logical(node.parentNode, 0);
    return { node: node, off: -1 };
  }

  function pathTo(el) {
    var segs = [];
    while (el && el !== document.body && el !== html) {
      var name = el.localName.toLowerCase();
      var sibs = elemKids(el.parentNode, name);
      segs.unshift(sibs.length > 1 ? name + '[' + (sibs.indexOf(el) + 1) + ']' : name);
      el = el.parentNode;
    }
    return '/body/DocFragment[' + S.frag + ']/body' + (segs.length ? '/' + segs.join('/') : '');
  }

  function xpOf(node, off) {
    var L = logical(node, off);
    if (L.off === -2) return pathTo(L.node.parentNode);
    if (L.off < 0) { // element: point at its first book text if any
      var tw = document.createTreeWalker(L.node, NodeFilter.SHOW_TEXT, null, false), t;
      while ((t = tw.nextNode())) {
        if (!/\S/.test(t.nodeValue)) continue;
        var q = t.parentNode, foreign = false;
        while (q && q !== L.node) { if (isOurs(q) && !(q.parentNode && isWrap(q.parentNode))) { foreign = true; break; } q = q.parentNode; }
        if (!foreign) return xpOf(t, 0);
      }
      return pathTo(L.node);
    }
    var parent = L.node.parentNode;
    var tk = textKids(parent), idx = tk.indexOf(L.node) + 1;
    var seg = 'text()' + (tk.length > 1 ? '[' + Math.max(1, idx) + ']' : '');
    return pathTo(parent) + '/' + seg + '.' + toCr(logicalText(L.node), L.off);
  }
  P.xpOf = xpOf;

  function resolveXp(xp) {
    if (!xp) return null;
    var m = /^\/body\/DocFragment\[(\d+)\](.*)$/.exec(xp);
    if (!m) return null;
    var rest = m[2], off = 0, om = /\.(\d+)$/.exec(rest);
    if (om) { off = parseInt(om[1], 10); rest = rest.slice(0, om.index); }
    var segs = rest.split('/').filter(function (x) { return x; });
    var node = document.body;
    if (segs[0] === 'body') segs.shift();
    for (var i = 0; i < segs.length; i++) {
      var sm = /^([^\[]+)(?:\[(\d+)\])?$/.exec(segs[i]); if (!sm) break;
      var name = sm[1].toLowerCase(), k = sm[2] ? parseInt(sm[2], 10) : 1, next;
      if (name === 'text()') next = textKids(node)[k - 1];
      else next = elemKids(node, name)[k - 1];
      if (!next) { off = 0; break; }
      node = next;
    }
    if (node.nodeType === 3 || isWrap(node)) {
      var raw = fromCr(logicalText(node), off);
      if (isWrap(node)) {
        var tw = document.createTreeWalker(node, NodeFilter.SHOW_TEXT, null, false), t, sum = 0;
        var lastT = null;
        while ((t = tw.nextNode())) { if (sum + t.nodeValue.length > raw) return { node: t, offset: raw - sum }; sum += t.nodeValue.length; lastT = t; }
        return lastT ? { node: lastT, offset: lastT.nodeValue.length } : { node: node, offset: 0 };
      }
      return { node: node, offset: Math.min(raw, node.nodeValue.length) };
    }
    return { node: node, offset: 0 };
  }
  P.resolveXp = resolveXp;

  function rectOf(node, offset) {
    try {
      if (node.nodeType === 3) {
        var r = document.createRange(), len = node.nodeValue.length;
        r.setStart(node, Math.min(offset, len)); r.setEnd(node, Math.min(offset + 1, len));
        var rs = r.getClientRects(); if (rs.length) return rs[0];
        return node.parentNode.getBoundingClientRect();
      }
      return node.getBoundingClientRect();
    } catch (e) { return null; }
  }
  function pageOfNode(node, offset) {
    var r = rectOf(node, offset); if (!r) return 0;
    var x = r.left + scroller().scrollLeft;
    return Math.max(0, Math.min(S.pages - 1, Math.floor((x + 1) / S.W)));
  }

  /** First readable position on the current page. */
  function positionXp() {
    var m = S.settings.margin || 0, mt = S.settings.marginTop || 0;
    for (var y = mt + 2; y < S.H - mt; y += 14) {
      for (var x = m + 2; x < Math.min(S.W - m, m + 60); x += 20) {
        var r = document.caretRangeFromPoint ? document.caretRangeFromPoint(x, y) : null;
        if (r && r.startContainer && document.body.contains(r.startContainer)) {
          var n = r.startContainer;
          if (n.nodeType === 3 && /\S/.test(n.nodeValue)) {
            var rr = rectOf(n, r.startOffset);
            if (rr && rr.left >= -2 && rr.left < S.W) return xpOf(n, r.startOffset);
          }
        }
      }
    }
    // Image-only or empty page: the first element that starts on this page.
    var all = document.body.getElementsByTagName('*');
    for (var i = 0; i < all.length; i++) {
      if (isOurs(all[i]) || isWrap(all[i])) continue;
      var b = all[i].getBoundingClientRect();
      if (b.width > 0 && b.left >= 0 && b.left < S.W) return xpOf(all[i], 0);
    }
    return '/body/DocFragment[' + S.frag + ']/body';
  }
  P.position = function () { return positionXp(); };

  /** Page of each xpointer in this chapter (-1 when not here), for bookmark marks and the annotation list. */
  P.pagesOf = function (json) {
    return JSON.stringify(JSON.parse(json).map(function (xp) {
      var m = /^\/body\/DocFragment\[(\d+)\]/.exec(xp || '');
      if (!m || parseInt(m[1], 10) !== S.frag) return -1;
      var r = resolveXp(xp); return r ? pageOfNode(r.node, r.offset) : -1;
    }));
  };

  // ---------------------------------------------------------------- selection & highlights
  P.selection = function () {
    var sel = window.getSelection();
    if (!sel || sel.rangeCount === 0 || sel.isCollapsed) return '';
    var r = sel.getRangeAt(0);
    var text = sel.toString().replace(/\s+/g, ' ').trim();
    var endNode = r.endContainer, endOff = r.endOffset;
    return JSON.stringify({ pos0: xpOf(r.startContainer, r.startOffset), pos1: xpOf(endNode, endOff), text: text });
  };
  P.clearSelection = function () { var s = window.getSelection(); if (s) s.removeAllRanges(); };
  P.selectedWord = function () { var s = window.getSelection(); return s ? s.toString().trim() : ''; };

  function overlay() {
    var o = document.getElementById('pk-overlay');
    if (!o) { o = document.createElement('pk-overlay'); o.id = 'pk-overlay'; html.appendChild(o); }
    return o;
  }
  P.annotations = function (json) { S.annotations = JSON.parse(json || '[]'); drawAnnotations(); };
  function drawAnnotations() {
    var o = overlay(); o.innerHTML = '';
    var sl = scroller().scrollLeft, st = scroller().scrollTop;
    S.annotations.forEach(function (a) {
      if (!a.pos0 || !a.pos1) return;
      var m = /^\/body\/DocFragment\[(\d+)\]/.exec(a.pos0);
      if (!m || parseInt(m[1], 10) !== S.frag) return;
      var s0 = resolveXp(a.pos0), s1 = resolveXp(a.pos1);
      if (!s0 || !s1) return;
      try {
        var r = document.createRange();
        r.setStart(s0.node, s0.offset); r.setEnd(s1.node, s1.offset);
        var rects = r.getClientRects();
        var cls = a.drawer === 'underscore' ? 'u' : (a.drawer === 'strikeout' ? 's' : (a.drawer === 'invert' ? 's' : 'l'));
        for (var i = 0; i < rects.length; i++) {
          var q = rects[i]; if (q.width < 1) continue;
          var d = document.createElement('pk-hl'); d.className = cls;
          d.style.left = (q.left + sl) + 'px'; d.style.top = (q.top + st) + 'px';
          d.style.width = q.width + 'px'; d.style.height = q.height + 'px';
          o.appendChild(d);
        }
        if (a.note) {
          var last = rects[rects.length - 1];
          if (last) { var n = document.createElement('pk-hl'); n.className = 'x'; n.style.left = (last.right + sl - 6) + 'px'; n.style.top = (last.top + st) + 'px'; n.style.width = '6px'; n.style.height = '6px'; o.appendChild(n); }
        }
      } catch (e) { log('highlight ' + e); }
    });
  }

  /** Highlight under a tap point, if any (index into the list given to annotations()). */
  P.annotationAt = function (x, y) {
    var c = document.caretRangeFromPoint ? document.caretRangeFromPoint(x, y) : null;
    if (!c) return -1;
    for (var i = 0; i < S.annotations.length; i++) {
      var a = S.annotations[i]; if (!a.pos0 || !a.pos1) continue;
      var s0 = resolveXp(a.pos0), s1 = resolveXp(a.pos1); if (!s0 || !s1) continue;
      try {
        var r = document.createRange(); r.setStart(s0.node, s0.offset); r.setEnd(s1.node, s1.offset);
        if (r.comparePoint(c.startContainer, c.startOffset) === 0) return i;
      } catch (e) {}
    }
    return -1;
  };

  // ---------------------------------------------------------------- links, taps
  document.addEventListener('click', function (e) {
    var a = e.target.closest ? e.target.closest('a[href]') : null;
    var sel = window.getSelection();
    if (sel && !sel.isCollapsed) return;
    if (a) {
      e.preventDefault();
      var href = a.getAttribute('href'), note = '', type = a.getAttribute('epub:type') || a.getAttributeNS('http://www.idpf.org/2007/ops', 'type') || '';
      if (href.charAt(0) === '#') {
        var t = document.getElementById(href.slice(1));
        if (t) {
          var tt = (t.getAttribute('epub:type') || t.getAttributeNS('http://www.idpf.org/2007/ops', 'type') || '') + ' ' + t.className;
          var txt = (t.textContent || '').trim();
          if (/noteref/.test(type) || /footnote|endnote|rearnote|note/.test(tt) || (txt.length < 1200 && /^\W*\d+\W*$/.test((a.textContent || '').trim()))) note = txt;
        }
      }
      B.onLink(href, note, /noteref/.test(type));
      return;
    }
    B.onTap(e.clientX / S.W, e.clientY / S.H, e.clientX, e.clientY);
  }, true);

  // ---------------------------------------------------------------- start
  P.start = function (json) {
    var o = JSON.parse(json);
    S.frag = o.frag;
    P.apply(JSON.stringify(o.settings));
    var go = function () {
      measure();
      if (o.annotations) S.annotations = o.annotations;
      if (o.xp) P.goXp(o.xp);
      else if (o.anchor) P.goAnchor(o.anchor);
      else if (o.end) P.goEnd();
      else if (o.fraction != null) P.goFraction(o.fraction);
      else show(0);
      drawAnnotations();
      S.ready = true;
      B.onReady(JSON.stringify({ pages: S.pages, page: S.page, xml: !document.querySelector('parsererror') }));
    };
    var imgs = Array.prototype.slice.call(document.images).filter(function (i) { return !i.complete; });
    var pending = imgs.length, done = false;
    var finish = function () { if (done) return; done = true; requestAnimationFrame(function () { requestAnimationFrame(go); }); };
    var fontsReady = (document.fonts && document.fonts.ready) ? document.fonts.ready : Promise.resolve();
    fontsReady.then(function () {
      if (!pending) finish();
      imgs.forEach(function (i) { var f = function () { if (--pending <= 0) finish(); }; i.addEventListener('load', f); i.addEventListener('error', f); });
      setTimeout(finish, 1500);
    });
  };

  /** Re-layout after a settings change, keeping the reading position. */
  P.relayout = function (json) {
    var xp = positionXp();
    P.apply(json);
    requestAnimationFrame(function () { requestAnimationFrame(function () { measure(); P.goXp(xp); drawAnnotations(); B.onReady(JSON.stringify({ pages: S.pages, page: S.page, xml: true })); }); });
  };

  window.addEventListener('resize', function () { if (!S.ready) return; var xp = positionXp(); measure(); P.goXp(xp); drawAnnotations(); });

  /** Plain text of the current page (for dictionary context / search). */
  P.chapterText = function () { return document.body ? document.body.innerText : ''; };
  P.find = function (q) {
    q = q.toLowerCase();
    var tw = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false), t, hits = [];
    while ((t = tw.nextNode()) && hits.length < 50) {
      var i = t.nodeValue.toLowerCase().indexOf(q);
      if (i >= 0) hits.push({ xp: xpOf(t, i), text: t.nodeValue.slice(Math.max(0, i - 30), i + q.length + 50).replace(/\s+/g, ' ') });
    }
    return JSON.stringify(hits);
  };
})();
