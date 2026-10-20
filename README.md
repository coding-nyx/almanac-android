# Papertrail

A private, native Android journal built in Kotlin. Android 8.0 (API 26) and newer.

## What it does

- Clean ivory/blush and lilac-dark interface, with a scrollable calendar and clear daily entry cards.
- Optional biometric lock (Android 9+), privacy-safe daily local reminders, and readable/Agnes-compatible journal exports.
- Persistent System/Light/Dark appearance selection, with dark calendar/editor/dialogs and high-contrast dark handwriting paper.
- Monthly calendar with markers on dates containing pages, date selection, and Today shortcut.
- Multiple pages per day; titles, typed text, and handwriting live together on each page.
- Stylus-first ruled paper with pressure-sensitive ink, historical input sampling, four colors, three widths, whole-stroke eraser, and 60-step session undo/redo.
- Optional finger drawing. In stylus-only mode a finger scrolls the paper; palm and extra-pointer input are ignored while writing.
- Autosaves after 450 ms of inactivity and flushes on background/navigation. The save indicator explicitly reports a write failure.
- Move a page to another date; confirm before deleting a page.
- Durable private SQLite storage with WAL and FULL synchronous commits.
- Export all pages or only the selected day; import a versioned JSON backup using Android's system file picker. Dates, text, ink coordinates, pressure, and timestamps are retained.
- Imports validate the complete file before starting a transaction. Existing pages are never overwritten. Matching pages are skipped; conflicting pages are preserved as separate copies.

## Privacy and backups

There is no journal account or journal server. Version 1.3 adds INTERNET permission for optional Google ML Kit handwriting recognition model downloads and SDK communications. Recognition initializes only after explicit in-app opt-in; ink and recognized text are processed on-device, not uploaded. Google ML Kit may send device/app information, identifiers and diagnostic/usage metrics and contact Google for updates. See [Google ML Kit privacy disclosures](https://developers.google.com/ml-kit/android-data-disclosure) and [terms/privacy](https://developers.google.com/ml-kit/terms). Android automatic app backup is disabled. Data lives in the app's private storage and is removed if the app is uninstalled or its storage is cleared.

Exported backups are **unencrypted, readable JSON**. Choose a trusted location. Android's document picker may show third-party/cloud providers; choosing one sends the backup through that provider. Papertrail itself never uploads data. Back up regularly, especially before uninstalling.

Import accepts only Papertrail format version 1 and rejects malformed JSON, duplicate keys/IDs, non-finite or out-of-range coordinates, invalid dates/timestamps, wrong field types, unsupported versions, invalid UTF-8, and oversized inputs. Limits are 20 MiB per backup, 10,000 pages, and 500,000 total ink points. Export has the same limits so produced files can be imported. For larger journals, export individual days separately. Limits are safety bounds, not a promise of infinite storage. The biometric gate does not encrypt the database or backups. The app has no PDF/image export, sync, or photo attachment features.

## Handwriting transcripts (1.3)

Open an entry → Pen & paper → Transcribe. The first use asks for explicit consent before initializing ML Kit and downloading its English (en-US) model, approximately 20 MB. Canceling leaves handwriting untouched. Later recognition uses the downloaded model. This version exposes English only. No remote OCR endpoint is used.

View transcript opens an optional editable text view, separate from the manually typed entry. Save corrections there; rerunning recognition asks before replacing an existing transcript. Original ink is always retained. Ink changes mark its transcript out of date; even editing a stale transcript does not falsely mark it fresh. Transcripts and provenance are retained in version-1 backups as an optional extension and in local storage. Older app versions can retain the original text/ink but do not understand transcripts: restore new backups using 1.3+ to keep them.

Recognition is a suggestion, not a verified transcription. Sketches, multi-line layouts, overwritten words and unusual stroke order may produce incorrect text. Stored ink has ordered coordinates but no timing; ML Kit supports untimed points, with possible accuracy limitations. Review and correct before exporting. Leaving/locking/recreating the editor discards late results rather than revealing or replacing content unexpectedly. A requested model download can finish in the background; reopen the entry and tap Transcribe again.

## Privacy lock and daily check-ins

Settings → Biometric lock enables a native system biometric prompt after successful authentication. Android 9+ and enrolled biometrics are required; Android 8 remains usable without the lock. It locks when the Activity pauses, including navigation to another app or a file picker. Screenshots and recent-app previews are blocked while enabled; pending import/export picker results wait for unlock. Disabling the lock requires fresh biometric authentication. There is no app PIN fallback. If biometrics become unavailable, restore biometric availability in Android device settings; keep a separate backup before enabling. The lock is a UI privacy gate, not encryption and not protection against a compromised/rooted device.

Settings → Daily check-in opts into one daily local notification at an adjustable device-local time. Android 13+ requires notification permission. The notification is generic and contains no titles, text, dates or page IDs. It uses inexact alarms, so battery restrictions/Doze can delay delivery; force-stop prevents delivery until the app is opened again. Boot, clock and timezone changes reschedule the next reminder. This is not remote/server push. Turning it off cancels the alarm and visible notification.

## Journal export for Agnes

Settings → Export journal for Agnes offers two unencrypted files:
- Agnes JSON: a top-level `records` array containing `{ "payload": { "title": "...", "content": "...", "date": "YYYY-MM-DD", ... } }` records. Informational `format` and `module` fields identify the export. No upload occurs.
- Readable journal: Markdown with date, title, full typed content, separately labeled handwriting transcripts and stable entry IDs.

Both are interchange/readable exports, **not lossless backups**. Export Backup & restore → Export as well to preserve all original handwriting. Entries without a transcript get an honest handwriting placeholder, never invented text. Saved transcripts are included separately from typed content with language/engine/edit provenance and an explicit stale warning if ink changed. Agnes payloads include source ID, stored creation/update timestamps, stroke count and a backup-needed indicator. The original journal date is retained; no original timezone or mood is guessed. Legacy creation times may differ from the date the user assigned to a journal entry.

Compatibility was checked against coding-nyx/agent-os commit `669e913a2ee8b14c0862b782a0fe18fed9964513` (https://github.com/coding-nyx/agent-os). Later insertion uses `POST /api/v1/datasets/{id}/import` into an emotional-module dataset, with a maximum of 1,000 records and 1,000,000 serialized UTF-8 payload bytes per record. Larger journals offer numbered export parts. An oversized individual record is rejected rather than silently truncated; use the readable journal and split it before importing. The export contains no changing export timestamp, so identical exports remain deterministic.

Important Agent OS limitations: import deduplicates full record content, not source ID alone, so an edited entry can import as a new record. The existing edit form may discard extra source metadata. Gateway-enabled profiles cannot bind emotional datasets. Choose/configure the intended Agnes dataset in Agent OS later; this app does not create it, authenticate or upload your journal. Keep the original backup independently.

## Install the APK

Open `Papertrail-1.3-arm-phones-debug.apk` on an ARM Android 8.0+ phone/tablet (arm64-v8a or armeabi-v7a). This smaller delivery build omits only Intel x86/x86_64 native binaries; all journal and recognition features are identical. The universal `Papertrail-1.3-debug.apk` is retained for all supported ABIs, including Intel devices/emulators. Android may ask you to allow installation from the app used to open the file; approve only for a source you trust. Install it over version 1.0, 1.1 or 1.2 to retain your entries; do not uninstall first. This is a debug-signed local evaluation build. The delivered 1.3 APK keeps the 1.1 signing certificate. Signing keys are not included in the source bundle; a rebuild on another machine normally uses a different debug key and cannot update this APK in place. Uninstalling or clearing storage deletes local entries, so export a backup first.

## Build

1. Open this folder in Android Studio, with JDK 17 or 21.
2. Install Android SDK 35 and Build Tools 35.0.0 after reviewing and accepting Google's Android SDK terms.
3. Set your SDK path in `local.properties` (Android Studio normally does this): `sdk.dir=/path/to/Android/sdk`.
4. Run `./gradlew testDebugUnitTest lintDebug assembleDebug` (Windows: `gradlew.bat`).
For the smaller ARM phone build, add `-PpapertrailAbis=arm64-v8a,armeabi-v7a` to the Gradle command. Omit the property for the universal build.

5. Install `app/build/outputs/apk/debug/app-debug.apk` on an Android 8+ device.

The wrapper is pinned to Gradle 8.9, Android Gradle Plugin 8.7.3, and Kotlin 2.1.0. First build needs network access to official dependency repositories. Optional transcription requires an initial model download; downloaded-model recognition works on-device. SDK metrics/updates may use network access.

## Testing

JVM tests (including Robolectric Android runtime tests) cover the features below. See verification/STATUS.md for the final count and results. Tests exercise editor lifecycle, synthetic stylus gestures, large-page SQLite persistence, backup round-trip, empty backups, date and schema validation, hostile JSON, invalid pressure/coordinates, malformed UTF-8, duplicate IDs/keys, size bounds and corrupt-input rejection. Device instrumentation tests cover SQLite persistence and import behavior. Run device tests with a connected emulator/device: `./gradlew connectedDebugAndroidTest`.

Manual device checks before release:
- Create text and handwritten pages, navigate away, rotate, background/relaunch, and verify data.
- Check pressure on real stylus hardware, palms, eraser button, cancellations, undo/redo and finger scrolling.
- Export, modify a page, import twice, and verify old and new content are both retained without duplicate conflict copies.
- Reject damaged backups without changing the journal; cancel both document picker flows.
- Test portrait/landscape, large font sizes, TalkBack, tablet sizing, full storage and app restart.
- On real hardware, enable/cancel/fail biometric prompts; background, rotate, relaunch, return from a file picker and tap a reminder while locked. Verify screenshots/previews and dialogs are protected.
- Test notification denial/revocation, channel blocking, time changes, reboot, Doze and delivery on target Android versions.
- Opt into transcription, download the English model, try offline recognition with actual stylus handwriting, correct a transcript, change the ink and verify stale warnings in both exports. Test model download failure and leave/lock/rotate during download and recognition. JVM lifecycle tests inject a fake recognizer; they do not establish actual recognition accuracy or successful device model downloads.
- Trial-import an exported JSON into a disposable Agnes emotional dataset before inserting irreplaceable entries.

This is a development project, not a Play Store publication. A debug APK is for local evaluation; production distribution needs a user-owned signing key, release testing and versioning. Never replace a production signing key with a debug key.
