package com.github.gezimos.inkos.pocket.hub

/**
 * The page served at "/": pairing, a status overview and upload. The full Companion Web replaces it in a
 * later release, on the same API. Palette: Yellow #EDB953, White, Black only.
 */
object HubPage {
    val HTML = """<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="theme-color" content="#EDB953">
<title>Pocket Hub</title>
<style>
:root{--y:#EDB953;--k:#000;--w:#fff}
*{box-sizing:border-box}
body{margin:0;background:var(--w);color:var(--k);font:16px/1.45 -apple-system,BlinkMacSystemFont,"Helvetica Neue",Helvetica,Arial,sans-serif;-webkit-text-size-adjust:100%}
header{background:var(--y);border-bottom:2px solid var(--k);padding:calc(env(safe-area-inset-top) + 14px) 20px 14px;display:flex;justify-content:space-between;align-items:baseline}
header h1{margin:0;font-size:22px;letter-spacing:-.02em}
header span{font-size:13px;font-weight:600}
main{max-width:640px;margin:0 auto;padding:20px}
h2{font-size:12px;letter-spacing:.14em;text-transform:uppercase;margin:28px 0 10px}
.card{border:2px solid var(--k);border-radius:14px;padding:16px;margin-bottom:12px}
.big{font-size:40px;font-weight:800;letter-spacing:-.03em;line-height:1}
.row{display:flex;gap:12px}.row>*{flex:1}
.muted{color:rgba(0,0,0,.6);font-size:14px}
input{font:inherit;font-size:28px;letter-spacing:.3em;text-align:center;width:100%;padding:12px;border:2px solid var(--k);border-radius:12px;background:var(--w)}
button,.btn{font:inherit;font-weight:700;background:var(--k);color:var(--w);border:2px solid var(--k);border-radius:999px;padding:12px 20px;cursor:pointer;display:inline-block}
button.alt{background:var(--w);color:var(--k)}
.bar{height:10px;border:2px solid var(--k);border-radius:6px;overflow:hidden}.bar i{display:block;height:100%;background:var(--k);width:0}
ul{list-style:none;margin:0;padding:0}li{display:flex;justify-content:space-between;gap:12px;padding:10px 0;border-bottom:1px solid rgba(0,0,0,.2)}
li a{color:var(--k);font-weight:600;word-break:break-word}
#err{color:var(--k);background:var(--y);border-radius:10px;padding:10px 12px;display:none;margin-top:12px;font-weight:600}
img.scene{width:100%;display:block;border-radius:10px}
[hidden]{display:none!important}
</style></head>
<body>
<header><h1>Pocket Hub</h1><span id="who">XTEINK S4</span></header>
<main>
<section id="pair" hidden>
  <h2>Pair this browser</h2>
  <div class="card">
    <p style="margin-top:0">Enter the 6-digit code shown on the S4 under Settings, Pocket Hub.</p>
    <form id="pf"><input id="code" inputmode="numeric" autocomplete="one-time-code" maxlength="7" placeholder="000000">
    <p><button type="submit">Pair</button></p></form>
  </div>
</section>
<section id="app" hidden>
  <h2>Today</h2>
  <div class="row">
    <div class="card"><div class="big" id="readToday">–</div><div class="muted">reading today</div></div>
    <div class="card"><div class="big" id="focusToday">–</div><div class="muted">focus today</div></div>
  </div>
  <h2>My progress</h2>
  <div class="card"><img class="scene" id="scene" alt="Reading world"><p style="margin-bottom:4px"><b id="stage">–</b></p>
    <div class="bar"><i id="stageBar"></i></div><p class="muted" id="toNext"></p></div>
  <h2>Send a book</h2>
  <div class="card">
    <input type="file" id="file" style="font-size:15px;letter-spacing:0;text-align:left;border:0;padding:0" accept=".epub,.pdf,.mobi,.azw3,.fb2,.txt,.cbz,.djvu,.md">
    <p><button id="send">Send to Books</button></p>
    <div class="bar"><i id="upBar"></i></div><p class="muted" id="upMsg"></p>
  </div>
  <h2>Books folder</h2>
  <div class="card"><ul id="books"></ul></div>
  <p><button class="alt" id="logout">Unpair this browser</button></p>
</section>
<div id="err"></div>
</main>
<script>
var H={'X-Pocket-Hub':'1','Content-Type':'application/json'};
function el(i){return document.getElementById(i)}
function err(m){var e=el('err');e.textContent=m||'';e.style.display=m?'block':'none'}
function api(p,o){o=o||{};o.credentials='same-origin';return fetch('/api/v1/'+p,o).then(function(r){return r.json().then(function(j){if(!r.ok)throw new Error(j.error||r.status);return j})})}
function hm(s){var m=Math.round(s/60);return m<60?m+'m':Math.floor(m/60)+'h '+(m%60)+'m'}
function kb(b){return b>1048576?(b/1048576).toFixed(1)+' MB':Math.max(1,Math.round(b/1024))+' KB'}
function pair(code){err('');return api('pair',{method:'POST',headers:H,body:JSON.stringify({code:code,name:navigator.platform||'Browser'})}).then(function(){history.replaceState(null,'','/');start()}).catch(function(e){err(e.message)})}
function start(){api('health').then(function(h){if(!h.authenticated){el('pair').hidden=false;el('app').hidden=true;var m=location.hash.match(/pair=([A-Za-z0-9_-]+)/);if(m)pair(m[1]);return}
 el('pair').hidden=true;el('app').hidden=false;load()})}
function load(){
 api('reading').then(function(r){el('readToday').textContent=r.today?hm(r.today.seconds):'–'}).catch(function(){});
 api('focus').then(function(f){el('focusToday').textContent=f.today.minutes+'m'}).catch(function(){});
 api('gamification').then(function(g){var r=g.reading;if(!r)return;el('stage').textContent=r.world+' · '+r.stageName;el('stageBar').style.width=Math.round(r.stageProgress*100)+'%';
  el('toNext').textContent=r.nextStageName?r.pointsToNext+' growth points to '+r.nextStageName.toLowerCase():'Fully grown';el('scene').src='/api/v1/gamification/scene.png?kind=reading&w=640&t='+Date.now()}).catch(function(){});
 api('device').then(function(d){el('who').textContent='S4 · '+(d.battery!=null?d.battery+'%':'')}).catch(function(){});
 api('files?dir=Books').then(function(l){var u=el('books');u.innerHTML='';l.entries.filter(function(e){return !e.dir}).forEach(function(e){var li=document.createElement('li');var a=document.createElement('a');
  a.textContent=e.name;a.href='/api/v1/files/download?dir=Books&path='+encodeURIComponent(e.name);var s=document.createElement('span');s.className='muted';s.textContent=kb(e.size);li.appendChild(a);li.appendChild(s);u.appendChild(li)});
  if(!u.children.length){u.innerHTML='<li class="muted">Empty</li>'}}).catch(function(){});
}
el('pf').onsubmit=function(e){e.preventDefault();pair(el('code').value.replace(/\D/g,''))};
el('send').onclick=function(){var f=el('file').files[0];if(!f){err('Choose a file first.');return}err('');
 var x=new XMLHttpRequest();x.open('POST','/api/v1/files/upload?dir=Books&name='+encodeURIComponent(f.name));x.setRequestHeader('X-Pocket-Hub','1');
 x.upload.onprogress=function(e){if(e.lengthComputable){el('upBar').style.width=Math.round(e.loaded/e.total*100)+'%';el('upMsg').textContent=kb(e.loaded)+' of '+kb(e.total)}};
 x.onload=function(){var j={};try{j=JSON.parse(x.responseText)}catch(_){}if(x.status>=400){err(j.error||'Upload failed');el('upBar').style.width='0'}else{el('upMsg').textContent=j.status==='duplicate'?'Already on the S4.':'Saved as '+j.name;load()}};
 x.onerror=function(){err('Connection lost. Check that the S4 is on Wi-Fi and Pocket Hub is on.')};x.send(f)};
el('logout').onclick=function(){api('session',{method:'DELETE',headers:H}).then(start).catch(start)};
start();
</script>
</body></html>"""
}
