import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
export default defineConfig({
  plugins: [react()],
  // Relative base: the identical dist/ must run at /NEXA-AI/ on Pages and at the
  // web root inside the Capacitor APK (https://localhost/).
  base: "./",
  define: { __BUILD_ID__: JSON.stringify(new Date().toISOString()) },
  build: { outDir: "dist", sourcemap: false },
});
