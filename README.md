# Almanac Android (`app.almanac.journal`)

A private, offline-first personal chronicle, stylus ink studio, Soul directory, and Zero-Knowledge Vault client built with Kotlin, Jetpack Compose, Room + FTS5, and Google ML Kit Digital Ink Recognition for Android 8.0+ (API 26+).

## What It Does

- **Daily Chronicle & Stylus Ink Studio:** Multi-page daily entries combining Markdown text with pressure-sensitive vector handwriting (`Ink v2` binary SHA-256 format, 4 WCAG AA ink colors, 3 widths, whole-stroke eraser, and 60-step undo/redo).
- **On-Device Handwriting Transcription:** Opt-in Google ML Kit (`en-US`) recognition running locally on-device with editable transcripts and ink-fingerprint freshness tracking (`none | fresh | stale`).
- **Open Loops & Seasonal Reviews:** Track unresolved threads with revisit dates and write weekly/monthly/quarterly/annual reviews citing chronicle entries.
- **User Soul Model & Zero-Knowledge Vault:** Structured `identity | career | people | health` Soul records with 3-tier AI visibility (`public_to_ai | summary_only | private`), plus a client-side `PBKDF2-SHA256` (310k) + `AES-256-GCM` VMK Keyring Vault with a 160-bit recovery key and encrypted attachment blobs.
- **Cross-App Ecosystem Links:** Typed links (`related | promotes_to | ...`) connecting Almanac records with **Sapphire** and **Tally**.
- **Bidirectional Delta Sync:** Channel-aware offline-first sync (`text | ink | transcript | meta`) against an Almanac Hub (`/journal/api/v3/sync/*` + `/journal/api/v3/ink/*`).
- **Privacy & Reminders:** Optional `BiometricPrompt` lock (`FLAG_SECURE` screen protection) and generic local daily check-in alarms.

## Build & Test

1. Open `/Users/raj-13766/Projects/personal projects/almanac-android` in Android Studio with JDK 17 or 21 and Android SDK 35 (`Build Tools 35.0.0`).
2. Ensure `local.properties` points to your Android SDK (`sdk.dir=/path/to/Android/sdk`).
3. Run unit tests and debug builds:

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

For smaller phone-only ARM builds (`arm64-v8a`, `armeabi-v7a`), pass `-PalmanacAbis=arm64-v8a,armeabi-v7a`.

## Contract Specs

Canonical brand tokens, Ink v2 binary layout, sync wire DTOs, and MCP contracts live in `docs/superpowers/plans/2026-12-14-almanac-01-brand-and-contracts.md`.
