import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig({
  plugins: [react()],
  // Relative URLs are required for GitHub Pages project sites and Capacitor WebView.
  base: "./",
  build: { outDir: "dist", sourcemap: false }
});
