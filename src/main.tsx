import React from "react";
import ReactDOM from "react-dom/client";
import App from "./App";
import "./styles.css";

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode><App /></React.StrictMode>
);

if ("serviceWorker" in navigator && import.meta.env.PROD) {
  window.addEventListener("load", () => {
    navigator.serviceWorker
      .register("/NEXA-AI/sw.js", { updateViaCache: "none" })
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
