# NEXA ONE v1.1.10 — Phase 9 Context

- **Repository**: `PDFly-source/NEXA-AI`
- **Branch**: `feat/v1.1.10-living-ai-core` (PR #77, do NOT merge)
- **Base Commit**: `3fb1d8d487ed6aaf007be08ad9b28b954582a9d6` (Workflow Run `52901907448`, Artifact `18304377697`)
- **App Identity**: `ai.nexa.personal`, `versionName = "1.1.10"`, `versionCode = 10110`, `targetSdk = 36`
- **Stack**: Native Kotlin + Jetpack Compose (Zero WebView / Capacitor / JS bridge)

## Key Architectural Decisions
1. **Side Mic & CameraX Controls**: Visible during `live` sessions flanking the untouched central mic button; Hybrid Glassmorphism + Liquid Glass using dynamic `LocalNexaAccent.current` & secondary accent.
2. **Type to NEXA Online Boundary**: Strict Local-Only by default; Web search / Weather / News blocked with clear explanation and an inline "Switch to Online for this query" confirmation button.
3. **CI Verification**: Local VM lacks Maven/Gradle Central network access; full `:app:testDebugUnitTest`, `:app:assembleDebug`, native guards, and APK signing/SHA-256 verification run on GitHub Actions `NEXA CI`.
