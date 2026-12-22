# NEXA KWS consent ledger

This document describes the minimum auditable consent record required by
`validate_dataset.py`. It is a preflight contract, not a consent-collection
service and not legal advice.

## Private files

Keep both files, all raw audio and any identity-to-speaker mapping outside Git
and outside public CI artifacts:

- `metadata/clips.csv`
- `metadata/consents.csv`
- `audio/*.wav`

Use pseudonymous `speaker_id` values in the dataset. Store signed consent
forms and any identity mapping in a separately access-controlled private
location. Never put names, phone numbers, email addresses or consent-form
scans in the manifest.

## Consent ledger columns

`metadata/consents.csv` must contain these exact columns:

| Column | Meaning |
|---|---|
| `consent_record_id` | Unique opaque reference to the separately stored consent record |
| `speaker_id` | Pseudonymous speaker identifier; must match each clip |
| `consent_scope` | Must be `kws_research_and_training` |
| `status` | Must be `granted` at preflight time |
| `revocable` | Must be `true`, `yes` or `1` |

Each clip's `consent_record_id`, `speaker_id` and `consent_scope` must match
the ledger. A microphone permission, generic app terms acceptance, or a
self-asserted value in `clips.csv` is not training consent.

## Revocation handling

If a participant revokes consent, stop using their recordings immediately.
Change their ledger status to `revoked`, remove their clips from every
training/evaluation input and any derived dataset exports, and follow the
separately documented retention/deletion process for raw recordings, backups
and derived artifacts. Rebuild the manifest and rerun preflight. A revoked
record must fail validation; do not change it back to `granted` to make a
build pass. If a trained artifact included the participant's clips, quarantine
that artifact and document whether retraining is required before distribution.

The current validator checks the ledger's declared status and revocability.
It does not verify signatures, authenticate the participant, enforce storage
access controls, erase backups, or prove that derived models have been
unlearned. Those remain operational controls requiring human review.

## Training gate

Do not start training until:

1. Assamese, Hindi and English positive recordings exist from consented
   speakers in train, validation and test splits.
2. Hard negatives, silence and playback-echo examples are collected and
   labelled with provenance.
3. Speaker IDs are disjoint across splits and duplicate audio hashes are absent.
4. The consent ledger and the private deletion/revocation procedure have been
   reviewed by the dataset owner.
5. The complete private dataset passes the local preflight.

The Android APK CI uses synthetic fixtures only to test validator behavior.
Those fixtures are not training data and must never be copied into a model
dataset.


## Source provenance allowlist

The validator currently accepts only `consented-volunteer` in each clip's
`source_license` field. This label means the clip was recorded directly from
a volunteer under the separate, auditable KWS training consent described above;
it is not a blanket license for third-party audio. Unknown values and public
corpus names are rejected until their exact terms, redistribution/training
rights, attribution obligations and applicable restrictions have been reviewed
and documented here. Never relabel third-party audio as volunteer-recorded.


## Split isolation invariant

The preflight also rejects reuse of a recording session across train,
validation and test. Speaker IDs and session IDs must each belong to exactly
one split. This is a leakage guard, not a claim that the dataset meets any
minimum speaker-count or statistical-power requirement.
