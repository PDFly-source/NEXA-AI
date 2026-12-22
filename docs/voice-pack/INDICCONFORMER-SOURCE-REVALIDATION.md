# IndicConformer / NeMo source revalidation

Review date: 2026-12-21  
Scope: source-documentation revalidation only; not a production model approval.

## Findings

The current upstream repository README describes three separate CTC model assets behind a sherpa-onnx Android API:

- Assamese: AI4Bharat IndicConformer, `as/model.int8.onnx`, approximately 190 MB, shared root `tokens.txt`.
- Hindi: AI4Bharat IndicConformer, `hi/model.int8.onnx`, approximately 190 MB, same shared root `tokens.txt`.
- English: NeMo Fast-Conformer CTC, `en/model.int8.onnx`, approximately 170 MB, separate `en/tokens.txt`.

The upstream Android instructions specify `OfflineRecognizer` with `OfflineNemoEncDecCtcModelConfig` for these Indic and English models. Therefore this is not one acoustic network; NEXA must present one user-facing pack/download and internally route to language-specific recognizers. The current upstream README lists 22 Indic languages, English, Hinglish variants and multilingual Whisper exports; do not accidentally package the full repository.

Upstream source-model attribution in the README:
- AI4Bharat IndicConformer weights: MIT.
- NVIDIA NeMo English weights: CC-BY-4.0.
- The repository's Apache-2.0 metadata is not a substitute for preserving the individual source-model licenses and attribution notices.

## Independently surfaced file metadata

The Hugging Face file page for `hi/model.int8.onnx` exposes this LFS metadata:
- Exact size: 197,595,593 bytes.
- SHA-256: `915c71e04dd7e5378a4057fdebb252b3a587188e4e99db6d7ce0909ad5ad05fa`.
- File page identifies the Hindi model addition commit as `1e92d78b2716c7e89c0cffe578a654260e587e32`.

This Hindi file-level evidence does not pin the complete five-file pack. It must not be reused as evidence for the Assamese model, English model, or either tokenizer.

## Still not approved

Before a production manifest or download UI can be enabled, the following are still required for **every** selected file (Assamese ONNX, Hindi ONNX, shared Indic tokens, English ONNX, English tokens):
1. One full immutable upstream repository commit that contains the exact chosen files.
2. Exact byte count and SHA-256 for each file, verified against downloaded bytes or trusted immutable LFS metadata.
3. License texts and attribution notices for each upstream model family.
4. A deterministic NEXA archive with its own exact size and SHA-256, plus an atomic multi-file installer and rollback tests.
5. Compile/runtime compatibility against the exact pinned sherpa-onnx Android AAR.
6. NEXA Android 16 airplane-mode tests for Assamese, Hindi, English and code-switching, including latency, peak memory and thermal/battery observations.

The upstream README's rounded sizes and mutable `main` URLs are not acceptable as a signed release manifest. No production dependency, download URL, model hash, or UI-ready status is introduced by this audit.

## References

- Upstream repository and current README: https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx
- Hindi model file metadata: https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/blob/main/hi/model.int8.onnx
- Hindi model addition commit: https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/commit/1e92d78b2716c7e89c0cffe578a654260e587e32


## Expanded repository inventory recheck — 2026-12-21

The upstream README has since been expanded beyond the original five-file CTC candidate. The same repository now documents:

- hi-hinglish-swift: a Whisper-base-derived Hindi/English code-switch recognizer, with encoder, decoder, and tokenizer; README-reported int8 size is approximately 150 MB.
- hi-hinglish-apex: a larger Whisper Large-v3 Turbo-derived Hindi/English code-switch recognizer, with the same three-file layout; README-reported size is approximately 1.0 GB.
- whisper-multilingual-swift and whisper-multilingual-apex: world-language exports listed for 13 non-Indian languages. The README's world-language list does not include Assamese, so these do not replace the IndicConformer Assamese model.

The README's Android API distinguishes these model families: Indic/English CTC uses OfflineNemoEncDecCtcModelConfig; Hinglish and world-language Whisper exports use OfflineWhisperModelConfig. The production NEXA pack therefore cannot treat these as interchangeable files or load them through one CTC config.

### NEXA decision

- Keep the current five-file Assamese + Hindi + English CTC pack as the base candidate.
- Treat Hinglish as a separate optional quality candidate for natural Hindi-English code-switching. Do not add it to the production manifest until its exact three file sizes, SHA-256 values, source-model license notices, and Android 16 accuracy/latency are independently verified.
- If Hinglish is selected, extend the pack manifest and runtime router deliberately; do not weaken the existing exact-file allowlist or silently add unknown archive paths.
- The README's approximate 150 MB / 1.0 GB sizes and benchmark claims are upstream descriptions, not NEXA target-device evidence. No language should be marked supported from those claims alone.

References:
- Expanded upstream README and model-family/API instructions: https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx
- Upstream commit history showing the repository's model additions: https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/commits/main
