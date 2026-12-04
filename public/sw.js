const CACHE = "nexa-ai-shell-v5";
// Scope-relative so the same worker works at /NEXA-AI/ on Pages and at the root.
const BASE = new URL("./", self.location.href).pathname;
const SHELL = [BASE, BASE + "manifest.webmanifest", BASE + "icon.svg",
  BASE + "icons/icon-192.png", BASE + "icons/nexa-splash-logo.jpg"];

self.addEventListener("install", event => {
  event.waitUntil(
    caches.open(CACHE)
      .then(cache => Promise.allSettled(SHELL.map(url => cache.add(url))))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener("activate", event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(keys.filter(key => key !== CACHE).map(key => caches.delete(key))))
      .then(() => self.clients.claim())
  );
});

// Network-first for app documents and code so a new deploy always reaches the user.
// Cache-first (with background refresh) only for static media.
const NETWORK_FIRST = /(?:\.html?|\.js|\.mjs|\.css|\.webmanifest)$/i;

self.addEventListener("fetch", event => {
  const request = event.request;
  if (request.method !== "GET" || new URL(request.url).origin !== self.location.origin) return;

  const url = new URL(request.url);
  const isDocument = request.mode === "navigate" || url.pathname.endsWith("/") || NETWORK_FIRST.test(url.pathname);

  if (isDocument) {
    event.respondWith(
      fetch(request, { cache: "no-store" })
        .then(response => {
          const copy = response.clone();
          caches.open(CACHE).then(cache => cache.put(request, copy)).catch(() => {});
          return response;
        })
        .catch(() => caches.match(request).then(cached => cached || caches.match(BASE)))
    );
    return;
  }

  event.respondWith(
    caches.match(request).then(cached => cached || fetch(request).then(response => {
      if (response.ok && response.type === "basic") {
        const copy = response.clone();
        caches.open(CACHE).then(cache => cache.put(request, copy)).catch(() => {});
      }
      return response;
    }))
  );
});
