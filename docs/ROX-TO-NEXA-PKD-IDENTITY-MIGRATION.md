# ROX → NEXA AI / PKD Identity Migration

## Approved identity
- Product / assistant name: NEXA AI
- Short assistant name: NEXA
- Creator / owner / developer attribution: PKD
- Legacy product identity: ROX / ROX Assistant → NEXA / NEXA AI
- Legacy creator attribution: Rohan → PKD

## Native APK migration
The Option B package migration targets `ai.nexa.personal` and keeps the original `com.rox.aiassistant` DEX class namespace intact. The build workflow updates decoded Android text resources, bundled offline HTML/assets, and decoded smali string literals. It must not rename Java/Kotlin class names, native library names, or internal symbols merely because they contain legacy product wording.

The build should fail if visible Rohan identity references remain in decoded text resources/smali after replacement. Binary DEX constants and compiled resource tables require a separate inspection step; text-only scanning is not proof of a complete identity migration.

## Voice and live frontend dependency
The reverse-engineering inventory confirms the APK bundles only `assets/offline.html` for its app-facing HTML. The main UI is loaded from the remote host `https://rox-ai-assistant-1.ai.studio`. The APK does not contain the complete live frontend, server-side prompts, model routing, memory orchestration, or backend source.

Therefore:
1. APK-only replacement can cover native labels, embedded strings and offline fallback content.
2. The live frontend must be migrated separately so its UI, About/Creator content, assistant self-description and voice/chat prompts consistently identify the creator as PKD.
3. Backend/system prompts and any profile/memory data that inject creator identity must be updated at the source. Do not assume a native APK string patch changes remote generated responses.
4. Validate with voice queries such as “Who created you?”, “Who is your developer?”, “Who is Rohan?”, and “Who owns NEXA AI?” The intended attribution is PKD. Do not invent biography details beyond information explicitly approved by the owner.

## Release gates
- Rebuild and sign Option B APK.
- Verify package ID, v2/v3 signatures, SHA-256, ZIP alignment and APK integrity.
- Inspect compiled resources and DEX strings for user-visible legacy identity.
- Install on a physical Android device; validate launch, WebView, permissions, Vosk wake-word, voice conversation and offline fallback.
- Validate remote live voice responses after frontend/backend migration.
- Treat release as blocked until the private APK input can be securely supplied to the GitHub Actions runner and the remote frontend/backend source is available.

## Privacy and security
Never commit the original APK, source input bundle, signing keystore, signing passwords, API keys, access tokens or user data to this public repository.