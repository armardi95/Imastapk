// Imast: сохраняет последнюю версию страницы, чтобы приложение работало без интернета
const CACHE = 'imast-v1';
self.addEventListener('install', e => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()));
self.addEventListener('fetch', e => {
  if (e.request.method !== 'GET' || new URL(e.request.url).origin !== location.origin) return;
  e.respondWith(
    fetch(e.request).then(r => {
      // 08.12.2026: в кэш — только успешные ответы. Ошибку сервера (404, 503…) не запоминаем,
      // а если сохранённая версия есть — показываем её вместо ошибки.
      if (r.ok) {
        const copy = r.clone();
        caches.open(CACHE).then(c => c.put(e.request, copy));
        return r;
      }
      return caches.match(e.request).then(m => m || r);
    }).catch(() => caches.match(e.request).then(m => m || caches.match('./')))
  );
});
