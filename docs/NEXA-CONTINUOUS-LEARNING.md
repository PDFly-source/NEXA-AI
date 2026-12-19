# NEXA Continuous Learning & Personalization (not APK self-updating)

## Product intent

NEXA improves how it understands and assists its owner over repeated conversations. This is a runtime memory and knowledge workflow, not a mechanism for changing, rebuilding, downloading, or installing the APK.

## Current implementation in this branch

- Conversation turns from text mode are retained in the existing app-private SQLite database.
- Live voice transcription is buffered to a completed turn before being stored, avoiding repeated partial-transcript fragments.
- A small explicit-preference extractor recognises selected direct preference / remember statements in English, Assamese and Hindi.
- Learned preferences are stored separately from general facts and conversation turns.
- The learned preference context is injected into future NEXA model prompts.
- The owner can pause continuous preference learning through the `continuousLearningEnabled` preference. Pausing does not erase existing memory.
- Memory is local to the app's private storage; this branch adds no telemetry or cloud upload for conversation history.

## Learning boundaries

1. Conversation history is context, not verified world knowledge.
2. NEXA must not learn durable facts from its own generated answers, guesses, tool output, or untrusted web pages.
3. Research can inform the current answer. A source-attributed knowledge note should be saved only when the owner explicitly asks NEXA to remember it.
4. Sensitive data such as passwords, OTPs, financial credentials and health details must not be extracted as durable preferences.
5. If a statement is ambiguous or its long-term relevance is unclear, ask before saving.
6. Respect owner corrections and forget requests; do not reintroduce deleted information from old turns.
7. Do not claim model-weight retraining or autonomous self-modification. The improvement in this design is retrieval and personalization using local memory and verified, owner-approved notes.

## Future work

- Add a dedicated Memory & Learning screen showing learned preferences and source-attributed notes, with edit/delete/export controls.
- Improve Assamese/Hindi/Roman Assamese/Hinglish preference extraction with tests and confidence scoring.
- Add explicit "remember this research" flow with source URL, title, retrieval date and confidence.
- Add local feedback signals (helpful/not helpful/correction) without silently uploading user content.
- Ensure forget/correction operations also redact matching conversation context, not only the derived memory record.
- Add tests for migration from v1 to v2, privacy exclusions, multilingual examples, pause/resume and live partial transcription buffering.

## Acceptance checks

- Existing v1 memory data remains intact after upgrade.
- Learning pause prevents new derived preferences while normal conversation memory behaviour remains clear and documented.
- No conversation text is transmitted to an analytics endpoint.
- NEXA never says it retrained its model; it explains that it used saved context/preferences.
- An owner can inspect, correct and delete persistent learned information.
