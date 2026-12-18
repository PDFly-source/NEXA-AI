# NEXA Owner-Signed APK Candidate Runbook

This workflow creates a **verification candidate only**. It does not publish to Play Store, deploy the Worker, or change production. It intentionally keeps Gradle version at 1.0.9 / 10009.

## Verified production signing identity

The SHA-256 certificate fingerprint was independently recomputed from the certificate embedded in the archived, previously published NEXA AI v1.0.9 release APK (GitHub Actions release artifact, run 47657453517; artifact `NEXA-AI-release-apk`). The verification record confirms v2 and v3 signatures and reports this signer fingerprint:

```
36fa115f458fd44bf3a9579a39ff0a6749b636b2416b900a9184ce871e67822de
```

The archived APK's signature verification output and published v1.0.9 release record agree. The earlier workflow fallback contained an extra character and was 65 characters; do not reuse that malformed value. The workflow pins the verified 64-character fingerprint directly, so no Actions variable is required.

## Required GitHub signing secrets

- `NEXA_RELEASE_KEYSTORE_BASE64` (fallback `KEYSTORE_BASE64`)
- `NEXA_RELEASE_KEY_ALIAS` (fallback `KEY_ALIAS`)
- `NEXA_RELEASE_KEYSTORE_PASSWORD` (fallback `KEY_PASSWORD`)
- `NEXA_RELEASE_KEY_PASSWORD` (fallback `KEY_PASSWORD`)

Existing legacy secret names are supported; no re-upload or rename is needed. Never put keystore bytes, passwords, Gemini keys, or private key material in source files, issues, logs, or chat.

## Run

1. Open Actions → **NEXA Owner-Signed Release Candidate** → Run workflow on `phase-1/security-remediation`.
2. The job fails closed if any signing secret is missing.
3. The workflow builds package `ai.nexa.personal`, version `1.0.9 / 10009`, then verifies alignment, v2/v3 signatures and exact signer fingerprint.
4. It scans for common embedded Google API key and PEM private-key patterns.
5. On success, download artifact `NEXA-AI-owner-signed-candidate-1.0.9-10009`. The keystore is not included and is removed from the runner.

## Interpretation / limits

- This candidate is not v1.1.0 and is not a production release.
- v1 signing is not required: the archived v1.0.9 production APK verified v2 and v3 true, while v1 was false.
- A successful workflow does not prove phone install/upgrade behavior, Gemini authenticated REST/function calling, Gemini Live audio round-trip, or complete secret-scanning coverage.
- Do not change app version, deploy production, or announce release completion until all remaining gates have evidence and the owner explicitly approves.
