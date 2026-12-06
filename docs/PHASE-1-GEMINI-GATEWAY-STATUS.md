# NEXA Gemini Gateway — Phase 1

## Deployment
- Cloudflare Worker: `nexa-gemini-proxy`
- Endpoint: `https://nexa-gemini-proxy.sbn50088.workers.dev`
- Current deployment ID: `a752a980e2cd48d59bc48a72f824dfbd`
- Secret binding required: `GEMINI_API_KEY` (Cloudflare Worker Secret only)
- The secret is not present in the connected Cloudflare account as of 2026-12-06. Provider requests therefore return HTTP 503 until an owner adds it through Cloudflare Dashboard → Workers & Pages → nexa-gemini-proxy → Settings → Variables and Secrets → Add → Secret.

## Client changes on this branch
- REST generation requests use the NEXA gateway, not Google directly.
- Gemini Live WebSocket sessions use the gateway hostname and send the model in setup.
- Profile UI no longer contains an API-key editor.
- Startup clears the legacy on-device Gemini key using NexaPrefs.clearKey().
- BuildConfig.NEXA_GATEWAY_BASE_URL points at the Worker.

## Security status — NOT RELEASE READY
The current Worker has basic payload validation, model allowlisting, request size checks, no-store response headers and best-effort in-memory per-isolate rate limiting. This is not sufficient as the final public production security boundary: per-isolate memory is not a durable global rate limiter and there is not yet a user/device authentication or attestation layer. Do not put a production provider key into this Worker until authentication, abuse controls and budget/quota controls are implemented and tested.

The Worker health endpoint intentionally reports only whether a secret is configured. Do not treat a healthy HTTP response as proof that Gemini generation or Live audio works.

## Required acceptance before Phase 1 close
1. Add GEMINI_API_KEY as a Cloudflare Secret; never commit it or place it in APK, GitHub Actions logs, source, or chat.
2. Implement and test authenticated client access / abuse prevention (plus Cloudflare rate limiting and spend/quota controls).
3. Verify REST function-calling through Worker with real provider responses.
4. Verify Live WebSocket handshake, model setup, audio input/output, interruption and close/reconnect.
5. Run Android CI and inspect signed APK; verify package, version, signer continuity, and no Gemini key strings or direct Google API endpoints in app code.
6. Complete physical Android 16 device checklist and regression tests.
7. Update PR #25 / #26 and phase audit evidence. Keep production v1.0.9 / 10009 unchanged until release approval.

## Safety
The connected Cloudflare account currently has no Gemini secret configured. The endpoint must be considered unavailable for production use until the above checks pass.
