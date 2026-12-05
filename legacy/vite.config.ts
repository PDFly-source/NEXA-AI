import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
export default defineConfig({
  plugins: [react()],
  // Relative base: the identical dist/ must run at /NEXA-AI/ on Pages and at the
  // web root inside the Capacitor APK (https://localhost/).
  base: "./",
  define: { __BUILD_ID__: JSON.stringify(new Date().toISOString()) },
  build: {
    outDir: "dist",
    sourcemap: false,
    // The APK runs on whatever Android System WebView the phone happens to have.
    // es2017 output parses on WebViews far older than Vite's default target.
    target: "es2017",
    cssTarget: "chrome61",
    modulePreload: { polyfill: true },
    chunkSizeWarningLimit: 1200,
  },
});
