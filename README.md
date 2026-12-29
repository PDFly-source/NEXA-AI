<!-- NEXA ONE — repository front page -->
<div align="center">

# NEXA ONE

### Your personal AI. One native Android experience.

**Voice · Vision · Memory · Automation**

[![Latest Release](https://img.shields.io/github/v/release/PDFly-source/NEXA-AI?display_name=tag&style=for-the-badge&color=7C5CFC)](https://github.com/PDFly-source/NEXA-AI/releases/latest)
[![Android](https://img.shields.io/badge/Android-API%2024%E2%80%9336-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-Native-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=for-the-badge)](https://developer.android.com/compose)

[**Download NEXA ONE**](https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.1.9) · [Second Website](https://pdfly-source.github.io/NEXA-AI/nexa-site/#download) · [Report an Issue](https://github.com/PDFly-source/NEXA-AI/issues)

</div>

---

## Meet NEXA ONE

NEXA ONE is a native Android personal AI assistant designed to bring conversational AI and useful phone actions into one focused experience. Talk naturally, use the camera for visual assistance, manage personal information, and trigger supported actions through a permission-aware Android app.

The Android application is built with **Kotlin and Jetpack Compose**. It does not embed the product inside a WebView and does not depend on a JavaScript bridge for its native Android experience.

## Latest production release

<div align="center">

# v1.1.9

**Production release · December 29, 2026**

| Release detail | Value |
|---|---|
| Version | `1.1.9` |
| Version code | `10109` |
| Application ID | `ai.nexa.personal` |
| Target / Compile SDK | `36` |
| Minimum SDK | `24` |
| Supported packaged ABIs | `arm64-v8a`, `x86_64` |

[![Download APK](https://img.shields.io/badge/Download-Production%20APK-6D5DFB?style=for-the-badge&logo=android&logoColor=white)](https://github.com/PDFly-source/NEXA-AI/releases/download/v1.1.9/nexa-one-v1.1.9-release.apk)
[![Download AAB](https://img.shields.io/badge/Download-Android%20App%20Bundle-252A36?style=for-the-badge&logo=android&logoColor=white)](https://github.com/PDFly-source/NEXA-AI/releases/download/v1.1.9/nexa-one-v1.1.9-release.aab)

[Open full release notes & assets](https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.1.9)

</div>

### Verified release integrity

The v1.1.9 production APK and AAB were built and verified through the release workflow. APK signature schemes v2 and v3 were verified; APK alignment and AAB signature verification passed. The published APK was downloaded again and its SHA-256 matched the build output.

| Artifact | Size | SHA-256 |
|---|---:|---|
| Production APK | 208,409,597 bytes | `9f0555c89bcf23d55db6aa054629b257bb085cc35ac11cfc30d59760bde9bb86` |
| Android App Bundle | 126,295,077 bytes | `67751505ae6b91a638b522bf46d22a11d6fbae56332d5761d73264c6055a7c80` |

**Production signing certificate SHA-256**

`36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`

> Always install the APK from the official release page or the official second website. Verify the checksum if you mirror or transfer the file.

## What NEXA can do

### Natural voice interaction
- Voice-led conversations with listening, response and follow-up states.
- Call-style interaction controls and spoken responses.
- Voice experience and available models depend on device support, network conditions and configured AI services.

### Camera and visual assistance
- Native CameraX camera experience.
- Visual question-and-answer workflows and live scene assistance.
- Camera access is permission-gated. Visual analysis may use the configured AI provider; review the provider and data handling before sharing sensitive scenes.

### Phone assistance and automation
- Supported Android actions are routed through native services and system intents.
- Permission-aware screen reading and accessibility actions where enabled.
- Supported reminders, routines and device workflows.
- Actions that require Android permissions or special access remain unavailable until the user grants that access.

### Memory and personal workspace
- Personal context and saved information features.
- Profile and preference controls.
- Memory and automation availability depends on the feature and permissions enabled in the installed version.

### Native Android experience
- Kotlin + Jetpack Compose interface.
- Native Android lifecycle, permissions and service integrations.
- No WebView-based app shell or JavaScript bridge in the Android application.

> **Capability note:** A feature being present in source code or passing CI is not, by itself, proof of behaviour on every phone. OEM battery controls, Android permission policies, device hardware and provider availability can affect runtime behaviour.

## Privacy and control

NEXA is designed around user control:

- Microphone, camera, accessibility, notifications and other sensitive capabilities use Android permission or special-access flows.
- Do not grant a permission unless you want the related feature to use it.
- When an external AI provider is configured, the prompts and media you submit may be sent to that provider for processing.
- Keep API keys and signing credentials private. Never commit secrets, keystores or passwords to the repository.
- Review the in-app privacy information and the relevant provider's policies before sending personal or sensitive content.

NEXA does not imply that external AI processing is local. Local device storage, native execution and provider-backed AI are distinct parts of the experience.

## Technology

| Layer | Technology |
|---|---|
| Android language | Kotlin |
| UI | Jetpack Compose |
| Camera | CameraX |
| Native build | Gradle |
| Native code | C++ / CMake |
| AI and inference integrations | Provider APIs and native inference components, depending on feature configuration |
| Android target | SDK 36 |

## Build from source

### Requirements

- Android Studio with Android SDK 36
- JDK 17
- Android NDK `27.2.12479018`
- CMake `3.22.1`

### Build a debug APK

```bash
git clone https://github.com/PDFly-source/NEXA-AI.git
cd NEXA-AI/android-native
./gradlew :app:assembleDebug
```

The debug APK is generated under:

```text
app/build/outputs/apk/debug/
```

For Windows, use `gradlew.bat :app:assembleDebug` from the `android-native` directory.

### Production builds

Production release signing is handled by the repository's protected GitHub Actions release workflow. The production keystore and passwords must be supplied through authorized GitHub Actions secrets. **Never add signing credentials to source control.**

## Project structure

| Path | Purpose |
|---|---|
| `android-native/` | Native Android application and Gradle build |
| `android-native/app/src/main/` | Application source, manifest and native resources |
| `.github/workflows/` | CI, Android release and website deployment workflows |
| `website-site/` | Source for the NEXA second download website |
| `docs/` | Architecture, engineering notes and maintainer documentation |

Useful engineering references:
- [Native Android architecture](docs/PURE-NATIVE.md)
- [Repository handover](docs/HANDOVER.md)

## CI and release pipeline

The repository uses GitHub Actions for source validation, Android builds, production artifact verification, release publishing and the second website deployment.

- [NEXA CI](https://github.com/PDFly-source/NEXA-AI/actions/workflows/ci.yml)
- [Android release workflow](https://github.com/PDFly-source/NEXA-AI/actions/workflows/android-release.yml)
- [Release publishing workflow](https://github.com/PDFly-source/NEXA-AI/actions/workflows/publish-release.yml)
- [GitHub Pages deployment](https://github.com/PDFly-source/NEXA-AI/actions/workflows/pages-two-sites.yml)

Latest production release: [v1.1.9](https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.1.9).

## Contributing

Bug reports, reproducible issues and focused improvements are welcome.

1. Search [existing issues](https://github.com/PDFly-source/NEXA-AI/issues) before opening a new one.
2. Include your device model, Android version, NEXA version and clear reproduction steps.
3. Remove API keys, personal information, tokens and other secrets from logs or screenshots.
4. For code changes, explain the expected behaviour and include relevant test results.

Please do not submit private signing material, API credentials or personal datasets in public issues or pull requests.

## Maintainer

**Created by PKD • NEXA Developer**

Repository: [PDFly-source/NEXA-AI](https://github.com/PDFly-source/NEXA-AI)

---

<div align="center">

**NEXA ONE**  
*One assistant. A more capable Android experience.*

[Download v1.1.9](https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.1.9) · [Visit NEXA Website](https://pdfly-source.github.io/NEXA-AI/nexa-site/#download)

</div>
