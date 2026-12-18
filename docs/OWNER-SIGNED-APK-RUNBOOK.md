# NEXA Owner-Signed APK Candidate Runbook

This workflow creates a **verification candidate only**. It does not publish to Play Store, deploy the Worker, or change production. It intentionally keeps Gradle version at 1.0.9 / 10009.

## Required GitHub configuration

Configure these in repository Actions secrets:
- `NEXA_RELEASE_KEYSTORE_BASE64` (fallback `KEYSTORE_BASE64`)
- `NEXA_RELEASE_KEY_ALIAS` (fallback `KEY_ALIAS`)
- `NEXA_RELEASE_KEYSTORE_PASSWORD` (fallback `KEYSTORE_PASSWORD`)
- `NEXA_RELEASE_KEY_PASSWORD` (fallback `KEY_PASSWORD`)

The workflow requires the repository Actions variable `NEXA_RELEASE_CERT_SHA256`. Set it to the **independently verified SHA-256 fingerprint of the currently installed production signer** (64 hexadecimal characters; colons optional). Do not copy a fingerprint from the candidate APK. Do not derive a new pin by truncating or editing the malformed historical fallback. If the trusted production fingerprint is not available, stop and recover it from a trusted previously installed/released APK or signing-certificate record.

Never put keystore bytes, passwords, Gemini keys, or private key material in source files, issues, logs, or chat. Existing legacy signing secrets remain accepted; no re-upload or rename is needed.

## Run

1. Open Actions → **NEXA Owner-Signed Release Candidate** → Run workflow on `phase-1/security-remediation`.
2. The job fails closed if any signing secret or the certificate pin is missing/invalid.
3. The workflow builds package `ai.nexa.personal`, version `1.0.9 / 10009`, then verifies alignment, v1/v2/v3 signatures and exact signer fingerprint.
4. It scans for common embedded Google API key and PEM private-key patterns.
5. On success, download artifact `NEXA-AI-owner-signed-candidate-1.0.9-10009`. The keystore is not included and is removed from the runner.

## Interpretation / limits

- This candidate is not v1.1.0 and is not a production release.
- A successful workflow does not prove phone install/upgrade behavior, Gemini authenticated REST/function calling, Gemini Live audio round-trip, or complete secret-scanning coverage.
- Do not test an APK upgrade on the primary phone until signer continuity is verified.
- Do not change app version, deploy production, or announce release completion until all remaining gates have evidence and the owner explicitly approves.
