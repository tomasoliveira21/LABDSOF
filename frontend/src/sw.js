// Vite supplies the offline document and this build's hashed JS and CSS.
// Never cache a navigation response, an API request, a token or a user upload.
self.addEventListener("install", event => {
  event.waitUntil(caches.open(shell).then(cache => cache.addAll(assets)));
});

self.addEventListener("activate", event => {
  event.waitUntil((async () => {
    for (const key of await caches.keys()) {
      if (key.startsWith("farol-shell-") && key !== shell) await caches.delete(key);
    }
    await self.clients.claim();
  })());
});

self.addEventListener("fetch", event => {
  const request = event.request;
  const url = new URL(request.url);
  if (request.method !== "GET" || url.origin !== self.location.origin) return;
  if (request.mode === "navigate" && (url.pathname === "/" || url.pathname.startsWith("/events/"))) {
    event.respondWith(fetch(request, { signal: AbortSignal.timeout(10_000) }).then(response => {
      if (response.status >= 500) throw new Error("Navigation unavailable");
      return response;
    }).catch(() => new Response(documentHtml, {
      headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" },
    })));
  } else if (assets.includes(url.pathname) && !url.search) {
    event.respondWith(caches.open(shell).then(cache => cache.match(request)).then(hit => hit || fetch(request)));
  }
});
