# NEXA owner voice capture and single-speaker boundary

Status: documentation only. This guide does not grant consent, create recordings,
weaken dataset validation, start training, or enable passive wake.

## What the owner can record alone

The owner can provide useful seed material for a private prototype:
- Natural "Hey NEXA" utterances in Assamese, Hindi, and English.
- Multiple takes across separate sessions, with natural pace, distance, and
  ordinary room conditions.
- Negative examples such as ordinary speech that does not contain the wake
  phrase, silence, room noise, and speaker playback echo, clearly labelled by
  provenance.

Do not synthesize a human speaker, duplicate clips to inflate sample counts,
or label synthetic TTS as a real recording. Do not put raw voice files,
identity mappings, or consent forms in Git or public Actions artifacts.

## Consent is a separate requirement

Before a recording is used for KWS research/training, the speaker must
explicitly agree to that scope. Record the consent privately and revocably,
then add only the opaque consent reference and pseudonymous speaker ID to the
private manifest. A microphone permission or uploading a clip to ChatGPT is
not, by itself, explicit consent for model training.

## Why one speaker cannot pass the current production dataset gate

The production validator requires:
- Assamese, Hindi, and English positive samples in train, validation, and test;
- hard negatives with provenance and language coverage;
- distinct speaker IDs across train, validation, and test;
- auditable, revocable training consent and unique clip hashes.

Using one speaker ID across all three splits would leak speaker identity between
training and held-out evaluation. Assigning several invented speaker IDs to
one person would be false provenance. Therefore the current production
validator must remain unchanged and a one-person dataset must not be forced
through it.

## Permitted single-speaker prototype (not production validation)

If the owner separately authorizes use of their own voice for training, an
experimental branch may evaluate a clearly labelled single-speaker prototype
with session-separated recordings. Its report must state:
- one real speaker only;
- session-level, not speaker-independent, validation;
- no evidence of generalization to other speakers;
- no production accuracy claim;
- passive wake remains disabled.

Do not reuse its metrics as the production held-out speaker test. Do not merge
this experimental dataset or model into the production release gate.

## Required production path

Production multilingual KWS remains blocked until consented recordings from
multiple independent speakers are available, the existing validator passes
without exceptions, NanoWakeWord training is reproducible, ONNX evaluation
passes predeclared per-language thresholds on untouched test speakers, and
Android ARM64 parity plus physical Android 16 QA pass.

## Owner action needed

The owner may either:
1. Explicitly authorize a single-speaker experimental prototype using their
   own uploaded/new recordings, with the limitations above; or
2. Keep training paused until independent speakers can contribute consented
   recordings.

No choice is inferred from the presence of previously uploaded audio.
