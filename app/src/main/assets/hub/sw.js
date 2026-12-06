/* Pocket Hub service worker. Browsers only allow it on secure origins (https or localhost);
   on a plain http://<S4 address> page it is simply not registered. It caches the app shell only,
   never API data. */
const SHELL = 'pocket-hub-shell-v1';
const FILES = ['/', '/app.css', '/js/core.js', '/js/views.js', '/js/prod.js', '/js/files.js', '/js/studio.js', '/js/world.js', '/js/world.js', '/js/main.js',
  '/manifest.webmanifest', '/icons/apple-touch-icon.png', '/icons/icon-192.png', '/icons/favicon.svg'];
self.addEventListener('install', e => e.waitUntil(caches.open(SHELL).then(c => c.addAll(FILES)).then(() => self.skipWaiting())));
self.addEventListener('activate', e => e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== SHELL).map(k => caches.delete(k)))).then(() => self.clients.claim())));
self.addEventListener('fetch', e => {
  const u = new URL(e.request.url);
  if (e.request.method !== 'GET' || u.origin !== location.origin || u.pathname.startsWith('/api/')) return;
  e.respondWith(fetch(e.request).then(r => { const c = r.clone(); caches.open(SHELL).then(x => x.put(e.request, c)); return r; })
    .catch(() => caches.match(e.request).then(r => r || caches.match('/'))));
});
