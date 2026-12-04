// Installs the NEXA native bridge into the Capacitor Android project that
// `npx cap add android` generates in CI, so the APK shows the same shell and can
// open the real Android permission screens.
import { readFileSync, writeFileSync, existsSync, mkdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const config = readFileSync(join(root, "capacitor.config.ts"), "utf8");
const appId = (config.match(/appId:\s*"([^"]+)"/) || [])[1];
if (!appId) throw new Error("capacitor.config.ts is missing appId");

const androidApp = join(root, "android", "app");
if (!existsSync(androidApp)) throw new Error("android/app not found - run `npx cap add android` first");

const javaDir = join(androidApp, "src", "main", "java", ...appId.split("."));
mkdirSync(javaDir, { recursive: true });

const plugin = readFileSync(join(root, "native", "android", "NexaNativePlugin.java"), "utf8");
writeFileSync(join(javaDir, "NexaNativePlugin.java"), plugin);

const activity = readFileSync(join(root, "native", "android", "MainActivity.java"), "utf8").replaceAll("__PACKAGE__", appId);
writeFileSync(join(javaDir, "MainActivity.java"), activity);

// POST_NOTIFICATIONS for the Hey NEXA foreground listener (Android 13+).
const manifestPath = join(androidApp, "src", "main", "AndroidManifest.xml");
let manifest = readFileSync(manifestPath, "utf8");
if (!manifest.includes("POST_NOTIFICATIONS")) {
  manifest = manifest.replace(
    /<application\b/,
    '    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />\n    <uses-permission android:name="android.permission.RECORD_AUDIO" />\n\n    <application'
  );
  writeFileSync(manifestPath, manifest);
}

console.log(`NEXA native bridge installed in ${appId} (${javaDir})`);
