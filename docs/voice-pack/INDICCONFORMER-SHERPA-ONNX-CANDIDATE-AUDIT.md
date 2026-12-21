# IndicConformer Sherpa-ONNX candidate audit

Status: research candidate only; not yet an approved production manifest or installed model pack.

Audit date: 2026-12-21

## Candidate repository

- Repository: https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx
- Immutable repository revision: `9721eb71eea141fae0982cfcdb9dd2e3d4953c4a`
- Repository metadata license: Apache-2.0
- Runtime target: sherpa-onnx `OfflineRecognizer`, NeMo CTC model configuration.
- Input: 16 kHz mono waveform.
- The repository README describes runtime download and Android Kotlin usage; it also describes separate vocabularies for Indian-language IndicConformer and English NeMo models.

## Selected ASR artifacts

All URLs below use the immutable repository revision, not `main`.

| Language | Path | Advertised size | SHA-256 | Source model license |
|---|---|---:|---|---|
| Assamese | `as/model.int8.onnx` | 198 MB | `b8c027e8ab6c9f64417a879b85c61254aefc3557b1875bf793fb5a33abb20426` | AI4Bharat IndicConformer: MIT |
| Hindi | `hi/model.int8.onnx` | 198 MB | `915c71e04dd7e5378a4057fdebb252b3a587188e4e99db6d7ce0909ad5ad05fa` | AI4Bharat IndicConformer: MIT |
| English | `en/model.int8.onnx` | 175 MB | `28b9261a53028a7c99ff0799f44fb53f19c78b68cc4cf40637ac9c16cb1fbc6f` | NVIDIA NeMo fast-conformer source: CC-BY-4.0 |
| Assamese/Hindi shared tokens | `tokens.txt` | 67.6 kB | NOT YET VERIFIED | AI4Bharat vocabulary; retain source attribution |
| English tokens | `en/tokens.txt` | see upstream metadata | NOT YET VERIFIED | NVIDIA NeMo vocabulary; retain CC-BY-4.0 attribution |

Immutable URLs:
- https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/resolve/9721eb71eea141fae0982cfcdb9dd2e3d4953c4a/as/model.int8.onnx
- https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/resolve/9721eb71eea141fae0982cfcdb9dd2e3d4953c4a/hi/model.int8.onnx
- https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/resolve/9721eb71eea141fae0982cfcdb9dd2e3d4953c4a/tokens.txt
- https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/resolve/9721eb71eea141fae0982cfcdb9dd2e3d4953c4a/en/model.int8.onnx
- https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/resolve/9721eb71eea141fae0982cfcdb9dd2e3d4953c4a/en/tokens.txt

The three ONNX SHA-256 values above were read from the upstream Xet file metadata. Do not infer exact byte counts from the rounded MB display. The two token SHA-256 values and exact byte counts still need independent retrieval and verification against the immutable revision before any manifest is committed.

## Compatibility findings

- The current `NexaSherpaModelPackStore` required-path layout matches these five paths.
- The upstream README says the 22 IndicConformer languages share root `tokens.txt`, while English uses its own `en/tokens.txt`.
- The spike adapter already compiles `OfflineNemoEncDecCtcModelConfig` against sherpa-onnx AAR 2.0.4. This is compile evidence only, not a production app runtime integration.
- The English model is a different NeMo family from the Assamese/Hindi IndicConformer models. Keep per-language model/token configuration explicit.
- Model artifacts are roughly 571 MB combined before the token files. Download must remain on-demand and should warn about storage/network requirements.

## Licensing / redistribution

The repository's top-level Apache-2.0 metadata does not replace upstream model-family licenses. The upstream README identifies AI4Bharat IndicConformer weights as MIT and the English NeMo model as CC-BY-4.0. Preserve required attribution and verify the actual license texts and model provenance at the pinned revision before shipping. Do not label every artifact Apache-2.0 solely because the conversion repository says Apache-2.0.

## Release gates

1. Independently fetch and hash both token files at the immutable revision; record exact byte counts.
2. Verify all five files against the pinned revision and SHA-256 in an isolated clean environment.
3. Add a manifest only after all five values are complete; no placeholder hashes.
4. Integrate sherpa-onnx AAR 2.0.4 into the production app module (not just the compile spike), pin and verify the AAR digest, and keep the microphone owner singular.
5. Wire the existing 16 kHz PCM frames into an ASR utterance recognizer and route transcripts to the existing command handler without confusing ASR with KWS.
6. Run real Assamese/Hindi/English recordings and device performance, memory, thermal, and battery tests on Android 16.
7. Keep passive Hey NEXA wake disabled until a separately trained and evaluated KWS model exists.

## Important distinction

This is an ASR model candidate. It transcribes speech after listening begins; it is not a wake-word detector and cannot enable passive Hey NEXA wake by itself.
