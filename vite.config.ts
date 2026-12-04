import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
export default defineConfig({
  plugins: [react()],
  base: "/NEXA-AI/",
  define: { __BUILD_ID__: JSON.stringify(new Date().toISOString()) },
  build: { outDir: "dist", sourcemap: false },
});
