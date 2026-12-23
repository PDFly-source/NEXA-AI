# NEXA Long-Term Memory Architecture

## Data ownership
- Room 3 + bundled SQLite is the canonical store for memory content.
- FTS5 is a rebuildable lexical index over canonical Room documents.
- ObjectBox HNSW stores only vectors keyed by Room source keys; it never owns canonical text.
- WorkManager performs idempotent, retryable migration/index maintenance.

## Retrieval
1. Search exact/lexical matches in FTS5.
2. If a locally installed embedding provider with the declared model ID and 384 dimensions is available, retrieve nearest ObjectBox vectors.
3. Resolve vector source keys back to Room documents.
4. Merge lexical and semantic candidates, deduplicate by source key, and apply recency/relevance policy.
5. If no embedding model is installed or vector search fails, fall back to FTS5/recent memory; never fabricate vectors or silently send memory to a cloud service.

## Privacy and migration gates
- The new Room database must not receive sensitive production memory until an at-rest encryption design is implemented and verified.
- Legacy migration is opt-in, read-only against the original SQLite file, idempotent, and retains the original file for rollback.
- ObjectBox index can be discarded and rebuilt from Room.
- No migration is automatically scheduled in this change.
