# NEXA Owner-Signed APK Candidate Runbook

This workflow creates a **verification candidate only**. It does not publish to Play Store, deploy the Worker, merge the phase branch, or change production. It intentionally keeps Gradle version at 1.0.9 / 10009 so a candidate cannot masquerade as the v1.1.0 release.

## Required GitHub configuration

Configure these in the repository's Actions secrets:
- Keystore secrets support both the current `NEXA_RELEASE_*` names and the established legacy names as fallbacks: `NEXA_RELEASE_KEYSTORE_BASE64` (fallback `KEYSTORE_BASE64`), `NEXA_RELEASE_KEY_ALIAS` (fallback `KEY_ALIAS`), `NEXA_RELEASE_KEYSTORE_PASSWORD` (fallback `KEYSTORE_PASSWORD`), and `NEXA_RELEASE_KEY_PASSWORD` (fallback `KEY_PASSWORD`). Existing legacy secrets can therefore be reused without re-uploading or renaming them.

Optional repository Actions variable:
- `NEXA_RELEASE_CERT_SHA256`: expected SHA-256 certificate fingerprint for the currently installed production signer (64 hex characters; colons optional). If unset, the workflow uses the previously recorded known-good signer fingerprint `36fa115f458fd44bf3a9579a39ff0a6749b636b2416b900a9184ce871e67822de` as a fail-closed pin. Set an override only after checking it against a trusted copy of the installed production APK / known-good signing certificate, never from the candidate. Never put keystore bytes, passwords, Gemini keys, or private key material in source files, issues, logs, or chat.

## Run

1. Open Actions → **NEXA Owner-Signed Release Candidate** → Run workflow on `phase-1/security-remediation`.
2. Missing signing secrets fail the job immediately. The certificate pin has a recorded fallback; a repository variable can override it when independently verified. The signing workflow accepts the established legacy secret names as fallbacks, so existing repository secrets do not need to be renamed or uploaded again.
3. The workflow builds the owner-signed release variant, verifies package `ai.nexa.personal`, version `1.0.9 / 10009`, zip alignment, v1/v2/v3 signatures and exact signer fingerprint, then scans the APK for common Google API key and PEM private-key patterns.
4. If successful, download artifact `NEXA-AI-owner-signed-candidate-1.0.9-10009`. The keystore is not included and is removed from the runner in an always-run cleanup step.

## Interpretation / limits

- A successful workflow proves that the produced APK is signed by the configured certificate and passes the listed static checks. It does not prove install/upgrade behavior on the owner's phone, Gemini authenticated REST/function calling, Gemini Live audio round-trip, or complete security against all secret formats.
- The secret scan is heuristic; it is not a general-purpose binary secret scanner.
- Do not run an APK upgrade test on the primary device until signer continuity is verified and the user is ready. A mismatch must stop the process.
- This is not v1.1.0. Do not change versionName/versionCode, merge PR #26, deploy production, or announce release completion until the remaining gates have evidence and the owner explicitly approves release.
- The workflow is manually dispatched and does not run on ordinary PRs or pushes.
