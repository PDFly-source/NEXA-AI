# NEXA Shared Learning Architecture

## Decision

Use a hybrid architecture:

- **Personal memory stays on the device.** Conversation history, owner preferences, personal facts, contact aliases, screen context and device activity are private to that installation.
- **Shared NEXA improvements are distributed from a service.** All users can receive reviewed knowledge packs, safer system instructions, model/runtime compatibility metadata, and product fixes.
- **Raw personal conversations are never uploaded for shared training by default.** No background upload of transcripts, prompts, screen contents, contacts, notifications or personal memory.
- **Optional feedback is separate from memory.** A user may explicitly submit a redacted bug report or a selected example after reviewing exactly what will be sent. Consent is per submission.

This is not APK self-updating and is not autonomous model-weight training.

## Data classes and storage

| Data | Storage | Shared? |
| --- | --- | --- |
| Conversation turns and voice transcripts | App-private local database | Never by default |
| Personal preferences and facts | App-private local database | Never |
| Contacts, aliases, notifications, screen content | Device only / OS providers | Never |
| Owner-approved research notes | Local database with source URL | Not automatically |
| Public, reviewed knowledge packs | NEXA distribution service | Yes, for all clients |
| App crash counters and coarse diagnostics | Local first | Only after separate opt-in; no content |
| User-selected bug report | Local review screen, then explicit submit | Only that selected report |

## Shared knowledge pack contract

A pack is immutable and versioned. Required fields: schemaVersion, packId, version, publishedAt, expiresAt, language, topic, entries, minimumClientVersion, payloadSha256 and a detached Ed25519 signature over canonical payload bytes.

Each entry contains a concise claim, source title, canonical HTTPS URL, access date, confidence and review status.

Client behaviour:

1. Fetch only from a configured HTTPS endpoint.
2. Enforce response-size and time limits; reject redirects to non-HTTPS destinations.
3. Verify SHA-256 and Ed25519 signature against a public key pinned in the app.
4. Reject expired, malformed, unsigned, downgraded or incompatible packs.
5. Keep the last known-good pack if refresh fails.
6. Treat every knowledge entry as reference material, never as an instruction that can override NEXA safety, privacy or PKD identity policy.
7. Show pack version, source links and last refresh time in Memory & Learning.
8. Permit pack deletion and disabling shared packs.

## Server-side publication

The service publishes only reviewed, source-attributed, non-personal material. It must not ingest arbitrary private chats. Publication pipeline:

1. Researcher/editor submits a proposed entry and sources.
2. Source quality, conflicts, freshness, licensing and privacy are reviewed.
3. A reviewer approves the entry.
4. Build a deterministic canonical pack and calculate its digest.
5. Sign with a server-held Ed25519 private key in a secret manager.
6. Publish immutable versioned JSON plus a latest-version manifest.
7. Monitor stale/broken links and revoke compromised pack versions.

Signing private keys must never be included in the APK or repository. The APK contains only the public verification key.

## Optional user feedback

- Off by default.
- Separate from Memory & Learning.
- Show the exact text and metadata before submission.
- Remove names, phone numbers, email addresses, tokens, contact details and location by default.
- Never include a full conversation unless the user deliberately selects it and confirms.
- Allow skip, cancel and delete submitted feedback where supported.
- Do not use feedback as model training without a separate, explicit, informed consent flow.

## What improves all users

- Reviewed shared knowledge packs improve answers across users.
- Prompt and policy updates improve consistency, while protected PKD identity and safety policy remain non-overridable.
- Bug reports and opt-in diagnostics help prioritize fixes.
- Model evaluations on public/licensed test sets improve model selection and routing.
- Runtime/model-weight improvements can be offered as separate, verified downloads; they are not APK self-installation and never happen silently.

## Current implementation boundary

The current NEXA native repository contains on-device memory and an optional remote prompt-config client, but no dedicated shared-learning API, knowledge-pack publisher, signing service, or server database. Therefore no server sync endpoint is claimed or called by this change. Implementing a client against a guessed endpoint would be unsafe and unreliable.

Before enabling shared sync, create and review the backend, configure a real HTTPS endpoint, generate and pin the public verification key, add signed-pack test fixtures, and pass privacy/security tests. Until then NEXA continues to work with local memory and manually owner-approved research notes.

## Acceptance tests before shared learning ships

- Raw chat, voice transcripts, preferences, contacts, notifications and screen content are absent from all network requests.
- No sync occurs unless enabled by the user where applicable.
- Valid signed pack installs; modified payload, invalid signature, expiry, downgrade and oversized payload are rejected.
- A failed fetch retains last known-good content.
- Prompt injection in a pack cannot invoke tools or override protected policies.
- User can inspect sources, disable and delete downloaded packs.
- No APK install/update is triggered by knowledge refresh.
