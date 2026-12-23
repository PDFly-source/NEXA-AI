## Current baseline — v1.0.9 (versionCode 10009), audited 2026-12-06

> This current-baseline note supersedes any older release/version summary further below in this historical document.

- Latest main source commit at audit: `ab8557eb01920ac77ba6c11c0234badcd53ecfaf`.
- Current production release: [v1.0.9](https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.0.9), package `ai.nexa.personal`, versionCode `10009`, minSdk 24, targetSdk 35.
- Signed APK: [NEXA-1.0.9-release-signed.apk](https://github.com/PDFly-source/NEXA-AI/releases/download/v1.0.9/NEXA-1.0.9-release-signed.apk).
- AAB: [NEXA-1.0.9-release.aab](https://github.com/PDFly-source/NEXA-AI/releases/download/v1.0.9/NEXA-1.0.9-release.aab).
- APK SHA-256: `91348085b5835872b9b9fcf412278de2fa19f33a3d13064415de6a58e4e6fdc6`.
- APK v2 and v3 signatures verified; zipalign successful. Production signer SHA-256 remains `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`.
- Signed release workflow [47657453517](https://github.com/PDFly-source/NEXA-AI/actions/runs/47657453517), CI [47657040156](https://github.com/PDFly-source/NEXA-AI/actions/runs/47657040156), Android debug build [47657040090](https://github.com/PDFly-source/NEXA-AI/actions/runs/47657040090): all succeeded for the latest main commit.
- **Final target after the 10 phases: NEXA AI v1.1.0 / versionCode 10100.** Do not dispatch a production release until the owner explicitly approves.
- Preserve the current Orb, package ID, signing certificate and user data. Keep the in-app Gemini API-key Add/Test/Update/Remove experience.
- Product modes: Offline First + Online First + Auto Hybrid. Google AI Studio/Gemini is the online provider. Cloudflare may be used except **R2 is prohibited**.
- Phase 1 audit report: [docs/PHASE-1-AUDIT-v1.0.9.md](docs/PHASE-1-AUDIT-v1.0.9.md).
- Important open security findings: current Gemini requests send the key directly to Google's API using a URL query parameter; encrypted-preferences initialization falls back to plain SharedPreferences. Remediate before the Cloudflare proxy integration and add regression tests.
- Device runtime features remain NOT TESTED unless separately evidenced on the target device. CI/signing success is not device verification.

---

# NEXA AI — Agent Handover Prompt (2026-12-05)

You are continuing active development of NEXA AI. Work directly in the GitHub repository, verify before changing, and never claim completion without evidence.

## Repository and baseline

- Repository: https://github.com/PDFly-source/NEXA-AI
- Branch: `main`
- Android package: `ai.nexa.personal`
- Latest audited package/source version: **0.9.7**
- Audited application source commit: `b6ab0aa9c6b1313aa23b62e063c696533f466873`
- Documentation updates follow that code commit. Always fetch current `main` before continuing.
- Owner supplied an Android App info screenshot showing NEXA AI 0.9.7 installed and explicitly confirmed signing verification is complete. Record signing as **OWNER-CONFIRMED**.
- Important evidence boundary: the screenshot confirms installed version display only. It does not expose versionCode, APK SHA-256, signature scheme, signer certificate fingerprint, zipalign output or workflow run ID. Do not invent these. Retrieve and archive the actual release verification report and artifact metadata.
- Source workflows for code commit b6ab0aa passed:
  - CI: https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239763
  - Pages: https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239715
  - Android debug APK: https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239758

## Updated documentation

- [README.md](../README.md)
- [Production roadmap](PRODUCTION-ROADMAP.md)
- [Maintainer handover](HANDOVER.md)
- [Command reference](COMMANDS.md)

These documents were fetched again after the updates. Keep all four synchronized with future code/release changes.

## First actions — mandatory fresh audit

1. Fetch current `main` commit, package.json, Android Gradle versionCode/versionName and latest tags.
2. Check release page/assets, release workflow, APK/AAB artifact links, verification JSON/logs, checksum, v2/v3 signature results, zipalign and signer certificate SHA-256. Compare with the established production signing identity.
3. Recheck the latest CI, Pages and Android workflows, including runs triggered by documentation commits.
4. Recheck all open PRs, latest head SHAs, mergeability and required checks.
5. Inspect README, roadmap, HANDOVER, COMMANDS and this prompt.
6. Do not assume this snapshot is still current.

## Product requirements

- Premium, attractive, professional minimalist UI; mobile-first.
- Web, PWA and native Android should work as real products, not mockups.
- Privacy-first and local-first; no mandatory paid billing.
- Optional Gemini using the user's own Google AI Studio key.
- Preserve package ID `ai.nexa.personal` and existing production signing identity.
- Never commit API keys, keystores, passwords or signing secrets.
- Do not use AppDeploy or TinyFish for this project.
- Do not represent unsupported native permissions/services as functional.

## v0.9.7 changes in the audited source

- Wake service reports active only after Android accepts its foreground-service claim.
- Hey NEXA switch reverts to OFF and partial startup is stopped when activation fails.
- Generated service manifest explicitly enables `NexaWakeService`.
- Banking-shield null/empty/system UI/HOME/self-package handling was audited and already existed in the previous source.

These source/build checks do not prove physical-device runtime.

## Physical Android 16 / Infinix acceptance — still required

Record each item as PASS / FAIL / NOT TESTED and attach evidence:

1. Fresh v0.9.7 install.
2. Upgrade from previous installed production release, preserving user data.
3. First launch, splash and no white/black screen.
4. Hey NEXA service start, foreground claim and failure rollback.
5. Offline wake-word operation.
6. Screen-off and cold-background wake.
7. Command capture after acknowledgement.
8. Microphone ownership and recogniser handoff.
9. Gemini Live negotiated model, fallback and actual audio session.
10. API key native sync.
11. Echo cancellation and barge-in.
12. Floating bubble, mute, stop, open and edge snap.
13. Battery unrestricted and OEM background restrictions.
14. Accessibility permission and screen actions.
15. Notification listener, voice reply and media controls.
16. Widget, launcher shortcut and driving mode.
17. Camera vision and document Q&A.
18. Permission denial and recovery.
19. Battery, RAM, CPU, heat and storage under sustained use.

The owner's earlier physical confirmation for v0.7.0 must not be treated as v0.9.7 acceptance. The supplied screenshot is installation/version evidence, not feature-level runtime evidence.

## Open PRs at the last audit

- #20 Premium Voice Pack Pro — draft.
- #18 Capacitor native Android foundation — draft.
- #16 Profile & Memory / permission self-test.
- #13 PDF/DOCX knowledge imports.
- #10 Gemini model discovery.
- #6 encrypted PDF/DOCX vault import.
- #5 Gradle dependency resolution resilience.

PR #13 and #6 overlap. Compare file lists and implementation before consolidating. Review each PR's latest head/checks and merge only after resolving conflicts and running tests. Do not blindly merge drafts.

## Voice Pack Pro — incomplete

- Existing Voice Pack v3 has English/Hindi fixed-line clips; free-form speech still uses device TTS.
- No complete bundled neural inference runtime/model lifecycle is verified.
- Assamese neural TTS is not shipped.
- Implement licensed model/runtime, secure download, checksum verification, install/update/remove, offline inference, voice/language selection, fallback, and resource management.
- Benchmark RAM, CPU, storage, heat and battery on the target phone.
- Do not claim neural voice is working until real inference is demonstrated.

## Development sequence

Phase 1: Fresh audit and fix high-impact v0.9.7 defects.
Phase 2: Complete native wake/session/microphone lifecycle.
Phase 3: Complete Voice Pack Pro inference runtime and model management.
Phase 4: Finish Android permissions/services and device controls.
Phase 5: Reconcile and safely merge PRs.
Phase 6: Run typecheck, build, shell validation, native contract, smoke tests, Pages and Android builds.
Phase 7: Update all documentation and verify saved contents.
Phase 8: Prepare signed production release only after owner approval.

## Release gate

The owner confirms v0.9.7 signing verification is complete. You must still retrieve the actual report before writing exact cryptographic metadata into documentation.

Never dispatch a new production release without the owner's exact approval phrase:

`DEPLOY-PRODUCTION`

Preserve package ID and signer certificate. Never replace or rotate the production key without explicit authorization.

## Required completion report

1. Current main SHA, package version, Android versionCode/versionName.
2. Latest release tag and verified APK/AAB direct links.
3. Signing scheme, certificate SHA-256, APK SHA-256, zipalign and workflow evidence.
4. Source changes and defects fixed.
5. PRs merged, rejected or pending, with reasons.
6. CI, Pages and Android build results.
7. Physical-device PASS/FAIL/NOT TESTED matrix.
8. Remaining blockers and next priority.
9. Updated docs links and commit SHAs.

Continue actual development, not just reporting. Distinguish OWNER-CONFIRMED, SOURCE-VERIFIED, CI-VERIFIED and DEVICE-VERIFIED evidence. Never fabricate test results, artifact links or cryptographic values.
