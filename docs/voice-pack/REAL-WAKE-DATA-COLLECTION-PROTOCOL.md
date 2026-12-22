# NEXA real multilingual wake-word data collection protocol

Status: required human data-collection step; no real recordings are included in this repository.

## Purpose

Collect opt-in recordings for a candidate "Hey NEXA" keyword detector in Assamese
(as), Hindi (hi) and English (en). This protocol is not a substitute for consent,
local privacy review or a trained model evaluation.

## Before recording

- Recruit adult volunteers who understand the purpose and can decline without penalty.
- Obtain a separate, explicit, recorded/written consent for KWS research and model
  training. Explain retention, who can access recordings, withdrawal, deletion and
  whether a trained model may need to be retrained after withdrawal.
- Assign random pseudonymous speaker IDs. Keep identity/contact details and signed
  consent forms outside the dataset and repository in restricted storage.
- Do not record bystanders, conversations, children, or third-party media.
- Do not use TTS, voice cloning, scraped clips or synthetic speech as real positive
  speaker samples. Synthetic augmentation, if later considered, must be labelled
  separately and cannot replace real held-out evaluation speech.

## Recording procedure

- Use a quiet room first; collect hard-negative/noise conditions separately and
  label each condition accurately.
- Record mono PCM WAV at 16,000 Hz, 16-bit. Preserve original source files and
  compute SHA-256 after final approved conversion.
- Each speaker should say the exact wake phrase naturally several times, with
  natural pauses and normal speaking volume. Capture language/pronunciation variant
  explicitly; do not infer language from accent or identity.
- Also collect consented non-wake speech, similar-sounding phrases, silence,
  music/noise and device-speaker playback echo as hard negatives. Mark class and
  provenance; do not relabel negatives as positives.
- Record session ID, device/microphone, room/noise condition, phrase variant,
  language, duration and conversion command in private collection notes.

## Split policy

- Assign speakers—not individual clips—to train, validation or test before
  inspecting model scores. A speaker may occur in exactly one split.
- Each required language must have genuine positive clips in all three splits.
- Keep a speaker-disjoint held-out test set untouched until final evaluation.
- Avoid near-duplicate takes and augmented copies across splits. The validator
  rejects byte-identical audio; manual review is still needed for near-duplicates.

## Private dataset layout

```
private-kws-dataset/
  audio/
    <clip_id>.wav
  metadata/
    clips.csv
    consents.csv
```

Never commit raw WAVs, consent forms, identity maps, phone numbers or private
collection logs to Git. Share only a sanitized validator report and non-identifying
aggregate counts when needed.

## Handoff checklist

- [ ] Explicit KWS training consent is recorded and revocable for every speaker.
- [ ] Consent ledger records match every clip's speaker and scope.
- [ ] All positive clips are real volunteer recordings in as, hi and en.
- [ ] All three languages have positives in train, validation and test.
- [ ] Hard negatives include silence, similar phrases, background noise and playback echo.
- [ ] Speaker IDs are disjoint across splits.
- [ ] Audio is 16 kHz mono PCM16 WAV; duration and SHA-256 match the manifest.
- [ ] Dataset owner reviewed withdrawal and deletion procedure.
- [ ] Private dataset passes `python tools/kws/validate_dataset.py --dataset <private-path>`.

## What happens after handoff

Only after the private dataset passes preflight should the team pin a training
environment and trainer revision, run reproducible experiments, evaluate per
language on the untouched test split, export ONNX, compare ONNX Runtime scores to
the training framework, and test the candidate on the target Android 16 arm64
device. No model, download URL, checksum or wake-enabled APK may be claimed before
those steps pass.
