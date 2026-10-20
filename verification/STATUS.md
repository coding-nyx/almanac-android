# Verification status · Papertrail 1.3

Checked 2026-10-20. This is a debug-signed evaluation APK, not a Play Store release.

## Passed
- Gradle tasks: `testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest`.
- 97 JVM tests, zero failures/errors/skips. Includes prior journal, appearance, ink, biometric, reminder and export coverage plus transcript fingerprints/validation, version-1 backup compatibility, repository persistence/conflicts, export provenance/staleness and five transcription Activity lifecycle tests.
- Activity tests inject a fake recognizer to verify explicit consent before SDK creation, initial model download flow, results preserving typed text/ink, late-result discard after pause, manual corrections protected against pending recognition, stale ink snapshots and error handling. The production APK uses the actual Google ML Kit 19.0.0 dependency, not the fake.
- Independent read-only review of storage, backup/export provenance, callback lifecycle and merged manifest. Manual transcript save now invalidates pending results.
- Android lint: zero errors; warnings are programmatic English-only strings, native Switch recommendation and a backward-compatible manifest attribute.
- APK version 1.3, versionCode 4, package app.papertrail.journal. Signature verified against previous delivered APK certificate; zip alignment checked.
- Existing database schema retained. Missing optional transcript fields decode as null; new transcript fields round-trip with original ink/text, preserving stable IDs/dates/timestamps. Restoring 1.3 backups into older apps loses transcript extensions, so use 1.3+.
- Merged manifest excludes MlKitInitProvider and unused EmojiCompatInitializer. ML Kit is manually initialized only after explicit in-app opt-in. WorkManager/lifecycle startup components remain; exported job/diagnostics services are protected by platform permissions.
- Permissions: INTERNET, ACCESS_NETWORK_STATE, WAKE_LOCK and FOREGROUND_SERVICE from recognition/download support; existing USE_BIOMETRIC, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED; signature-protected app dynamic receiver permission. No storage, camera, microphone or exact-alarm permission. Automatic backups remain disabled.

## Not run / not verified
- No connected emulator/device (`adb devices` empty). Instrumentation APK compiled, not executed.
- Real ML Kit model download, native inference accuracy, offline recognition, device telemetry behavior and physical stylus integration have not been exercised. Ordered untimed points use the SDK's supported API; missing timing, multi-line layouts, sketches and editing stroke order may affect accuracy.
- No real biometric sensor, notification delivery/reboot/battery behavior, file-provider integration or visual/large-font/TalkBack/device layout review.
- No journal uploaded to Agent OS; Agnes compatibility is source-contract verified, not a live server import.

## Privacy and practical limits
- Recognition uses an approximately 20 MB English model after explicit opt-in. Google ML Kit processes ink/results on-device but may send device/app information, identifiers and diagnostic/usage metrics and request updates. Terms/privacy links and notice appear before opting in. Download can finish after leaving the screen; late recognition results are discarded.
- Transcript is separate editable text, never a replacement for original strokes or typed entry text. Changing ink makes it stale; exported content warns accordingly. Review before use; no accuracy guarantee.
- Biometric lock is a UI gate, not encryption. Backups/exports are readable and unencrypted; file providers may upload them. Keep backups before uninstalling or changing app versions.
- Agnes import limits and original-ink-backup requirement remain. Recognition does not automatically upload anything to Agnes.
- Signing credentials are excluded from source. Rebuilding elsewhere creates a different default debug certificate unless the original identity is supplied securely.

## Smaller delivery APK
The chat attachment size cap rejects the 34,070,831-byte universal APK. A second build with `-PpapertrailAbis=arm64-v8a,armeabi-v7a` packages both ARM phone architectures and omits only Intel x86/x86_64 native binaries. It retains the same versionCode, signing certificate and feature code. Default builds remain universal. `Papertrail-1.3-arm-phones-debug.apk` is for ARM devices, not Intel phones/emulators. The universal APK is retained separately.
