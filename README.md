# NEXA AI

Privacy-first Personal AI Assistant — Web, PWA & Android.

## Principles
- Local-first chat history; stored in this browser on this device.
- No account, backend, analytics, or paid API key required for the foundation.
- Optional AI providers will be opt-in and clearly identified.
- No silent uploads or background data sharing.

## Development
Run npm install, then npm run dev. Run npm run build to typecheck and create the production bundle.

## Android
After installing dependencies, run npm run build, npx cap add android, npx cap sync android, and npx cap open android. Release signing must use GitHub Actions secrets; never commit keystores or passwords.

## Deployment
The GitHub Actions workflow builds the app and publishes dist/ to GitHub Pages on pushes to main. In repository Settings > Pages, select GitHub Actions as the source.

## Status
This is the foundation scaffold. Provider integrations, encrypted vault, advanced agents, native Android integrations and signed release builds remain future phases.
