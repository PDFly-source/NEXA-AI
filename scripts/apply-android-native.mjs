// Installs the NEXA native layer into the Capacitor Android project that
// `npx cap add android` generates in CI.
//
// Everything here is idempotent: the CI regenerates the android/ project from scratch on
// every build, so this script is the single source of truth for
//   - the Capacitor plugin and the Android services behind the six feature toggles
//   - the manifest entries those services need
//   - the dark NEXA launch theme (a white splash is what made a slow start look like a
//     white screen)
//   - launcher icon and splash assets
//   - versionCode / versionName from package.json
import { readFileSync, writeFileSync, existsSync, mkdirSync, copyFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const config = readFileSync(join(root, "capacitor.config.ts"), "utf8");
const appId = (config.match(/appId:\s*"([^"]+)"/) || [])[1];
if (!appId) throw new Error("capacitor.config.ts is missing appId");
const pkg = JSON.parse(readFileSync(join(root, "package.json"), "utf8"));

const androidApp = join(root, "android", "app");
if (!existsSync(androidApp)) throw new Error("android/app not found - run `npx cap add android` first");

const nativeRoot = join(root, "native", "android");
const javaDir = join(androidApp, "src", "main", "java", ...appId.split("."));
mkdirSync(javaDir, { recursive: true });

// ---------------------------------------------------------------- java sources

const javaFiles = readdirSync(nativeRoot).filter((name) => name.endsWith(".java"));
if (!javaFiles.length) throw new Error("no java sources in native/android");
for (const file of javaFiles) {
  const source = readFileSync(join(nativeRoot, file), "utf8").replaceAll("__PACKAGE__", appId);
  writeFileSync(join(javaDir, file), source);
}

// ---------------------------------------------------------------- resources

function copyTree(from, to) {
  if (!existsSync(from)) return 0;
  mkdirSync(to, { recursive: true });
  let count = 0;
  for (const entry of readdirSync(from)) {
    const source = join(from, entry);
    const target = join(to, entry);
    if (statSync(source).isDirectory()) count += copyTree(source, target);
    else {
      copyFileSync(source, target);
      count++;
    }
  }
  return count;
}

const resDir = join(androidApp, "src", "main", "res");
const copied = copyTree(join(nativeRoot, "res"), resDir);

// The generated launcher background is white; NEXA's is the stage colour.
writeFileSync(
  join(resDir, "values", "ic_launcher_background.xml"),
  '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="ic_launcher_background">#03031A</color>\n</resources>\n'
);

// ---------------------------------------------------------------- theme (no white splash)

const stylesPath = join(resDir, "values", "styles.xml");
let styles = readFileSync(stylesPath, "utf8");
const launchTheme = `<style name="AppTheme.NoActionBarLaunch" parent="Theme.SplashScreen">
        <item name="windowSplashScreenBackground">#03031A</item>
        <item name="windowSplashScreenAnimatedIcon">@drawable/nexa_splash_logo</item>
        <item name="postSplashScreenTheme">@style/AppTheme.NoActionBar</item>
        <item name="android:background">#03031A</item>
        <item name="android:windowBackground">#03031A</item>
    </style>`;
styles = styles.replace(/<style name="AppTheme\.NoActionBarLaunch"[\s\S]*?<\/style>/, launchTheme);
styles = styles.replace(
  /<style name="AppTheme\.NoActionBar"([\s\S]*?)<\/style>/,
  (_match, body) =>
    `<style name="AppTheme.NoActionBar"${body}<item name="android:windowBackground">#04040A</item><item name="android:statusBarColor">#04040A</item><item name="android:navigationBarColor">#04040A</item></style>`
);
writeFileSync(stylesPath, styles);

// ---------------------------------------------------------------- manifest

const manifestPath = join(androidApp, "src", "main", "AndroidManifest.xml");
let manifest = readFileSync(manifestPath, "utf8");

const permissions = [
  "android.permission.INTERNET",
  "android.permission.POST_NOTIFICATIONS",
  "android.permission.RECORD_AUDIO",
  "android.permission.SYSTEM_ALERT_WINDOW",
  "android.permission.FOREGROUND_SERVICE",
  "android.permission.FOREGROUND_SERVICE_MICROPHONE",
  "android.permission.MODIFY_AUDIO_SETTINGS",
  // Alarms and timers are handed to the phone's clock app; the permission is what lets
  // the AlarmClock intents through on every OEM build.
  "android.permission.SET_ALARM",
  // Silent mode is only allowed for apps the owner has granted notification policy access.
  "android.permission.ACCESS_NOTIFICATION_POLICY",
  "android.permission.VIBRATE",
  // Onboarding asks for the camera by name ("take pictures and record video"), so the
  // runtime permission is declared. The camera itself still opens through an intent.
  "android.permission.CAMERA",
  // Call assistant: detect a ringing call, read the caller number, announce the contact
  // name and offer answer/reject. Requested as one batch from the Call assistant modal.
  "android.permission.READ_PHONE_STATE",
  "android.permission.READ_CALL_LOG",
  "android.permission.READ_CONTACTS",
  "android.permission.ANSWER_PHONE_CALLS",
];

for (const permission of permissions) {
  if (!manifest.includes(`android:name="${permission}"`)) {
    manifest = manifest.replace(
      /<\/manifest>/,
      `    <uses-permission android:name="${permission}" />\n</manifest>`
    );
  }
}

// The vault, the chat history and the API key all live in the WebView profile, so Android
// cloud backup must not copy them off the device. allowBackup="false" turns off both cloud
// backup and device-to-device transfer on every API level we ship (minSdk 24).
if (manifest.includes('android:allowBackup="true"')) {
  manifest = manifest.replace('android:allowBackup="true"', 'android:allowBackup="false"');
} else if (!manifest.includes("android:allowBackup")) {
  manifest = manifest.replace(/<application/, '<application\n        android:allowBackup="false"');
}
// Android 11+ hides other installed apps unless the manifest declares the intents we look
// up. "Open YouTube" needs this launcher query to find an app by name before launching it.
if (!manifest.includes("<queries>")) {
  manifest = manifest.replace(
    /<application/,
    `<queries>
        <intent>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent>
    </queries>

    <application`
  );
}

// 6.4: NEXA can be chosen as the phone's default assistant (long-press home / corner
// swipe). The intent filters make the app a candidate; the owner still picks it in Settings.
if (!manifest.includes("android.intent.action.ASSIST")) {
  manifest = manifest.replace(
    "</activity>",
    `    <intent-filter>
                <action android:name="android.intent.action.ASSIST" />
                <category android:name="android.intent.category.DEFAULT" />
            </intent-filter>
            <intent-filter>
                <action android:name="android.intent.action.VOICE_COMMAND" />
                <category android:name="android.intent.category.DEFAULT" />
            </intent-filter>
        </activity>`
  );
}

// 3.7 launcher shortcut: long-pressing the NEXA icon offers "Talk to NEXA". Lock-screen
// shortcuts are drawn by the launcher, so this is the part an app can actually provide.
if (!manifest.includes("android.app.shortcuts")) {
  manifest = manifest.replace(
    "</activity>",
    `    <meta-data
                android:name="android.app.shortcuts"
                android:resource="@xml/shortcuts" />
        </activity>`
  );
}

const services = `
        <!-- NEXA native services behind the six feature toggles -->
        <!-- 3.7 home-screen widget: last spoken line, one tap to the assistant -->
        <receiver
            android:name=".NexaWidgetProvider"
            android:exported="true"
            android:label="NEXA orb">
            <intent-filter>
                <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />
                <action android:name="ai.nexa.personal.WIDGET_UPDATE" />
            </intent-filter>
            <meta-data
                android:name="android.appwidget.provider"
                android:resource="@xml/nexa_widget_info" />
        </receiver>

        <service
            android:name=".NexaAccessibilityService"
            android:exported="true"
            android:label="@string/nexa_accessibility_label"
            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
            <intent-filter>
                <action android:name="android.accessibilityservice.AccessibilityService" />
            </intent-filter>
            <meta-data
                android:name="android.accessibilityservice"
                android:resource="@xml/nexa_accessibility_service" />
        </service>

        <service
            android:name=".NexaNotificationListener"
            android:exported="true"
            android:label="@string/nexa_listener_label"
            android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE">
            <intent-filter>
                <action android:name="android.service.notification.NotificationListenerService" />
            </intent-filter>
        </service>

        <service
            android:name=".NexaVoiceService"
            android:exported="false"
            android:foregroundServiceType="microphone" />

        <service
            android:name=".NexaWakeService"
            android:enabled="true"
            android:exported="false"
            android:foregroundServiceType="microphone" />

        <service
            android:name=".NexaCallScreeningService"
            android:exported="true"
            android:permission="android.permission.BIND_SCREENING_SERVICE">
            <intent-filter>
                <action android:name="android.telecom.CallScreeningService" />
            </intent-filter>
        </service>
`;

if (!manifest.includes("NexaAccessibilityService")) {
  manifest = manifest.replace(/\s*<\/application>/, `${services}\n    </application>`);
}
writeFileSync(manifestPath, manifest);

// ---------------------------------------------------------------- sdk levels

const variablesPath = join(root, "android", "variables.gradle");
if (existsSync(variablesPath)) {
  let variables = readFileSync(variablesPath, "utf8");
  // CallScreeningService and the modern accessibility APIs need Android 7.
  variables = variables.replace(/minSdkVersion\s*=\s*\d+/, "minSdkVersion = 24");
  writeFileSync(variablesPath, variables);
}

// ---------------------------------------------------------------- native dependencies

// The offline wake word needs Vosk and the JNA binding it uses for its JNI entry points.
// Both are on Maven Central, so the build stays reproducible and no AAR is committed.
// Added once per generated project: the block is skipped when the dependency is present.
{
  const gradleFile = join(androidApp, "build.gradle");
  if (existsSync(gradleFile)) {
    let gradle = readFileSync(gradleFile, "utf8");
    if (!gradle.includes("com.alphacephei:vosk-android")) {
      gradle += `
dependencies {
    // Offline \"Hey NEXA\": small Vosk model decoded on the phone, no network round trip.
    implementation 'com.alphacephei:vosk-android:0.3.47'
    implementation 'net.java.dev.jna:jna:5.13.0@aar'
    // Gemini Live socket for real-time neural voice in the cold-background session.
    implementation 'com.squareup.okhttp3:okhttp:4.12.0'
}
`;
      writeFileSync(gradleFile, gradle);
    }
  }
}

// ---------------------------------------------------------------- version from package.json

const gradlePath = join(androidApp, "build.gradle");
if (existsSync(gradlePath)) {
  let gradle = readFileSync(gradlePath, "utf8");
  const versionName = pkg.version || "1.0.0";
  const [major, minor, patch] = versionName.split(".").map((value) => parseInt(value, 10) || 0);
  const versionCode = major * 10000 + minor * 100 + patch;
  gradle = gradle.replace(/versionCode\s+\d+/, `versionCode ${versionCode}`);
  gradle = gradle.replace(/versionName\s+"[^"]*"/, `versionName "${versionName}"`);
  writeFileSync(gradlePath, gradle);
}

console.log(
  `NEXA native layer installed in ${appId}: ${javaFiles.length} java files, ${copied} resources, version ${pkg.version}`
);
