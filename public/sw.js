const CACHE_PREFIX = "nexa-ai-shell-";
const CACHE_NAME = CACHE_PREFIX + "v3";
const BASE = new URL("./", self.registration.scope).pathname;
const SHELL = [
  BASE,
  BASE + "manifest.webmanifest",
  BASE + "icon.svg",
  BASE + "nexa-app.html"
];

function isInsideScope(url) {
  return url.origin === self.location.origin && url.pathname.startsWith(BASE);
}

async function precacheBuiltAssets(cache) {
  const shellResponse = await cache.match(BASE);
  if (!shellResponse) return;
  const html = await shellResponse.text();
  const paths = new Set();
  for (const match of html.matchAll(/(?:src|href)=["']([^"']+\.(?:js|css)(?:\?[^"']*)?)["']/gi)) {
    try {
      const asset = new URL(match[1], self.registration.scope);
      if (isInsideScope(asset)) paths.add(asset.href);
    } catch {
      // Ignore malformed or external asset references.
    }
  }
  await Promise.all([...paths].map(async (href) => {
    try {
      const response = await fetch(href, { cache: "reload" });
      if (response.ok && response.type === "basic") await cache.put(href, response);
    } catch {
      // Keep installation available when a non-critical asset cannot be fetched.
    }
  }));
}

self.addEventListener("install", (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE_NAME);
    await cache.addAll(SHELL);
    await precacheBuiltAssets(cache);
    await self.skipWaiting();
  })());
});

self.addEventListener("activate", (event) => {
  event.waitUntil((async () => {
    const keys = await caches.keys();
    await Promise.all(keys
      .filter((key) => key.startsWith(CACHE_PREFIX) && key !== CACHE_NAME)
      .map((key) => caches.delete(key)));
    await self.clients.claim();
  })());
});

self.addEventListener("fetch", (event) => {
  const request = event.request;
  if (request.method !== "GET") return;

  const url = new URL(request.url);
  if (!isInsideScope(url)) return;

  // Navigation is network-first so deployments update promptly, with an offline shell fallback.
  if (request.mode === "navigate") {
    event.respondWith((async () => {
      try {
        const response = await fetch(request);
        if (response.ok && response.type === "basic") {
          const cache = await caches.open(CACHE_NAME);
          await cache.put(BASE, response.clone());
        }
        return response;
      } catch {
        return (await caches.match(request)) || (await caches.match(BASE));
      }
    })());
    return;
  }

  // Static assets are cache-first for reliable offline startup; successful misses are cached.
  event.respondWith((async () => {
    const cached = await caches.match(request);
    if (cached) return cached;
    const response = await fetch(request);
    if (response.ok && response.type === "basic" && !response.headers.get("Cache-Control")?.includes("no-store")) {
      const cache = await caches.open(CACHE_NAME);
      await cache.put(request, response.clone());
    }
    return response;
  })());
});
