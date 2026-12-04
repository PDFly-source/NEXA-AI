import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import "./styles.css";

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode><App /></React.StrictMode>
);

// The branded boot screen is dismissed only by the nested assistant shell after
// its DOM and runtime have initialized (NEXA_BOOT_OK in index.html). A React root
// wrapper alone is not proof of a successful first paint; removing the splash here
// caused a permanent dark/blue screen on slower Android WebViews.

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
