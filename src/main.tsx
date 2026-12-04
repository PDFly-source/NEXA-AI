import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import "./styles.css";

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode><App /></React.StrictMode>
);

// Keep the first-paint placeholder until the app really painted something. Removing
// it too early is how a failed render becomes a silent white screen on a phone.
(function clearBootPlaceholder() {
  const started = Date.now();
  const tick = () => {
    const root = document.getElementById("root");
    const painted = Boolean(root && root.children.length > 0);
    if (painted || Date.now() - started > 8000) {
      document.getElementById("boot")?.remove();
      return;
    }
    setTimeout(tick, 150);
  };
  setTimeout(tick, 150);
})();

// The Capacitor WebView already ships the bundle; a service worker there only
// caches stale shells and breaks the native asset scheme.
const isNativeShell = Boolean((window as unknown as { Capacitor?: { isNativePlatform?: () => boolean } }).Capacitor?.isNativePlatform?.());

if ("serviceWorker" in navigator && import.meta.env.PROD && !isNativeShell) {
  window.addEventListener("load", () => {
    navigator.serviceWorker
      .register(`${import.meta.env.BASE_URL}sw.js`, { updateViaCache: "none" })
      .then(registration => registration.update().catch(() => {}))
      .catch(error => {
        console.warn("NEXA offline worker registration failed", error);
      });
  });
  // If a newer worker takes over, reload once so the fresh shell is used.
  navigator.serviceWorker.addEventListener("controllerchange", () => {
    try {
      if (sessionStorage.getItem("nexa-shell-reloaded") === "1") return;
      sessionStorage.setItem("nexa-shell-reloaded", "1");
    } catch { return; }
    window.location.reload();
  });
}
