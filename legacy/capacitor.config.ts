import type { CapacitorConfig } from "@capacitor/cli";

const config: CapacitorConfig = {
  appId: "ai.nexa.personal",
  appName: "NEXA AI",
  webDir: "dist",
  // Paint the window in NEXA's own colour before the WebView has anything to show,
  // so a slow first frame is never a white flash.
  backgroundColor: "#04040a",
  server: {
    androidScheme: "https",
  },
  android: {
    allowMixedContent: false,
    backgroundColor: "#04040a",
  },
};

export default config;
