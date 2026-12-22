# Public speech corpora for NEXA KWS

Status: source review only. No corpus has been downloaded, converted or admitted
to the private NEXA dataset by this document.

## Mozilla Common Voice 28.0

The following releases are listed as CC0-1.0 on Mozilla Data Collective:

- Assamese: dataset ID `cmxnuhwcn006w07o0jhw371t0`
  (https://mozilladatacollective.com/datasets/cmxnuhwcn006w07o0jhw371t0)
- Hindi: dataset ID `cmxnvf0jj00a107o0f9rcrwis`
  (https://mozilladatacollective.com/datasets/cmxnvf0jj00a107o0f9rcrwis)
- English: dataset ID `cmxnwz1m800fr07o0djeiyo91`
  (https://mozilladatacollective.com/datasets/cmxnwz1m800fr07o0djeiyo91)

These are scripted-speech ASR corpora, not wake-word datasets. They contain
genuine recorded speech and may be evaluated as candidate sources of
language-matched hard negatives or background speech, subject to the dataset
datasheet and license terms. They do not establish that a speaker recorded the
phrase "Hey NEXA", so they must never be relabelled as positive wake examples
without verifying the actual transcript and audio.

## Mandatory restrictions

- Do not attempt to identify any Common Voice speaker.
- Do not clone or imitate a speaker's voice.
- Do not re-host or re-share the corpus; obtain it from Mozilla Data Collective
  under its current access and terms.
- Preserve source release, dataset ID, original clip ID, transcript, source
  license and conversion provenance in a private source manifest.
- Do not upload raw corpus audio or private speaker metadata to this repository.
- Review the current datasheet and terms at download time; do not rely only on
  this note.

## Use in NEXA

1. Use public Common Voice clips only as candidate real-speech negatives,
   confusable phrase material or acoustic background after transcript review.
2. Keep original source speaker IDs pseudonymous and assign each speaker to one
   split only. Do not attempt re-identification.
3. A public clip does not automatically satisfy the current NEXA consent ledger.
   Extend provenance/rights validation explicitly before admitting public corpus
   clips; never fabricate a volunteer consent record for a public dataset.
4. Collect positive "Hey NEXA" samples from volunteers who explicitly consent
   to this wake-word research and training. Obtain Assamese, Hindi and English
   pronunciation variants and keep held-out speakers for evaluation.
5. If no genuine positive recordings exist for a language, that language's KWS
   release gate remains BLOCKED. TTS or generated speech can be used only for a
   separately labelled development experiment, never as real speaker evidence
   or the final held-out test set.

## Verified source review (2026-12-21)

Mozilla Data Collective lists the three language releases as CC0-1.0. Its
dataset conditions prohibit speaker identification, voice cloning/imitating
and re-hosting. The source records and dataset terms must be rechecked before
any actual download or model training.
