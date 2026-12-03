# NEXA AI — Phase 3 agent foundation

## Included in this change

- Provider-agnostic multi-agent mission orchestrator: planner, parallel researcher and analyst, critic, and synthesizer.
- Bounded mission context, cancellation support, per-agent status and duration reporting.
- Declarative workflow runner with a 50-step cap, registered handlers only, explicit approval gates, cancellation, and per-step outputs.
- No dynamic code execution, shell access, arbitrary tool invocation, or background network access.

## Integration boundary

The current app has a Gemini generateContent adapter embedded in the chat component. The new orchestration module intentionally accepts an AgentAdapter; it is not yet wired into the UI. A follow-up change must connect the adapter, add a Missions screen, and persist mission history with user-controlled retention.

## Not delivered by this foundation

Deep web research, citation retrieval, PDF/DOCX parsing, vector embeddings, autonomous external actions, long-running background jobs, digital twin, local model runtime, and Android native services are not implemented by this change.

## Security requirements for the next integration

- Keep provider keys in session memory or a secure native keystore; never persist them in localStorage.
- Require explicit user confirmation before any external side effect.
- Treat imported documents and retrieved web content as untrusted input.
- Enforce provider timeouts, output limits, cancellation, and user-visible usage disclosure.
- Never claim a research source was checked unless the retrieval adapter supplies a verifiable URL and excerpt.
