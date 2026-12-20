# NEXA Live Camera Vision — implementation contract

## Owner requirement

NEXA must understand the camera preview while the user is looking through the camera, without requiring a photo capture. Photo capture is optional and separate: a captured image is saved to the device Gallery and also made available to NEXA for questions. The owner must be able to take a photo hands-free by voice.

## Required user flows

### A. Live view without capture
1. The user explicitly opens NEXA Camera and grants runtime CAMERA permission.
2. Show an in-app CameraX preview with a clear LIVE indicator and a persistent Close control.
3. Analyse preview frames at a bounded rate/resolution while the camera screen is visible and permission remains granted. Do not save frames to Gallery or persistent storage.
4. The user can ask NEXA by voice or text what is visible; NEXA answers from the most recent successfully analysed frame(s).
5. If vision inference is unavailable, say so clearly; never pretend that a frame was analysed.
6. Stop camera and frame analysis immediately when the user closes the screen, leaves the camera flow, permission is revoked, or the activity is stopped.

### B. Optional capture
1. On-screen shutter and hands-free voice commands such as “NEXA, take a photo” trigger capture only after the camera is open.
2. Save the captured image to MediaStore/Images (Gallery) with an appropriate display name and MIME type.
3. Pass the same captured image to the vision pipeline for follow-up questions.
4. Confirm success only after MediaStore insertion and image write complete. Handle denied permission, storage failure and camera errors.

### C. Voice questions and hands-free control
- While live camera is active, retain the existing NEXA voice conversation pipeline.
- Support “What can you see?”, “What is in my hand?”, “Read this text”, “Describe the scene”, and “Take a photo”.
- Distinguish a request to describe the live preview from a request to capture. Do not capture merely because the user asks what is visible.
- Do not silently enable camera or keep it running in the background. User action is required to start; visible in-app state and Android privacy indicator remain authoritative.

## Implementation requirements

- Native Kotlin/Jetpack Compose only; no WebView.
- CameraX Preview + ImageAnalysis + ImageCapture, lifecycle-bound to the camera screen.
- Backpressure strategy KEEP_ONLY_LATEST; throttle analysis to a device-safe cadence; downscale/rotate frames correctly and close every ImageProxy.
- A pluggable VisionAnalyzer interface. Connect a genuinely image-capable model endpoint/runtime; text-only Ollama/GGUF models must not be treated as vision-capable. If selected model has no image input, report this and use an explicitly configured vision-capable provider only with user consent/configuration.
- Keep frames ephemeral in memory. Never upload continuously by default. Any cloud frame/image transmission must be explicit, documented, and user-controlled; show a clear indicator while sending.
- Gallery capture uses MediaStore and saves only user-requested still images.
- Unit tests for frame throttling/lifecycle and command routing; instrumentation/manual device QA for permission, camera, capture, Gallery, voice commands, and stop behaviour.

## Acceptance checklist

- [ ] Live preview appears inside NEXA.
- [ ] NEXA can answer a question about the live preview without shutter/capture.
- [ ] Live preview is not written to Gallery.
- [ ] Hands-free voice capture works while camera is active.
- [ ] Captured photo appears in phone Gallery and is available for NEXA follow-up.
- [ ] “What do you see?” never triggers capture.
- [ ] Closing/backing out stops camera and analysis.
- [ ] No background camera operation.
- [ ] Vision capability is detected honestly; text-only models are not misrepresented.
- [ ] Existing Ollama, voice, and automation flows remain intact.
- [ ] Android API 36 build, unit tests, and physical-device QA pass.

## Current repository observation

The current native module has CAMERA permission declared, but its Gradle dependencies do not yet include CameraX and the current tool layer opens external apps rather than providing an in-app preview/image-analysis pipeline. This document is a requirement contract, not evidence that the feature is implemented.
