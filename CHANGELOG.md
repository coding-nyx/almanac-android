# 1.3 · Handwriting transcripts

- Optional real on-device English digital-ink recognition (Google ML Kit 19.0.0), explicit privacy opt-in and initial model download.
- Separate editable transcript viewer; original strokes and typed text preserved; stale warnings after ink changes.
- Transcripts and provenance in readable/Agnes exports and lossless version-1 backup extensions.
- Lifecycle-safe callbacks; late recognition cannot overwrite manual corrections or reveal locked journal content.
- INTERNET/network permissions now required for optional model downloads and SDK metrics; no ink/result upload to Google or Agnes.

# Changelog

## 1.2 · 2026-10-20

- Refreshed the interface with an ivory/blush palette, lilac-toned dark mode, rounded surfaces and clearer spacing. The home calendar and entry list now scroll together on smaller screens.
- Made multiple entries per day more explicit: New entry, daily entry count, separate cards and creation times. Existing stable IDs, dates, text, timestamps and original ink remain unchanged.
- Added optional native biometric lock on Android 9+. Authentication is required after leaving the app; screenshots and recent-app previews are blocked while enabled. File-picker results and restored editors stay behind the gate. This is not encryption.
- Added optional adjustable daily local check-ins, Android notification permission handling and timezone/reboot rescheduling. Notifications contain no journal content. Delivery is approximate, not server push.
- Added readable Markdown journal export and Agnes emotional-dataset JSON export. Exports preserve typed text, local journal dates and stable source entry IDs, without invented moods or handwriting transcription. Large journals export in parts of up to 1,000 records; oversized Agnes payloads are rejected clearly.
- Retained Papertrail v1 backup import/export, conflict preservation, handwriting tools and System/Light/Dark selection. No database migration or account is required.

## 1.1
- System, Light and Dark appearance modes, persisted independently from journal content.
- Dark native controls, calendar/editor/dialogs and high-contrast handwriting paper.
- Additional runtime tests for appearance changes and retained content.
