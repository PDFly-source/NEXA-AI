# NEXA Continuous Learning & Personalization (not APK self-updating)

## Product intent

NEXA improves how it understands and assists its owner over repeated conversations. This is a runtime memory and knowledge workflow, not a mechanism for changing, rebuilding, downloading, or installing the APK.

## Current implementation in this branch

- Conversation turns from text mode are retained in the existing app-private SQLite database.
- Live voice transcription is buffered to a completed turn before being stored, avoiding repeated partial-transcript fragments.
- A small explicit-preference extractor recognises selected direct preference / remember statements in English, Assamese and Hindi.
- Learned preferences are stored separately from general facts and conversation turns.
- The learned preference context is injected into future NEXA model prompts.
- The owner can pause continuous preference learning from the Memory & Learning screen through `continuousLearningEnabled`. Pausing does not erase existing memory.
- The Memory & Learning screen lists learned preferences, supports correction and forgetting, and lists owner-approved source-attributed research notes with delete controls.
- The owner can export learned preferences and approved research notes through the Android share sheet.
- The owner can clear learned preferences and approved research notes separately; chat history, saved facts and contact aliases are preserved.
- Correcting or forgetting a learned preference also redacts its old exact text from retained conversation turns where it appears.
- Research notes are stored locally with an HTTPS source URL and are included in future model context.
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

- Add a fuller privacy/retention controls page and retention policy options for conversation history.
- Add a richer multilingual correction/feedback classifier; current extraction is deliberately conservative and pattern-based.
- Add database migration, correction/forget redaction and live voice transcript-buffer instrumentation tests.
- Improve Roman Assamese/Hinglish preference extraction and confidence scoring; current unit tests cover explicit English, Assamese and Hindi statements plus sensitive-content exclusions.
- Add explicit "remember this research" flow with source URL, title, retrieval date and confidence.
- Add local feedback signals (helpful/not helpful/correction) without silently uploading user content.
- Improve correction semantics for natural-language rephrasing and add tests to verify that forget/correction redaction covers all retained context.
- Add tests for migration from v1 to v2, privacy exclusions, multilingual examples, pause/resume and live partial transcription buffering.

## Acceptance checks

- Existing v1 memory data remains intact after upgrade.
- Learning pause prevents new derived preferences while normal conversation memory behaviour remains clear and documented.
- No conversation text is transmitted to an analytics endpoint.
- NEXA never says it retrained its model; it explains that it used saved context/preferences.
- An owner can inspect, correct and delete persistent learned preferences and research notes.
