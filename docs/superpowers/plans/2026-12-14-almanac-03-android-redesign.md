# Almanac Android Ground-Up Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:subagent-driven-development` or `superpowers:executing-plans` to implement task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking. Note: do NOT run `git commit` or `git push` without explicit user approval.

**Goal:** Rebuild `/Users/raj-13766/Projects/personal projects/papertrail-android` from scratch as **Almanac** (`app.almanac.journal`): a Jetpack Compose, offline-first personal journal and stylus ink studio backed by Room + FTS5 and lossless bidirectional delta sync with the Almanac self-hosted web hub.

**Architecture:** Clean-slate MVVM + unidirectional Flow architecture with manual `AppContainer` DI (zero Hilt overhead), Room SQLite (WAL + `PRAGMA synchronous = FULL` + FTS5 triggers + content-addressed `ink_blobs` + transactional `sync_outbox`), a custom `InkCanvasView` hosted in Compose via `AndroidView` for 120Hz zero-latency stylus `MotionEvent` capture with offscreen bitmap caching and zoom/pan, opt-in ML Kit Digital Ink with timed points, Keystore-encrypted hub credentials, and WorkManager background sync.

**Tech Stack:** Kotlin 2.1.0, Gradle 8.9, AGP 8.7.3, `libs.versions.toml`, Jetpack Compose (BOM `2024.12.01`, Material 3), Navigation Compose `2.8.5`, Room `2.6.1` + KSP `2.1.0-1.0.29`, OkHttp `4.12.0`, Kotlinx Serialization `1.7.3`, Coroutines `1.9.0`, WorkManager `2.10.0`, `androidx.biometric:biometric:1.1.0`, ML Kit Digital Ink `19.0.0`, JUnit 4 + Robolectric `4.14.1` + OkHttp MockWebServer.

**Spec:** [2026-12-14-almanac-01-brand-and-contracts.md](./2026-12-14-almanac-01-brand-and-contracts.md)

## Global Constraints
- `applicationId` / `namespace` = `"app.almanac.journal"`, `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`, `buildToolsVersion = "35.0.0"`, JVM target `17`.
- **Clean break**: Remove all legacy `app.papertrail.journal.*` code, Papertrail v1 backup/import, and Agnes export.
- **Local Testing Only on This Machine**: Local tests target Robolectric/Room/MockWebServer and the local dev server (`http://10.0.2.2:8082/journal` in debug emulator or local LAN/Tailscale test server); production hub deployment lives on a separate machine.
- **100% Standalone Without AI**: Every Android feature (journaling, stylus ink, opt-in on-device ML Kit transcription, FTS5 search, On This Day, Open Loops, Guided Reviews, and Proposals Inbox fed by external MCP agents or optional built-in AI) works completely standalone.
- **Exact Design Tokens & Fonts**: Match Plan 1 Section 1 byte-for-byte, bundle OFL `.ttf` fonts under `app/src/main/res/font/`, and ensure all 4 semantic ink tokens pass WCAG >= 4.5:1 on `--canvas` (`#FCF9F2` light / `#11181D` dark).
- **Exact Ink v2 & Sync Wire Contract**: Match Plan 1 Sections 3 & 4 byte-for-byte (`"ALMANAC_INK_V2\0"` fixed-point SHA-256, `5_000` strokes / `250_000` pts / `5_242_880` bytes / `dtMs ∈ [0, 86_400_000]`, integer `pageWidth = 1000`, `pageHeight = 1400`, lowercase wire enums, ISO-8601 UTC timestamps, server-created conflict copies).
- **No silent data loss**: SQLite WAL + `PRAGMA synchronous = FULL`; every local edit writes entity + `sync_outbox` inside one Room transaction; sync conflicts never overwrite — orthogonal channels merge and same-channel overlaps create non-destructive conflict copies.
- **Privacy invariants**: `android:allowBackup="false"`, strict `data_extraction_rules.xml`, `MlKitInitProvider` removed via `tools:node="remove"`, fail-closed Biometric Lock + `FLAG_SECURE` on Activity and every Compose Dialog/ModalBottomSheet, generic zero-content check-in notifications, per-entry `aiVisible` flag (`Private` badge).
- **Optional ABI filter**: `-PalmanacAbis=arm64-v8a,armeabi-v7a` populates `ndk.abiFilters` for smaller ARM APKs.

---

## File Structure Map
```text
gradle/libs.versions.toml
build.gradle.kts
settings.gradle.kts                          # rootProject.name = "Almanac"
app/build.gradle.kts
app/src/main/AndroidManifest.xml
app/src/main/res/
  font/{newsreader_regular.ttf, newsreader_medium.ttf, newsreader_semibold.ttf,
        ibm_plex_sans_regular.ttf, ibm_plex_sans_medium.ttf, ibm_plex_sans_semibold.ttf,
        ibm_plex_mono_medium.ttf}
  drawable/{ic_launcher_foreground.xml, ic_launcher_background.xml, ic_launcher_monochrome.xml, ic_almanac_notif.xml}
  mipmap-anydpi-v26/{ic_launcher.xml, ic_launcher_round.xml}
  values/themes.xml
  xml/data_extraction_rules.xml
app/src/main/java/app/almanac/journal/
  AlmanacApp.kt                              # Application + manual AppContainer DI
  MainActivity.kt                            # FragmentActivity (for BiometricPrompt) + Compose root
  ink/
    InkModels.kt                             # InkColorToken, InkPoint(x,y,pressure,dtMs), InkStroke, InkDocument v2, InkTranscript
    InkFingerprint.kt                        # Deterministic binary SHA-256 matching TypeScript byte-for-byte
    InkValidator.kt                          # Strict finite/bounds validator (5k strokes, 250k pts, 5 MiB)
    InkTranscriber.kt                        # Opt-in ML Kit Digital Ink wrapper (timed points)
    TranscriptionController.kt               # Coroutine controller + AtomicLong generation cancellation
  data/
    db/AlmanacDatabase.kt                    # Room DB (WAL + FULL sync + FTS5 virtual table + triggers)
    db/Entities.kt                           # entries, ink_blobs, entry_tags, open_loops, reviews, proposals, sync_outbox, sync_state
    db/Daos.kt                               # EntryDao, InkBlobDao, OpenLoopDao, ReviewDao, ProposalDao, SyncDao
    JournalRepository.kt                     # Transactional CRUD + outbox enqueue + FTS5 search + On This Day
    MarkdownExporter.kt                      # Readable UTF-8 Markdown export with stale transcript warnings
  security/
    SecureConfigStore.kt                     # Keystore AES-256-GCM prefs for hubUrl, bearerToken, deviceId
    AppLockManager.kt                        # Fail-closed BiometricPrompt + optional device credential fallback
    SecureWindowEffect.kt                    # FLAG_SECURE for Activity + Compose Dialog/BottomSheet windows
  reminders/
    CheckInReminders.kt                      # DST-safe local alarm scheduler + zero-content notification
    CheckInReceiver.kt                       # BOOT/TIME/TIMEZONE/MY_PACKAGE_REPLACED receiver
  sync/
    SyncDtos.kt                              # @Serializable pull/push/ink/health/proposal DTOs + ISO-8601 UTC mapper
    AlmanacApiClient.kt                      # OkHttp client (Tailnet or Bearer auth, HTTPS enforced)
    SyncEngine.kt                            # Blob upload -> outbox push -> delta pull -> orthogonal merge / conflict copy
    SyncWorker.kt                            # CoroutineWorker + SyncScheduler (debounced + 15m periodic + backoff)
  ui/
    theme/{Color.kt, Type.kt, Theme.kt, AppearancePrefs.kt}
    navigation/AlmanacNav.kt                 # Adaptive BottomBar (phone) / NavigationRail (tablet) + NavHost
    ink/{InkCanvasView.kt, InkStudio.kt}     # 1000x1400 stylus engine (bitmap cache, zoom/pan, dtMs) + Compose host
    home/{HomeViewModel.kt, HomeScreen.kt}   # Calendar + day entries + On This Day + Open Loops strip
    editor/{EditorViewModel.kt, EditorScreen.kt, TranscriptSheet.kt, ConflictSheet.kt}
    search/{SearchViewModel.kt, SearchScreen.kt}
    reviews/{ReviewsViewModel.kt, ReviewsScreen.kt}
    settings/{SettingsViewModel.kt, SettingsScreen.kt}
app/src/test/java/app/almanac/journal/
  theme/AlmanacThemeTest.kt
  ink/{InkV2ContractTest.kt, InkCanvasViewTest.kt, TranscriptionControllerTest.kt}
  data/AlmanacDatabaseTest.kt
  sync/SyncEngineTest.kt
  security/AppLockManagerTest.kt
  reminders/CheckInRemindersTest.kt
  ui/{HomeAndSearchViewModelTest.kt, EditorViewModelTest.kt, ReviewsAndSettingsTest.kt}
```

---

### Task 1: Project Rebrand, Version Catalog, Manifest, Adaptive Icon & Almanac Theme

**Files:**
- Delete: all legacy files under `app/src/main/java/app/papertrail/`, `app/src/test/java/app/papertrail/`, `app/src/androidTest/java/app/papertrail/`, `app/src/main/res/values*/styles.xml`, `app/src/main/res/drawable/ic_journal.xml`
- Create: `gradle/libs.versions.toml`, `app/src/main/res/drawable/ic_launcher_{foreground,background,monochrome}.xml`, `app/src/main/res/drawable/ic_almanac_notif.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher{,_round}.xml`, `app/src/main/res/values/themes.xml`, `app/src/main/res/font/*.ttf` (Newsreader, IBM Plex Sans, IBM Plex Mono OFL fonts), `app/src/main/java/app/almanac/journal/ui/theme/{Color.kt, Type.kt, Theme.kt, AppearancePrefs.kt}`
- Modify: `settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`
- Test: `app/src/test/java/app/almanac/journal/theme/AlmanacThemeTest.kt`

**Interfaces:**
- Consumes: Android SDK 35, Compose M3, SharedPreferences.
- Produces: `AlmanacTheme(darkTheme: Boolean, content: @Composable () -> Unit)`, `AlmanacColors`, `AlmanacInkPalette.resolve(token: InkColorToken, darkPaper: Boolean): Color`, `AppearancePrefs` (`Mode.SYSTEM|LIGHT|DARK`, `mode()`, `save()`, `isDark()`), `AlmanacTypography`, `LocalAlmanacExtras`.

- [ ] **Step 1: Create `gradle/libs.versions.toml` and update Gradle files**

```toml
[versions]
agp = "8.7.3"
kotlin = "2.1.0"
ksp = "2.1.0-1.0.29"
composeBom = "2024.12.01"
activityCompose = "1.9.3"
appcompat = "1.7.0"
lifecycle = "2.8.7"
navigation = "2.8.5"
room = "2.6.1"
okhttp = "4.12.0"
serialization = "1.7.3"
coroutines = "1.9.0"
work = "2.10.0"
biometric = "1.1.0"
mlkitInk = "19.0.0"
junit = "4.13.2"
robolectric = "4.14.1"
androidxTestCore = "1.6.1"

[libraries]
compose-bom = { group = "androidx.compose", name = "compose-bom", version.ref = "composeBom" }
compose-ui = { group = "androidx.compose.ui", name = "ui" }
compose-ui-graphics = { group = "androidx.compose.ui", name = "ui-graphics" }
compose-material3 = { group = "androidx.compose.material3", name = "material3" }
compose-icons = { group = "androidx.compose.material", name = "material-icons-extended" }
compose-tooling-preview = { group = "androidx.compose.ui", name = "ui-tooling-preview" }
activity-compose = { group = "androidx.activity", name = "activity-compose", version.ref = "activityCompose" }
appcompat = { group = "androidx.appcompat", name = "appcompat", version.ref = "appcompat" }
lifecycle-runtime-compose = { group = "androidx.lifecycle", name = "lifecycle-runtime-compose", version.ref = "lifecycle" }
lifecycle-viewmodel-compose = { group = "androidx.lifecycle", name = "lifecycle-viewmodel-compose", version.ref = "lifecycle" }
navigation-compose = { group = "androidx.navigation", name = "navigation-compose", version.ref = "navigation" }
room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
room-ktx = { group = "androidx.room", name = "room-ktx", version.ref = "room" }
room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }
room-testing = { group = "androidx.room", name = "room-testing", version.ref = "room" }
okhttp = { group = "com.squareup.okhttp3", name = "okhttp", version.ref = "okhttp" }
okhttp-mockwebserver = { group = "com.squareup.okhttp3", name = "mockwebserver", version.ref = "okhttp" }
kotlinx-serialization-json = { group = "org.jetbrains.kotlinx", name = "kotlinx-serialization-json", version.ref = "serialization" }
kotlinx-coroutines-android = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-android", version.ref = "coroutines" }
kotlinx-coroutines-test = { group = "org.jetbrains.kotlinx", name = "kotlinx-coroutines-test", version.ref = "coroutines" }
work-runtime-ktx = { group = "androidx.work", name = "work-runtime-ktx", version.ref = "work" }
work-testing = { group = "androidx.work", name = "work-testing", version.ref = "work" }
biometric = { group = "androidx.biometric", name = "biometric", version.ref = "biometric" }
mlkit-digital-ink = { group = "com.google.mlkit", name = "digital-ink-recognition", version.ref = "mlkitInk" }
junit = { group = "junit", name = "junit", version.ref = "junit" }
robolectric = { group = "org.robolectric", name = "robolectric", version.ref = "robolectric" }
androidx-test-core = { group = "androidx.test", name = "core-ktx", version.ref = "androidxTestCore" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-android = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
```

In `app/build.gradle.kts`: apply `android-application`, `kotlin-android`, `kotlin-compose`, `kotlin-serialization`, `ksp`; set `namespace = "app.almanac.journal"`, `applicationId = "app.almanac.journal"`, `versionCode = 1`, `versionName = "1.0.0"`, `buildFeatures { compose = true; buildConfig = true }`, `ksp { arg("room.schemaLocation", "$projectDir/schemas") }`, and optional `-PalmanacAbis` `ndk.abiFilters`.

- [ ] **Step 2: Write `AndroidManifest.xml`, adaptive icon XMLs, and bundle OFL fonts**
  - Manifest: keep `allowBackup="false"`, `fullBackupContent="false"`, `dataExtractionRules="@xml/data_extraction_rules"`, remove `com.google.mlkit.common.internal.MlKitInitProvider` and `androidx.emoji2.text.EmojiCompatInitializer`, declare `CheckInReceiver` (`exported="false"`), set `android:name=".AlmanacApp"`, `MainActivity` (`windowSoftInputMode="adjustResize"`).
  - Adaptive icon: exact Plan 1 Section 2.2 XMLs (`ic_launcher_background.xml` `#1B5E68`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`, `ic_launcher.xml`, `ic_launcher_round.xml`).
  - Fonts: place `newsreader_regular.ttf`, `newsreader_medium.ttf`, `newsreader_semibold.ttf`, `ibm_plex_sans_regular.ttf`, `ibm_plex_sans_medium.ttf`, `ibm_plex_sans_semibold.ttf`, `ibm_plex_mono_medium.ttf` in `app/src/main/res/font/`.

- [ ] **Step 3: Write failing theme & contrast test**

```kotlin
@RunWith(RobolectricTestRunner::class)
class AlmanacThemeTest {
    @Test fun allSemanticInkTokensMeetWcagAAOnLightAndDarkCanvas() {
        val lightCanvas = 0xFFFCF9F2.toInt()
        val darkCanvas = 0xFF11181D.toInt()
        InkColorToken.entries.forEach { token ->
            val lightC = AlmanacColors.contrast(AlmanacColors.inkArgb(token, dark = false), lightCanvas)
            val darkC = AlmanacColors.contrast(AlmanacColors.inkArgb(token, dark = true), darkCanvas)
            assertTrue("Light contrast failed for $token: $lightC", lightC >= 4.5)
            assertTrue("Dark contrast failed for $token: $darkC", darkC >= 4.5)
        }
    }

    @Test fun appearancePrefsPersistsAndResolvesDarkMode() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(AppearancePrefs.Mode.SYSTEM, AppearancePrefs.mode(ctx))
        assertTrue(AppearancePrefs.save(ctx, AppearancePrefs.Mode.DARK))
        assertEquals(AppearancePrefs.Mode.DARK, AppearancePrefs.mode(ctx))
        assertTrue(AppearancePrefs.isDark(AppearancePrefs.Mode.DARK, Configuration.UI_MODE_NIGHT_NO))
        assertFalse(AppearancePrefs.isDark(AppearancePrefs.Mode.LIGHT, Configuration.UI_MODE_NIGHT_YES))
    }
}
```

- [ ] **Step 4: Run test to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.theme.AlmanacThemeTest"`
  Expected: FAIL (unresolved symbols).

- [ ] **Step 5: Implement `Color.kt`, `Type.kt`, `Theme.kt`, `AppearancePrefs.kt`**
  Exact tokens matching Plan 1 Section 1 byte-for-byte:
  - Light Linen: `Paper = 0xFFF7F4EC`, `Surface = 0xFFFFFDF8`, `Surface2 = 0xFFEFECE3`, `Ink = 0xFF161A1D`, `Muted = 0xFF545E64`, `Faint = 0xFF626C73`, `Line = 0xFFE3DEC9`, `LineStrong = 0xFFCFC8B4`, `Accent = 0xFF1B5E68`, `OnAccent = 0xFFF7FBFC`, `AccentSoft = 0xFFE4F0F1`, `Positive = 0xFF1E6B4F`, `Warn = 0xFF9A580F`, `Danger = 0xFFA63434`, `Canvas = 0xFFFCF9F2`, `CanvasRule = 0xFFE4DEC8`.
  - Dark Midnight Slate: `Paper = 0xFF0D1215`, `Surface = 0xFF141B20`, `Surface2 = 0xFF1C252C`, `Ink = 0xFFECF1F3`, `Muted = 0xFF9BA9B2`, `Faint = 0xFF85949E`, `Line = 0xFF24313A`, `LineStrong = 0xFF344551`, `Accent = 0xFF6FC2CE`, `OnAccent = 0xFF09181B`, `AccentSoft = 0xFF162C33`, `Positive = 0xFF5BC49B`, `Warn = 0xFFE8AD52`, `Danger = 0xFFEB7A7A`, `Canvas = 0xFF11181D`, `CanvasRule = 0xFF233039`.
  - 4 Semantic ink ARGB pairs (verified >= 4.5:1 on `--canvas`):
    - `INK`: Light `0xFF1A2024` / Dark `0xFFEBF0F2`
    - `TEAL`: Light `0xFF145A64` / Dark `0xFF6FC2CE`
    - `AMBER`: Light `0xFF8F510A` / Dark `0xFFEAB159`
    - `CRIMSON`: Light `0xFF9E2A35` / Dark `0xFFF0808A`
  - Typography: `NewsreaderFamily` (`display*`, `headline*`, `titleLarge`), `IbmPlexSansFamily` (`titleMedium`, `body*`, `labelLarge`, `labelMedium`), `IbmPlexMonoFamily` (`labelSmall` with `fontFeatureSettings = "tnum"`).

- [ ] **Step 6: Run test and verify PASS**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.theme.AlmanacThemeTest"`
  Expected: PASS.

---

### Task 2: Canonical Ink v2 Model, Serializer & Cross-Platform SHA-256 Fingerprint

**Files:**
- Create: `app/src/main/java/app/almanac/journal/ink/InkModels.kt`, `InkFingerprint.kt`, `InkValidator.kt`
- Test: `app/src/test/java/app/almanac/journal/ink/InkV2ContractTest.kt`

**Interfaces:**
- Consumes: `kotlinx.serialization`, `java.security.MessageDigest`.
- Produces:
  - `enum class InkColorToken(val wireName: String, val code: Int)` (`INK("ink", 0)`, `TEAL("teal", 1)`, `AMBER("amber", 2)`, `CRIMSON("crimson", 3)`)
  - `data class InkPoint(val x: Float, val y: Float, val pressure: Float, val dtMs: Int)` serialized compactly as `[x, y, pressure, dtMs]`
  - `data class InkStroke(val id: String, val colorToken: InkColorToken, val width: Float, val points: List<InkPoint>)`
  - `data class InkDocument(val version: Int = 2, val pageWidth: Int = 1000, val pageHeight: Int = 1400, val strokes: List<InkStroke>)`
  - `InkFingerprint.canonicalBytes(doc: InkDocument): ByteArray` & `InkFingerprint.compute(strokes: List<InkStroke>): String` (64-char lowercase hex SHA-256)
  - `InkValidator.validate(doc: InkDocument, jsonByteSize: Int? = null)` (throws `IllegalArgumentException`)

- [ ] **Step 1: Write failing contract tests asserting Plan 1's 87-byte golden SHA-256 vector**

```kotlin
class InkV2ContractTest {
    @Test fun matchesCanonical87ByteGoldenSha256Vector() {
        val doc = InkDocument(
            version = 2,
            pageWidth = 1000,
            pageHeight = 1400,
            strokes = listOf(
                InkStroke(
                    id = "11111111-1111-4111-8111-111111111111",
                    colorToken = InkColorToken.TEAL,
                    width = 3.5f,
                    points = listOf(
                        InkPoint(100.25f, 200.5f, 0.75f, 0),
                        InkPoint(112.75f, 205.0f, 0.825f, 16),
                    ),
                ),
                InkStroke(
                    id = "22222222-2222-4222-8222-222222222222",
                    colorToken = InkColorToken.INK,
                    width = 2.0f,
                    points = listOf(InkPoint(50.0f, 60.0f, 0.5f, 0)),
                ),
            ),
        )
        assertEquals(87, InkFingerprint.canonicalBytes(doc).size)
        assertEquals(
            "f43f1a246cdce244369602de79b8626e8858fcc59af06aea41ef99b1c3f44466",
            InkFingerprint.compute(doc.strokes),
        )
    }

    @Test fun fingerprintNormalizesNegativeZeroExcludesStrokeIdAndTracksDtMs() {
        val a = listOf(InkStroke("s1", InkColorToken.TEAL, 3.5f, listOf(InkPoint(-0.0f, 10f, 0.5f, 0), InkPoint(12.5f, 20f, 0.8f, 16))))
        val b = listOf(InkStroke("s2", InkColorToken.TEAL, 3.5f, listOf(InkPoint(0.0f, 10f, 0.5f, 0), InkPoint(12.5f, 20f, 0.8f, 16))))
        val c = listOf(InkStroke("s1", InkColorToken.TEAL, 3.5f, listOf(InkPoint(0.0f, 10f, 0.5f, 0), InkPoint(12.5f, 20f, 0.8f, 32))))
        assertEquals(InkFingerprint.compute(a), InkFingerprint.compute(b))
        assertNotEquals(InkFingerprint.compute(a), InkFingerprint.compute(c))
    }

    @Test fun jsonRoundTripUsesCompactPointArrays() {
        val doc = InkDocument(strokes = listOf(InkStroke("st-1", InkColorToken.INK, 4f, listOf(InkPoint(10f, 20f, 0.75f, 0)))))
        val encoded = InkJson.encodeToString(doc)
        assertTrue(encoded.contains("[10.0,20.0,0.75,0]"))
        assertEquals(doc, InkJson.decodeFromString<InkDocument>(encoded))
    }

    @Test fun validatorEnforcesUnifiedBoundsAndRejectsInvalidPoints() {
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(InkDocument(strokes = emptyList()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(InkDocument(strokes = listOf(InkStroke("s", InkColorToken.INK, 3f, emptyList()))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(InkDocument(strokes = listOf(InkStroke("s", InkColorToken.INK, 3f, listOf(InkPoint(Float.NaN, 1f, 0.5f, 0))))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(InkDocument(strokes = listOf(InkStroke("s", InkColorToken.INK, 3f, listOf(InkPoint(10f, 10f, 1.5f, 0))))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(InkDocument(strokes = listOf(InkStroke("s", InkColorToken.INK, 3f, listOf(InkPoint(10f, 10f, 0.5f, 0))))), jsonByteSize = 5_242_881)
        }
    }
}
```

- [ ] **Step 2: Run test to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ink.InkV2ContractTest"`

- [ ] **Step 3: Implement `InkModels.kt`, `InkFingerprint.kt`, `InkValidator.kt`**
  - `InkValidator`: enforces `version == 2`, `pageWidth == 1000`, `pageHeight == 1400`, `strokes.size in 1..5_000`, total points `<= 250_000`, `jsonByteSize <= 5_242_880`, finite width in `[0.5f, 200.0f]`, finite coordinates `x in [0f, 1000f]`, `y in [0f, 1400f]`, `pressure in [0f, 1f]`, `dtMs in 0..86_400_000`.
  - `InkFingerprint.canonicalBytes(doc)` implements Plan 1 Section 3.2 verbatim:
    ```kotlin
    object InkFingerprint {
        private val HEADER = "ALMANAC_INK_V2\u0000".toByteArray(Charsets.US_ASCII)

        private fun q100(v: Double, lo: Double, hi: Double): Int {
            val c = v.coerceIn(lo, hi)
            return kotlin.math.floor(c * 100.0 + 0.5).toInt()
        }

        private fun q10000(v: Double, lo: Double, hi: Double): Int {
            val c = v.coerceIn(lo, hi)
            return kotlin.math.floor(c * 10000.0 + 0.5).toInt()
        }

        fun canonicalBytes(doc: InkDocument): ByteArray {
            val totalPoints = doc.strokes.sumOf { it.points.size }
            val out = java.io.ByteArrayOutputStream(15 + 12 + doc.strokes.size * 9 + totalPoints * 14)
            fun u8(v: Int) = out.write(v and 0xff)
            fun u16(v: Int) { u8(v ushr 8); u8(v) }
            fun u32(v: Int) { u8(v ushr 24); u8(v ushr 16); u8(v ushr 8); u8(v) }

            out.write(HEADER)
            u32(doc.pageWidth)
            u32(doc.pageHeight)
            u32(doc.strokes.size)
            for (stroke in doc.strokes) {
                require(stroke.width.isFinite()) { "Non-finite width" }
                u8(stroke.colorToken.code)
                u32(q100(stroke.width.toDouble(), 0.5, 200.0))
                u32(stroke.points.size)
                for (p in stroke.points) {
                    require(p.x.isFinite() && p.y.isFinite() && p.pressure.isFinite()) { "Non-finite point" }
                    u32(q100(p.x.toDouble(), 0.0, 1000.0))
                    u32(q100(p.y.toDouble(), 0.0, 1400.0))
                    u16(q10000(p.pressure.toDouble(), 0.0, 1.0))
                    u32(p.dtMs.coerceIn(0, 86_400_000))
                }
            }
            return out.toByteArray()
        }

        fun compute(strokes: List<InkStroke>): String {
            val doc = InkDocument(version = 2, pageWidth = 1000, pageHeight = 1400, strokes = strokes)
            val digest = MessageDigest.getInstance("SHA-256").digest(canonicalBytes(doc))
            return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
    }
    ```

- [ ] **Step 4: Run test and verify PASS**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ink.InkV2ContractTest"`

---

### Task 3: Room Database, WAL+FULL Durability, FTS5 Search & Repositories

**Files:**
- Create: `app/src/main/java/app/almanac/journal/data/db/Entities.kt`, `Daos.kt`, `AlmanacDatabase.kt`
- Create: `app/src/main/java/app/almanac/journal/data/JournalRepository.kt`, `MarkdownExporter.kt`
- Test: `app/src/test/java/app/almanac/journal/data/AlmanacDatabaseTest.kt`

**Interfaces:**
- Consumes: `InkModels`, `InkFingerprint`, `InkValidator`, Room `2.6.1`.
- Produces:
  - `AlmanacDatabase` with tables: `entries`, `entries_fts` (SQLite FTS5 virtual table + triggers), `ink_blobs`, `entry_tags`, `open_loops`, `reviews`, `proposals`, `sync_outbox`, `sync_state`
  - `JournalRepository`:
    - `observeEntriesForDate(date: String): Flow<List<EntryWithTags>>`
    - `observeDatesWithEntries(yearMonth: String): Flow<Set<String>>`
    - `observeOnThisDay(monthDay: String, excludeYear: String): Flow<List<EntryEntity>>`
    - `searchEntries(query: String, includePrivate: Boolean = true): Flow<List<EntrySearchResult>>`
    - `getEntry(id: String): EntryWithInk?`
    - `upsertEntry(entry: EntryEntity, tags: List<String>, inkDoc: InkDocument?, changedChannels: Set<DirtyChannel>)` (atomic DB + `ink_blobs` + `sync_outbox`)
    - `softDeleteEntry(id: String, nowMs: Long)` (sets `deletedAt`, enqueues `UPSERT` tombstone outbox row with `deletedAt` set)
    - `observeOpenLoops(status: String? = null): Flow<List<OpenLoopEntity>>`, `upsertOpenLoop(...)`, `observeReviews(): Flow<List<ReviewEntity>>`, `upsertReview(...)`, `observePendingProposals(): Flow<List<ProposalEntity>>`
  - `MarkdownExporter.export(entries: List<EntryWithTags>): String`

- [ ] **Step 1: Write failing database, FTS5 & outbox transaction tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class AlmanacDatabaseTest {
    private lateinit var db: AlmanacDatabase
    private lateinit var repo: JournalRepository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AlmanacDatabase.buildInMemory(ctx)
        repo = JournalRepository(db)
    }
    @After fun tearDown() { db.close() }

    @Test fun upsertWritesEntryInkBlobFtsAndOutboxAtomically() = runTest {
        val doc = InkDocument(strokes = listOf(InkStroke("s1", InkColorToken.TEAL, 3f, listOf(InkPoint(10f, 20f, 0.5f, 0)))))
        val fp = InkFingerprint.compute(doc.strokes)
        val entry = EntryEntity.newLocal(id = "e-1", date = "2026-10-20", title = "Autumn walk", bodyMd = "Crisp cedar air", nowMs = 1000L)
            .copy(
                inkFingerprint = fp,
                inkStrokeCount = 1,
                starred = true,
                mood = "calm",
                energy = 4,
                transcriptText = "Handwritten trail notes",
                transcriptFingerprint = fp,
            )
        repo.upsertEntry(entry, listOf("outdoors", "reflection"), doc, setOf(DirtyChannel.TEXT, DirtyChannel.INK, DirtyChannel.META))

        assertEquals(fp, db.inkBlobDao().get(fp)?.fingerprint)
        assertEquals(1, db.syncDao().pendingOutbox().size)
        assertEquals(listOf("e-1"), repo.searchEntries("cedar").first().map { it.entry.id })
        assertEquals(listOf("e-1"), repo.searchEntries("trail").first().map { it.entry.id })

        repo.softDeleteEntry("e-1", nowMs = 2000L)
        assertTrue(repo.searchEntries("cedar").first().isEmpty())
        assertEquals(2000L, db.entryDao().getRaw("e-1")?.deletedAt)
        assertEquals("e-1", db.syncDao().pendingOutbox().last().entityId)
    }

    @Test fun onThisDayReturnsPriorYearsOnlyAndExcludesDeleted() = runTest {
        repo.upsertEntry(EntryEntity.newLocal("e-25", "2025-10-20", "Last year", "Body", 100L), emptyList(), null, setOf(DirtyChannel.TEXT))
        repo.upsertEntry(EntryEntity.newLocal("e-26", "2026-10-20", "Today", "Body", 200L), emptyList(), null, setOf(DirtyChannel.TEXT))
        val memories = repo.observeOnThisDay("10-20", excludeYear = "2026").first()
        assertEquals(listOf("e-25"), memories.map { it.id })
    }
}
```

- [ ] **Step 2: Run test to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.data.AlmanacDatabaseTest"`

- [ ] **Step 3: Implement `Entities.kt`, `Daos.kt`, `AlmanacDatabase.kt`, `JournalRepository.kt`, `MarkdownExporter.kt`**
  Key exact schema details:
  - `AlmanacDatabase.Callback`:
    - `onOpen(db)`: `db.execSQL("PRAGMA synchronous = FULL"); db.execSQL("PRAGMA foreign_keys = ON")`
    - `onCreate(db)`: creates FTS5 table + sync triggers:
      ```sql
      CREATE VIRTUAL TABLE IF NOT EXISTS entries_fts USING fts5(
        entry_id UNINDEXED, title, body_md, transcript_text, tokenize='unicode61 remove_diacritics 2'
      );
      CREATE TRIGGER IF NOT EXISTS entries_ai AFTER INSERT ON entries WHEN new.deleted_at IS NULL BEGIN
        INSERT INTO entries_fts(entry_id, title, body_md, transcript_text)
        VALUES (new.id, new.title, new.body_md, COALESCE(new.transcript_text, ''));
      END;
      CREATE TRIGGER IF NOT EXISTS entries_au AFTER UPDATE ON entries BEGIN
        DELETE FROM entries_fts WHERE entry_id = old.id;
        INSERT INTO entries_fts(entry_id, title, body_md, transcript_text)
        SELECT new.id, new.title, new.body_md, COALESCE(new.transcript_text, '') WHERE new.deleted_at IS NULL;
      END;
      CREATE TRIGGER IF NOT EXISTS entries_ad AFTER DELETE ON entries BEGIN
        DELETE FROM entries_fts WHERE entry_id = old.id;
      END;
      ```
  - `EntryEntity` columns: `id` PK, `date` (indexed), `title`, `bodyMd`, `inkFingerprint` (nullable), `inkStrokeCount` (Int = 0), `transcriptText` (nullable), `transcriptFingerprint` (nullable), `transcriptLang`, `transcriptEngine`, `transcriptEdited`, `transcriptUpdatedAt`, `mood` (nullable lowercase wire string: `calm|focused|grateful|stretched|flat|anxious|energized`), `energy` (nullable Int 1..5), `starred` (Boolean = false), `aiVisible` (Boolean = true), `createdAt`, `updatedAt`, `deletedAt` (nullable Long), `serverRevision` (Long = 0), `baseRevision` (Long = 0), `dirtyChannels` (CSV of `text|ink|transcript|meta`), `syncState` (`SYNCED|PENDING_UPSERT|PENDING_DELETE|CONFLICT`), `conflictOfId` (nullable String), `textRev` (Int = 1), `inkRev` (Int = 1), `transcriptRev` (Int = 1), `metaRev` (Int = 1).
    - Channel mapping matches Plan 1: `TEXT` = `{title, bodyMarkdown}`, `INK` = `{inkFingerprint, inkStrokeCount}`, `TRANSCRIPT` = `{transcript}`, `META` = `{entryDate, tags, mood, energy, starred, aiVisible}`.
  - `OpenLoopEntity`: `id` PK, `sourceEntryId` (nullable String), `quote`, `title`, `status` (lowercase wire enum: `open|snoozed|resolved|dismissed`), `revisitDate` (nullable), `resolvedByEntryId` (nullable), `resolutionNote` (nullable), `revision`, `createdAt`, `updatedAt`, `deletedAt`.
  - `ReviewEntity`: `id` PK, `kind` (`weekly|monthly|quarterly|annual`), `periodKey`, `status` (lowercase wire enum: `draft|finalized`), `title`, `bodyMarkdown`, `citedEntryIdsJson`, `focusIntentionsJson`, `conflictOfId` (nullable String), `revision`, `createdAt`, `updatedAt`, `deletedAt`.
  - `ProposalEntity`: `id` PK, `summary`, `rationale` (nullable), `changesJson`, `status` (lowercase wire enum: `pending|applied|rejected`), `source` (`assistant|mcp`), `createdAt`, `updatedAt`.
  - `InkBlobEntity`: `fingerprint` PK, `payloadJson` (UTF-8 JSON), `byteSize`, `strokeCount`, `syncedToServer` (Boolean), `createdAt`.
  - `SyncOutboxEntity`: `mutationId` PK (UUIDv4), `entityType` (`entry|open_loop|review`), `entityId`, `changedChannels` (lowercase CSV `text,ink,transcript,meta`), `payloadJson`, `createdAt`, `attempts`, `lastError`. Coalesces repeated unsent mutations for the same `(entityType, entityId)` by merging `changedChannels` and rotating `mutationId` so rapid typing never floods the outbox.
  - `SyncStateEntity`: `id = 1` PK, `lastPullSeq: Long = 0`, `lastSyncedAt: Long? = null`, `lastError: String? = null`.

- [ ] **Step 4: Run test and verify PASS**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.data.AlmanacDatabaseTest"`

---

### Task 4: Upgraded Stylus Ink Studio Engine (`InkCanvasView` + Compose Host)

**Files:**
- Create: `app/src/main/java/app/almanac/journal/ui/ink/InkCanvasView.kt`, `InkStudio.kt`
- Test: `app/src/test/java/app/almanac/journal/ink/InkCanvasViewTest.kt`

**Interfaces:**
- Consumes: `InkModels`, `AlmanacColors.inkArgb(token, darkPaper)`.
- Produces:
  - `InkCanvasView(context)` with `setStrokes(List<InkStroke>)`, `onStrokesChanged: ((List<InkStroke>) -> Unit)?`, `colorToken: InkColorToken`, `strokeWidth: Float`, `eraser: Boolean`, `stylusOnly: Boolean`, `darkPaper: Boolean`, `undo()`, `redo()`, `canUndo`, `canRedo`, `resetZoom()`, `zoomScale: Float`
  - `@Composable fun InkStudio(strokes, darkPaper, hasTranscript, isTranscriptStale, isTranscribing, onStrokesChanged, onTranscribeClick, onOpenTranscriptClick, modifier)`

- [ ] **Step 1: Write failing stylus, timing, palm, eraser & undo cap tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class InkCanvasViewTest {
    private fun stylusEvent(
        action: Int,
        downTime: Long,
        eventTime: Long,
        x: Float,
        y: Float,
        pressure: Float,
        toolType: Int = MotionEvent.TOOL_TYPE_STYLUS,
    ): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; this.toolType = toolType })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; this.pressure = pressure })
        return MotionEvent.obtain(downTime, eventTime, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
    }

    private fun newSizedCanvas(): InkCanvasView = InkCanvasView(ApplicationProvider.getApplicationContext()).apply {
        measure(MeasureSpec.makeMeasureSpec(1000, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(1400, MeasureSpec.EXACTLY))
        layout(0, 0, 1000, 1400)
    }

    @Test fun stylusGestureCapturesHistoricalPointsAndMonotonicDtMs() {
        val view = newSizedCanvas()
        var committed: List<InkStroke> = emptyList()
        view.onStrokesChanged = { committed = it }
        view.colorToken = InkColorToken.TEAL
        view.darkPaper = true

        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_DOWN, 1000L, 1000L, 100f, 200f, 0.4f)))
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_MOVE, 1000L, 1016L, 150f, 240f, 0.8f)))
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_UP, 1000L, 1032L, 200f, 280f, 0.6f)))

        assertEquals(1, committed.size)
        assertEquals(InkColorToken.TEAL, committed[0].colorToken)
        assertEquals(listOf(0, 16, 32), committed[0].points.map { it.dtMs })
    }

    @Test fun ignoresExtraPointerPalmAndErasesWithHardwareEraser() {
        val view = newSizedCanvas()
        var committed: List<InkStroke> = emptyList()
        view.onStrokesChanged = { committed = it }

        // Draw a horizontal stroke at y=500 while injecting an extra palm pointer mid-stroke
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_DOWN, 2000L, 2000L, 100f, 500f, 0.5f)))
        val twoProps = arrayOf(
            MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS },
            MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER },
        )
        val twoCoords = arrayOf(
            MotionEvent.PointerCoords().apply { x = 300f; y = 500f; pressure = 0.6f },
            MotionEvent.PointerCoords().apply { x = 800f; y = 900f; pressure = 0.9f },
        )
        val palmDown = MotionEvent.obtain(2000L, 2010L, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, twoProps, twoCoords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
        view.onTouchEvent(palmDown)
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_UP, 2000L, 2020L, 400f, 500f, 0.5f)))
        assertEquals(1, committed.size)
        assertTrue(committed[0].points.all { it.y < 520f }) // palm coordinates never leaked into stroke

        // Hardware eraser swipe crossing (250, 500) removes the stroke
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_DOWN, 3000L, 3000L, 250f, 470f, 0.5f, MotionEvent.TOOL_TYPE_ERASER)))
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_MOVE, 3000L, 3010L, 250f, 530f, 0.5f, MotionEvent.TOOL_TYPE_ERASER)))
        assertTrue(view.onTouchEvent(stylusEvent(MotionEvent.ACTION_UP, 3000L, 3020L, 250f, 530f, 0.5f, MotionEvent.TOOL_TYPE_ERASER)))
        assertTrue(committed.isEmpty())
    }

    @Test fun undoHistoryCapsAt60Commits() {
        val view = newSizedCanvas()
        var committed: List<InkStroke> = emptyList()
        view.onStrokesChanged = { committed = it }

        repeat(65) { i ->
            val t = (i + 1) * 100L
            val x = 50f + i * 5f
            view.onTouchEvent(stylusEvent(MotionEvent.ACTION_DOWN, t, t, x, 100f, 0.5f))
            view.onTouchEvent(stylusEvent(MotionEvent.ACTION_UP, t, t + 10L, x + 10f, 110f, 0.5f))
        }
        assertEquals(65, committed.size)

        var undoCount = 0
        while (view.canUndo) {
            view.undo()
            undoCount++
        }
        assertEquals(60, undoCount)
        assertEquals(5, committed.size)
    }
}
```

- [ ] **Step 2: Run test to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ink.InkCanvasViewTest"`

- [ ] **Step 3: Implement `InkCanvasView.kt` and `InkStudio.kt`**
  - Preserve `1000f x 1400f` virtual page, `pressureWidth = width.coerceIn(0.5f, 40f) * (0.45f + pressure * 0.85f)`, midpoint quadratic Bézier smoothing, whole-stroke segment-intersection eraser (`radius = 22f + stroke.width`), `TOOL_TYPE_ERASER` + `BUTTON_STYLUS_PRIMARY`, single-pointer palm rejection (`ACTION_POINTER_DOWN` ignored while active), 60-step undo/redo.
  - Record `strokeStartTimeMs = event.eventTime` on `ACTION_DOWN` and compute monotonic `dtMs` from `getHistoricalEventTime(h)` and `event.eventTime`.
  - Maintain offscreen `cachedLayer: Bitmap?` invalidated only on stroke/theme/matrix changes so 120Hz `ACTION_MOVE` only draws `activePoints`.
  - Support `ScaleGestureDetector` (1.0f..3.0f) + two-finger pan when no stylus pointer is active.
  - `InkStudio.kt`: Compose wrapper with `AndroidView` + Pen/Eraser, 4 semantic ink swatch dots, Fine/Medium/Bold widths, Undo/Redo, Finger-draw toggle, Reset zoom chip when `zoom > 1.01f`, Transcribe button + Transcript badge showing stale dot if `isTranscriptStale`.

- [ ] **Step 4: Run test and verify PASS**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ink.InkCanvasViewTest"`

---

### Task 5: Opt-In On-Device ML Kit Handwriting Transcription (Timed Ink)

**Files:**
- Create: `app/src/main/java/app/almanac/journal/ink/InkTranscriber.kt`, `TranscriptionController.kt`
- Test: `app/src/test/java/app/almanac/journal/ink/TranscriptionControllerTest.kt`

**Interfaces:**
- Consumes: `InkModels`, `InkFingerprint`, `com.google.mlkit:digital-ink-recognition:19.0.0`.
- Produces:
  - `interface InkTranscriber : Closeable { suspend fun isModelDownloaded(lang: String): Boolean; suspend fun downloadModel(lang: String); suspend fun recognize(strokes: List<InkStroke>, lang: String): String }`
  - `class MlKitInkTranscriber(context: Context)` (calls `MlKit.initialize(context.applicationContext)` lazily on construction, passes `Ink.Point.create(p.x, p.y, baseMs + p.dtMs)`)
  - `class TranscriptionController(prefs, factory)`: `hasConsent(): Boolean`, `grantConsent()`, `revokeConsent()`, `state: StateFlow<TranscriptionUiState>`, `start(entryId, strokes, lang = "en-US", onResult: suspend (InkTranscript) -> Unit)`, `cancelInFlight()`

- [ ] **Step 1: Write failing transcription consent, timed-point & cancellation tests**

```kotlin
class TranscriptionControllerTest {
    @Test fun neverInitializesSdkWithoutConsentAndPassesTimedStrokes() = runTest {
        var created = 0
        val fake = FakeTranscriber(downloaded = false, output = "Morning reflection")
        val controller = TranscriptionController(InMemoryConsentStore(), factory = { created++; fake })
        assertFalse(controller.hasConsent())
        assertEquals(0, created)

        controller.grantConsent()
        var saved: InkTranscript? = null
        val strokes = listOf(InkStroke("s1", InkColorToken.INK, 3f, listOf(InkPoint(1f, 2f, 0.5f, 0), InkPoint(5f, 6f, 0.7f, 24))))
        controller.start("e-1", strokes) { saved = it }
        advanceUntilIdle()

        assertEquals(1, created)
        assertEquals(1, fake.downloadCalls)
        assertEquals(listOf(0, 24), fake.lastStrokes.single().points.map { it.dtMs })
        assertEquals("Morning reflection", saved?.text)
        assertEquals(InkFingerprint.compute(strokes), saved?.inkFingerprint)
    }

    @Test fun cancelInFlightDiscardsLateResult() = runTest {
        val gate = CompletableDeferred<String>()
        val fake = FakeTranscriber(downloaded = true, deferred = gate)
        val controller = TranscriptionController(InMemoryConsentStore(initial = true), factory = { fake })
        var invoked = false
        controller.start("e-1", sampleStrokes()) { invoked = true }
        runCurrent()
        controller.cancelInFlight()
        gate.complete("Late stale text")
        advanceUntilIdle()
        assertFalse(invoked)
    }
}
```

- [ ] **Step 2: Run test to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ink.TranscriptionControllerTest"`

- [ ] **Step 3: Implement `InkTranscriber.kt` and `TranscriptionController.kt`**
  - Bridge ML Kit `Task<T>` to `suspendCancellableCoroutine`.
  - Pass monotonic epoch timestamps per stroke (`baseMs + point.dtMs`, advancing `baseMs` between strokes by `lastDtMs + 150L`) to `Ink.Point.create(p.x, p.y, t)`.
  - Maintain `AtomicLong` generation counter; `cancelInFlight()` increments token and cancels active `Job` before checking result delivery.

- [ ] **Step 4: Run test and verify PASS**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ink.TranscriptionControllerTest"`

---

### Task 6: Secure Hub Config, API Client, Offline-First Sync Engine & WorkManager

**Files:**
- Create: `app/src/main/java/app/almanac/journal/security/SecureConfigStore.kt`
- Create: `app/src/main/java/app/almanac/journal/sync/SyncDtos.kt`, `AlmanacApiClient.kt`, `SyncEngine.kt`, `SyncWorker.kt`
- Test: `app/src/test/java/app/almanac/journal/sync/SyncEngineTest.kt`

**Interfaces:**
- Consumes: `AlmanacDatabase`, `InkFingerprint`, `InkValidator`, OkHttp, Kotlinx Serialization, WorkManager.
- Produces:
  - `SecureConfigStore`: `config: StateFlow<HubConfig>`, `save(hubBaseUrl: String, bearerToken: String?, syncEnabled: Boolean)`, `deviceId(): String`, `clearCredentials()`
  - `AlmanacApiClient`: `health(): Result<HealthDto>`, `status(): Result<StatusDto>`, `headInk(fingerprint): Result<Boolean>`, `putInk(fingerprint, jsonBytes): Result<PutInkResponseDto>`, `getInk(fingerprint): Result<ByteArray>`, `push(SyncPushRequestDto): Result<SyncPushResponseDto>`, `pull(cursor: Long, limit: Int = 200): Result<SyncPullResponseDto>`, `resolveProposal(id: String, apply: Boolean): Result<Unit>`
  - `SyncEngine`: `suspend fun syncNow(): SyncOutcome` (`Synced(pushed, pulled, conflicts)`, `Unconfigured`, `AuthFailed`, `TransientError(message)`)
  - `SyncScheduler`: `scheduleSoon(context)` (3s debounced `OneTimeWorkRequest`), `ensurePeriodic(context)` (15m `PeriodicWorkRequest`, `NetworkType.CONNECTED`)

- [ ] **Step 1: Write failing sync state-machine & conflict-preservation tests (MockWebServer + Room)**

```kotlin
@RunWith(RobolectricTestRunner::class)
class SyncEngineTest {
    private lateinit var server: MockWebServer
    private lateinit var db: AlmanacDatabase
    private lateinit var repo: JournalRepository
    private lateinit var engine: SyncEngine

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AlmanacDatabase.buildInMemory(ctx)
        repo = JournalRepository(db)
        val store = SecureConfigStore.inMemory(server.url("/journal").toString(), "test-bearer-token-24-chars-ok", syncEnabled = true)
        engine = SyncEngine(db, repo, AlmanacApiClient(store, allowTestCleartext = true), store)
    }

    @After fun tearDown() {
        db.close()
        server.shutdown()
    }

    @Test fun uploadsInkBlobBeforePushAndVerifiesHashOnPull() = runTest {
        val localDoc = InkDocument(strokes = listOf(InkStroke("s1", InkColorToken.TEAL, 3f, listOf(InkPoint(10f, 20f, 0.5f, 0)))))
        val localFp = InkFingerprint.compute(localDoc.strokes)
        val localEntry = EntryEntity.newLocal("e-1", "2026-10-20", "Local", "Body", 1000L).copy(inkFingerprint = localFp, inkStrokeCount = 1)
        repo.upsertEntry(localEntry, emptyList(), localDoc, setOf(DirtyChannel.TEXT, DirtyChannel.INK, DirtyChannel.META))

        val remoteDoc = InkDocument(strokes = listOf(InkStroke("s2", InkColorToken.INK, 2f, listOf(InkPoint(50f, 60f, 0.5f, 0)))))
        val remoteFp = InkFingerprint.compute(remoteDoc.strokes)
        val remoteJson = InkJson.encodeToString(remoteDoc)

        // 1. PUT local ink -> 200
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"fingerprint":"$localFp","strokeCount":1,"byteSize":120}"""))
        // 2. POST /api/v3/sync/push -> applied rev 1
        server.enqueue(MockResponse().setResponseCode(200).setBody("""
            {"ok":true,"results":[{"mutationId":"${db.syncDao().pendingOutbox().single().mutationId}","entity":"entry","id":"e-1","status":"applied","record":{"id":"e-1","entryDate":"2026-10-20","title":"Local","bodyMarkdown":"Body","tags":[],"mood":null,"energy":null,"starred":false,"aiVisible":true,"inkFingerprint":"$localFp","inkStrokeCount":1,"transcript":null,"conflictOfId":null,"revision":1,"syncSeq":10,"channelRevs":{"text":1,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:01.000Z","updatedAt":"2026-10-20T00:00:01.000Z","deletedAt":null}}]}
        """.trimIndent()))
        // 3. GET /api/v3/sync/pull?cursor=0&limit=200 -> returns new e-2 referencing remoteFp
        server.enqueue(MockResponse().setResponseCode(200).setBody("""
            {"ok":true,"cursor":11,"hasMore":false,"serverTime":"2026-10-20T00:00:02.000Z","entries":[{"id":"e-2","entryDate":"2026-10-20","title":"Remote","bodyMarkdown":"Hello","tags":["work"],"mood":"focused","energy":4,"starred":true,"aiVisible":true,"inkFingerprint":"$remoteFp","inkStrokeCount":1,"transcript":null,"conflictOfId":null,"revision":1,"syncSeq":11,"channelRevs":{"text":1,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:02.000Z","updatedAt":"2026-10-20T00:00:02.000Z","deletedAt":null}],"openLoops":[],"reviews":[],"proposals":[]}
        """.trimIndent()))
        // 4. GET /api/v3/ink/{remoteFp}
        server.enqueue(MockResponse().setResponseCode(200).setBody(remoteJson))

        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Synced)
        assertTrue(db.syncDao().pendingOutbox().isEmpty())
        assertEquals(11L, db.syncDao().getSyncState()?.lastPullSeq)
        assertEquals(true, db.inkBlobDao().get(localFp)?.syncedToServer)
        assertEquals(remoteFp, db.inkBlobDao().get(remoteFp)?.fingerprint)
        assertEquals(true, db.entryDao().getRaw("e-2")?.starred)
    }

    @Test fun orthogonalMergeAndServerConflictCopyAreAppliedWithoutDataLoss() = runTest {
        val orig = EntryEntity.newLocal("e-1", "2026-10-20", "Draft", "Local edit", 1000L).copy(baseRevision = 1, serverRevision = 1)
        repo.upsertEntry(orig, emptyList(), null, setOf(DirtyChannel.TEXT))
        val mid = db.syncDao().pendingOutbox().single().mutationId

        // Server reports conflict_copy and returns canonical server record + newly minted conflictCopy
        server.enqueue(MockResponse().setResponseCode(200).setBody("""
            {"ok":true,"results":[{"mutationId":"$mid","entity":"entry","id":"e-1","status":"conflict_copy","record":{"id":"e-1","entryDate":"2026-10-20","title":"Draft","bodyMarkdown":"Web edit","tags":[],"mood":null,"energy":null,"starred":false,"aiVisible":true,"inkFingerprint":null,"inkStrokeCount":0,"transcript":null,"conflictOfId":null,"revision":2,"syncSeq":20,"channelRevs":{"text":2,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:01.000Z","updatedAt":"2026-10-20T00:00:05.000Z","deletedAt":null},"conflictCopy":{"id":"e-1-copy","entryDate":"2026-10-20","title":"Draft (Conflict copy)","bodyMarkdown":"Local edit","tags":[],"mood":null,"energy":null,"starred":false,"aiVisible":true,"inkFingerprint":null,"inkStrokeCount":0,"transcript":null,"conflictOfId":"e-1","revision":1,"syncSeq":21,"channelRevs":{"text":1,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:06.000Z","updatedAt":"2026-10-20T00:00:06.000Z","deletedAt":null}}]}
        """.trimIndent()))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"cursor":21,"hasMore":false,"serverTime":"2026-10-20T00:00:06.000Z","entries":[],"openLoops":[],"reviews":[],"proposals":[]}"""))

        val outcome = engine.syncNow() as SyncOutcome.Synced
        assertEquals(1, outcome.conflicts)
        assertEquals("Web edit", db.entryDao().getRaw("e-1")?.bodyMd)
        val copy = db.entryDao().getRaw("e-1-copy")!!
        assertEquals("Local edit", copy.bodyMd)
        assertEquals("e-1", copy.conflictOfId)
        assertEquals("CONFLICT", copy.syncState)
    }

    @Test fun pullRejectsCorruptedInkBlobWithMismatchedFingerprint() = runTest {
        val doc = InkDocument(strokes = listOf(InkStroke("s1", InkColorToken.INK, 2f, listOf(InkPoint(10f, 10f, 0.5f, 0)))))
        val expectedFp = InkFingerprint.compute(doc.strokes)
        val tamperedDoc = InkDocument(strokes = listOf(InkStroke("s1", InkColorToken.CRIMSON, 2f, listOf(InkPoint(10f, 10f, 0.5f, 0)))))

        server.enqueue(MockResponse().setResponseCode(200).setBody("""
            {"ok":true,"cursor":5,"hasMore":false,"serverTime":"2026-10-20T00:00:02.000Z","entries":[{"id":"e-bad","entryDate":"2026-10-20","title":"Bad","bodyMarkdown":"","tags":[],"mood":null,"energy":null,"starred":false,"aiVisible":true,"inkFingerprint":"$expectedFp","inkStrokeCount":1,"transcript":null,"conflictOfId":null,"revision":1,"syncSeq":5,"channelRevs":{"text":1,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:02.000Z","updatedAt":"2026-10-20T00:00:02.000Z","deletedAt":null}],"openLoops":[],"reviews":[],"proposals":[]}
        """.trimIndent()))
        server.enqueue(MockResponse().setResponseCode(200).setBody(InkJson.encodeToString(tamperedDoc)))

        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.TransientError)
        assertNull(db.inkBlobDao().get(expectedFp))
        assertEquals(0L, db.syncDao().getSyncState()?.lastPullSeq ?: 0L)
    }

    @Test fun unauthorized401StopsWithoutDroppingOutbox() = runTest {
        val entry = EntryEntity.newLocal("e-1", "2026-10-20", "Note", "Keep me", 1000L)
        repo.upsertEntry(entry, emptyList(), null, setOf(DirtyChannel.TEXT))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"ok":false,"error":{"code":"unauthorized","message":"Invalid token"}}"""))

        val outcome = engine.syncNow()
        assertEquals(SyncOutcome.AuthFailed, outcome)
        assertEquals(1, db.syncDao().pendingOutbox().size)
    }
}
```

- [ ] **Step 2: Run test to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.sync.SyncEngineTest"`

- [ ] **Step 3: Implement `SecureConfigStore.kt`, `SyncDtos.kt`, `AlmanacApiClient.kt`, `SyncEngine.kt`, `SyncWorker.kt`**
  - `SecureConfigStore`: Android Keystore `AES/GCM/NoPadding` key (`almanac_hub_config_v1`, 256-bit, random 12-byte IV prepended to ciphertext, Base64 stored in `MODE_PRIVATE` prefs) behind `interface SecretCipher` so Robolectric uses `NoOpTestCipher` cleanly.
  - `SyncDtos.kt`: exact `@Serializable` DTOs matching Plan 1 Section 4 (`SyncEntryDto` w/ `starred`, `inkStrokeCount`, `conflictOfId`, `channelRevs`, nested `TranscriptDto?`; `SyncOpenLoopDto`; `SyncReviewDto` w/ `conflictOfId`; `SyncProposalDto`; `SyncPullResponseDto`; `SyncPushRequestDto`; `SyncPushResponseDto` unified `results[]`) plus `Instant.parse` / `DateTimeFormatter.ISO_INSTANT` bidirectional conversion to/from Room `Long` epoch millis.
  - `AlmanacApiClient`: Normalizes trailing slash on `hubBaseUrl` (e.g., `https://box.tailnet.ts.net/journal`), attaches `X-Almanac-Request: 1`, `X-Almanac-Device-Id`, and `Authorization: Bearer <token>` when non-blank. Rejects cleartext `http://` unless `BuildConfig.DEBUG && host in setOf("10.0.2.2", "127.0.0.1", "localhost")`. Proposal endpoints target `POST /api/v3/proposals/{id}/apply` and `POST /api/v3/proposals/{id}/reject`.
  - `SyncEngine.syncNow()` guarded by a single process `Mutex`:
    1. **Upload unsynced blobs**: Query `inkBlobDao.unsynced()`, check `HEAD /api/v3/ink/{fp}` (optional skip if `204`) or `PUT /api/v3/ink/{fp}` (accepting `200`/`201`, parsing `byteSize`), mark `syncedToServer = true`.
    2. **Push outbox**: Drain `syncDao.pendingOutbox()` in batches of 50 -> `POST /api/v3/sync/push` carrying `mutationId`, `baseRevision`, `dirtyChannels`, and entity payload (including `deletedAt` for soft deletes). Inspect `results[]`:
       - `"applied"` or `"merged"`: update local row with returned server `record`, clear pushed `dirtyChannels`, delete outbox row.
       - `"conflict_copy"`: inside one Room transaction, apply server canonical `record` AND upsert `conflictCopy` (`syncState = "CONFLICT"`, `conflictOfId = record.id`), delete outbox row (server is single creator of conflict copies on push — Android never double-creates!).
       - `"rejected"` with `code == "missing_ink_blob"`: mark matching blob `syncedToServer = false` so next cycle re-uploads it before retrying push.
    3. **Pull loop**: While `hasMore`, `GET /api/v3/sync/pull?cursor={cursor}&limit=200`. Pre-fetch any unknown `inkFingerprint` via `GET /api/v3/ink/{fp}`, validate via `InkValidator.validate` + verify `InkFingerprint.compute(doc.strokes) == fp`. Then apply pulled records atomically inside `db.withTransaction {}` (merging orthogonal local dirty channels if `local.syncState != "SYNCED"`, or emitting a local conflict copy only when pulling a concurrent remote edit over unpushed local same-channel edits) and advance `sync_state.lastPullSeq = response.cursor`.
  - `SyncWorker`: Returns `Result.success()` on `Synced`/`Unconfigured`/`AuthFailed` (writes error to `sync_state.lastError`), `Result.retry()` on `TransientError` with exponential backoff (`BackoffPolicy.EXPONENTIAL`, 30s initial).

- [ ] **Step 4: Run test and verify PASS**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.sync.SyncEngineTest"`

---

### Task 7: Fail-Closed Biometric Lock (`FLAG_SECURE`) & Private Daily Check-In Reminders

**Files:**
- Create: `app/src/main/java/app/almanac/journal/security/AppLockManager.kt`, `SecureWindowEffect.kt`
- Create: `app/src/main/java/app/almanac/journal/reminders/CheckInReminders.kt`, `CheckInReceiver.kt`
- Test: `app/src/test/java/app/almanac/journal/security/AppLockManagerTest.kt`, `app/src/test/java/app/almanac/journal/reminders/CheckInRemindersTest.kt`

**Interfaces:**
- Consumes: `androidx.biometric:biometric:1.1.0`, `FragmentActivity`, `AlarmManager`, `NotificationManager`.
- Produces:
  - `AppLockManager`: `state: StateFlow<LockState(enabled, isLocked, allowDeviceCredential, isAuthenticating)>`, `enable(activity, onResult)`, `unlock(activity, onResult)`, `disable(activity, onResult)`, `setAllowDeviceCredential(enabled)`, `lock()`, `cancelAuthentication()`
  - `@Composable fun SecureWindowEffect(enabled: Boolean)` (sets/clears `FLAG_SECURE` on both Activity window and any Compose `DialogWindowProvider` window)
  - `CheckInReminders`: `settings(ctx)`, `save(ctx, enabled, hour, minute)`, `reschedule(ctx)`, `cancel(ctx)`, `needsNotificationPermission(ctx)`, `notificationsAllowed(ctx)`, `deliver(ctx, intent)`

- [ ] **Step 1: Write failing lock & reminder tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class AppLockManagerTest {
    @Test fun startsLockedWhenEnabledRelocksOnPauseAndRequiresAuthToDisable() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("app_lock_test", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("enabled", true).commit()

        var authSuccessNext = false
        val fakeAuth = FakeBiometricDriver { callback ->
            if (authSuccessNext) callback.onSuccess() else callback.onError("Cancelled")
        }
        val manager = AppLockManager(prefs, fakeAuth)
        assertTrue(manager.state.value.enabled)
        assertTrue(manager.state.value.isLocked)

        authSuccessNext = true
        manager.unlock(mockFragmentActivity()) {}
        assertFalse(manager.state.value.isLocked)

        manager.lock()
        assertTrue(manager.state.value.isLocked)

        authSuccessNext = false
        manager.disable(mockFragmentActivity()) {}
        assertTrue(manager.state.value.enabled) // failed auth keeps lock enabled!

        authSuccessNext = true
        manager.disable(mockFragmentActivity()) {}
        assertFalse(manager.state.value.enabled)
        assertFalse(manager.state.value.isLocked)
    }

    @Test fun corruptedPreferenceFailsClosed() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("app_lock_corrupt", Context.MODE_PRIVATE)
        prefs.edit().putString("enabled", "not-a-boolean").commit()

        val manager = AppLockManager(prefs, FakeBiometricDriver {})
        assertTrue(manager.state.value.enabled)
        assertTrue(manager.state.value.isLocked)
    }
}

@RunWith(RobolectricTestRunner::class)
class CheckInRemindersTest {
    @Test fun dstSpringForwardAndFallBackNeverSkipOrDuplicateDay() {
        val ny = ZoneId.of("America/New_York")
        val springBefore = ZonedDateTime.of(2026, 3, 7, 21, 0, 0, 0, ny)
        val springNext = CheckInReminders.nextTrigger(springBefore, hour = 20, minute = 0)
        assertEquals(LocalDate.of(2026, 3, 8), springNext.toLocalDate())
        assertEquals(20, springNext.hour)

        val fallBefore = ZonedDateTime.of(2026, 10, 31, 21, 0, 0, 0, ny)
        val fallNext = CheckInReminders.nextTrigger(fallBefore, hour = 20, minute = 0)
        assertEquals(LocalDate.of(2026, 11, 1), fallNext.toLocalDate())
        assertEquals(20, fallNext.hour)
    }

    @Test fun deliveredNotificationContainsZeroJournalContentAndIsPrivate() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        CheckInReminders.save(ctx, enabled = true, hour = 20, minute = 30)
        CheckInReminders.deliver(ctx, Intent(CheckInReminders.ACTION_CHECK_IN))
        val nm = shadowOf(ctx.getSystemService(NotificationManager::class.java))
        val notification = nm.allNotifications.single()
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertTrue((notification.flags and Notification.FLAG_LOCAL_ONLY) != 0)
        val title = notification.extras.getString(Notification.EXTRA_TITLE) ?: ""
        assertEquals("Almanac", title)
    }
}
```

- [ ] **Step 2: Run tests to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.security.AppLockManagerTest" --tests "app.almanac.journal.reminders.CheckInRemindersTest"`

- [ ] **Step 3: Implement `AppLockManager.kt`, `SecureWindowEffect.kt`, `CheckInReminders.kt`, `CheckInReceiver.kt`**
  - `AppLockManager`: Uses `androidx.biometric.BiometricManager.from(ctx)` and `BiometricPrompt(activity: FragmentActivity, executor, callback)` behind a thin `BiometricDriver` interface for deterministic Robolectric testing. Bitmask = `BIOMETRIC_STRONG or BIOMETRIC_WEAK` (plus `or DEVICE_CREDENTIAL` only if user explicitly enabled fallback; omit `setNegativeButtonText` when `DEVICE_CREDENTIAL` is set to satisfy API 28–29 constraints).
  - `SecureWindowEffect`: Uses `LocalView.current`: checks `(view.parent as? DialogWindowProvider)?.window ?: view.context.findActivity()?.window` and adds/clears `WindowManager.LayoutParams.FLAG_SECURE`.
  - `CheckInReminders`: Preserves DST-safe `nextTrigger` math, `KEY_SCHEDULED_FOR` validation, `KEY_LAST_DELIVERED_DATE` dedup, generic Almanac notification copy, and `CheckInReceiver` broadcast actions.

- [ ] **Step 4: Run tests and verify PASS**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.security.AppLockManagerTest" --tests "app.almanac.journal.reminders.CheckInRemindersTest"`

---

### Task 8: App Shell, Adaptive Navigation, Home (Calendar + On This Day + Open Loops) & FTS5 Search

**Files:**
- Create: `app/src/main/java/app/almanac/journal/AlmanacApp.kt`, `MainActivity.kt`
- Create: `app/src/main/java/app/almanac/journal/ui/navigation/AlmanacNav.kt`
- Create: `app/src/main/java/app/almanac/journal/ui/home/{HomeViewModel.kt, HomeScreen.kt}`
- Create: `app/src/main/java/app/almanac/journal/ui/search/{SearchViewModel.kt, SearchScreen.kt}`
- Test: `app/src/test/java/app/almanac/journal/ui/HomeAndSearchViewModelTest.kt`

**Interfaces:**
- Consumes: `JournalRepository`, `SyncEngine`, `SyncScheduler`, `AppLockManager`, `AlmanacTheme`, `SecureWindowEffect`.
- Produces: `AppContainer` (shared singletons + `ViewModelProvider.Factory`), `AlmanacNav` routes (`home`, `search`, `reviews`, `settings`, `editor/{entryId}`), `HomeViewModel`, `SearchViewModel`.

- [ ] **Step 1: Write failing Home & Search ViewModel tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class HomeAndSearchViewModelTest {
    private lateinit var db: AlmanacDatabase
    private lateinit var repo: JournalRepository

    @Before fun setUp() {
        db = AlmanacDatabase.buildInMemory(ApplicationProvider.getApplicationContext())
        repo = JournalRepository(db)
    }
    @After fun tearDown() { db.close() }

    @Test fun homeObservesSelectedDateOnThisDayAndOpenLoopQuickComplete() = runTest {
        repo.upsertEntry(EntryEntity.newLocal("e-25", "2025-10-20", "Last year", "Old note", 100L), emptyList(), null, setOf(DirtyChannel.TEXT))
        repo.upsertEntry(EntryEntity.newLocal("e-26", "2026-10-20", "Today", "New note", 200L), emptyList(), null, setOf(DirtyChannel.TEXT))
        repo.upsertOpenLoop(OpenLoopEntity("l-1", "e-26", "call dentist", "Book dentist", "open", null, null, null, 1, 200L, 200L, null))

        val vm = HomeViewModel(repo, initialDate = LocalDate.of(2026, 10, 20))
        val state = vm.uiState.first { it.selectedDayEntries.isNotEmpty() }
        assertEquals(listOf("e-26"), state.selectedDayEntries.map { it.entry.id })
        assertEquals(listOf("e-25"), state.onThisDay.map { it.id })
        assertEquals(listOf("l-1"), state.openLoops.map { it.id })

        vm.resolveLoop("l-1")
        advanceUntilIdle()
        assertEquals("resolved", db.openLoopDao().get("l-1")?.status)
        assertTrue(db.syncDao().pendingOutbox().any { it.entityType == "open_loop" && it.entityId == "l-1" })
    }

    @Test fun searchFiltersAcrossTypedMarkdownTranscriptAndPrivateToggle() = runTest {
        repo.upsertEntry(EntryEntity.newLocal("e-pub", "2026-10-20", "Public", "Cedar grove", 100L).copy(aiVisible = true), emptyList(), null, setOf(DirtyChannel.TEXT))
        repo.upsertEntry(EntryEntity.newLocal("e-priv", "2026-10-20", "Secret", "Cedar diary", 200L).copy(aiVisible = false), emptyList(), null, setOf(DirtyChannel.TEXT))

        val vm = SearchViewModel(repo)
        vm.onQueryChange("Cedar")
        val all = vm.results.first { it.size == 2 }
        assertEquals(setOf("e-pub", "e-priv"), all.map { it.entry.id }.toSet())

        vm.setIncludePrivate(false)
        val publicOnly = vm.results.first { it.size == 1 }
        assertEquals(listOf("e-pub"), publicOnly.map { it.entry.id })
    }
}
```

- [ ] **Step 2: Run test to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ui.HomeAndSearchViewModelTest"`

- [ ] **Step 3: Implement `AlmanacApp.kt`, `MainActivity.kt`, `AlmanacNav.kt`, `Home*`, `Search*`**
  - `MainActivity : FragmentActivity()`: Calls `enableEdgeToEdge()`, applies `FLAG_SECURE` when `lockState.enabled`, locks via `LifecycleEventObserver` on `ON_PAUSE` (and calls `CheckInReminders.reschedule(this)` + `SyncScheduler.ensurePeriodic(this)` on `ON_RESUME`). When `lockState.isLocked`, renders ONLY `AlmanacLockScreen` (never composes `AlmanacNav` underneath so private text is never in the semantics/view tree).
  - `AlmanacNav`: 4 tabs (`Journal`, `Search`, `Reviews`, `Settings`) + `+` FAB on Home; switches from `NavigationBar` to `NavigationRail` on screens `>= 600.dp` wide.
  - `HomeScreen`: Almanac serif header + subtle sync status pill, interactive month calendar grid with teal entry dots + `Today` button, collapsible **On This Day** memory cards, compact **Open Loops** strip (1-tap checkbox to resolve), and selected-day entry cards (title, snippet, mood/energy chip, Private lock icon, ink/text indicator, conflict badge if `syncState == CONFLICT`).
  - `SearchScreen`: Debounced (150ms) FTS5 search bar, filter chips (`All`, `Has Ink`, `Hide Private`, active tags), result cards showing highlighted match snippets and date/title.

- [ ] **Step 4: Run test and verify PASS**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ui.HomeAndSearchViewModelTest"`

---

### Task 9: Unified Entry Editor (Markdown + Stylus Ink Studio + Transcript + Metadata + Conflict Resolution)

**Files:**
- Create: `app/src/main/java/app/almanac/journal/ui/editor/{EditorViewModel.kt, EditorScreen.kt, TranscriptSheet.kt, ConflictSheet.kt}`
- Test: `app/src/test/java/app/almanac/journal/ui/EditorViewModelTest.kt`

**Interfaces:**
- Consumes: `JournalRepository`, `InkStudio`, `TranscriptionController`, `SyncScheduler`, `SecureWindowEffect`.
- Produces: `EditorViewModel` (`uiState: StateFlow<EditorUiState>`, `updateTitle`, `updateBody`, `updateStrokes`, `updateDate`, `updateMood`, `updateEnergy`, `toggleStarred`, `togglePrivate`, `updateTags`, `saveTranscript`, `requestTranscription`, `flushNow`, `softDelete`, `resolveConflict`), `EditorScreen`, `TranscriptSheet`, `ConflictSheet`.

- [ ] **Step 1: Write failing Editor lifecycle, staleness & conflict tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class EditorViewModelTest {
    private lateinit var db: AlmanacDatabase
    private lateinit var repo: JournalRepository

    @Before fun setUp() {
        db = AlmanacDatabase.buildInMemory(ApplicationProvider.getApplicationContext())
        repo = JournalRepository(db)
    }
    @After fun tearDown() { db.close() }

    @Test fun debouncedAutosaveAndImmediatePauseFlushNeverDropEdits() = runTest {
        val vm = EditorViewModel(repo, entryId = null, initialDate = "2026-10-20")
        vm.updateTitle("Evening thoughts")
        vm.updateBody("Quiet rain outside.")
        vm.flushNow()
        advanceUntilIdle()

        val saved = db.entryDao().getRaw(vm.uiState.value.entryId)!!
        assertEquals("Evening thoughts", saved.title)
        assertEquals("Quiet rain outside.", saved.bodyMd)
        assertTrue(db.syncDao().pendingOutbox().single().changedChannels.contains("text"))
    }

    @Test fun editingInkMarksExistingTranscriptStaleAndEnqueuesInkChannel() = runTest {
        val stroke1 = InkStroke("s1", InkColorToken.INK, 3f, listOf(InkPoint(10f, 10f, 0.5f, 0)))
        val fp1 = InkFingerprint.compute(listOf(stroke1))
        val entry = EntryEntity.newLocal("e-ink", "2026-10-20", "Sketch", "Typed note", 100L)
            .copy(inkFingerprint = fp1, inkStrokeCount = 1, transcriptText = "Old transcription", transcriptFingerprint = fp1)
        repo.upsertEntry(entry, emptyList(), InkDocument(strokes = listOf(stroke1)), setOf(DirtyChannel.INK))

        val vm = EditorViewModel(repo, entryId = "e-ink", initialDate = "2026-10-20")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isTranscriptStale)

        val stroke2 = InkStroke("s2", InkColorToken.TEAL, 4f, listOf(InkPoint(30f, 40f, 0.7f, 12)))
        vm.updateStrokes(listOf(stroke1, stroke2))
        vm.flushNow()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isTranscriptStale)
        val reloaded = db.entryDao().getRaw("e-ink")!!
        assertEquals("Typed note", reloaded.bodyMd)
        assertEquals(2, reloaded.inkStrokeCount)
        assertNotNull(db.inkBlobDao().get(reloaded.inkFingerprint!!))
    }

    @Test fun privateToggleFlipsAiVisibleAndConflictResolutionClearsBadge() = runTest {
        val copy = EntryEntity.newLocal("e-copy", "2026-10-20", "Note (Conflict copy)", "Local", 100L)
            .copy(conflictOfId = "e-orig", syncState = "CONFLICT")
        repo.upsertEntry(copy, emptyList(), null, setOf(DirtyChannel.TEXT))

        val vm = EditorViewModel(repo, entryId = "e-copy", initialDate = "2026-10-20")
        advanceUntilIdle()
        vm.togglePrivate()
        vm.resolveConflict(ConflictResolution.KEEP_BOTH)
        vm.flushNow()
        advanceUntilIdle()

        val updated = db.entryDao().getRaw("e-copy")!!
        assertFalse(updated.aiVisible)
        assertNull(updated.conflictOfId)
        assertEquals("PENDING_UPSERT", updated.syncState)
    }
}
```

- [ ] **Step 2: Run test to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ui.EditorViewModelTest"`

- [ ] **Step 3: Implement `EditorViewModel.kt`, `EditorScreen.kt`, `TranscriptSheet.kt`, `ConflictSheet.kt`**
  - Non-blocking autosave: `450ms` debounced coroutine on `Dispatchers.IO`; `flushNow()` launches with `withContext(NonCancellable + Dispatchers.IO)` on `ON_PAUSE`, back navigation, and `onCleared()`, then calls `SyncScheduler.scheduleSoon()`. Tracks exact dirty channel set (`text`, `ink`, `transcript`, `meta`) since last save (`title` and `bodyMd` both mark `text`).
  - `EditorScreen`:
    - Top bar: Back, Date chip (opens `DatePickerDialog` to move entry), Star toggle, Private lock toggle (`aiVisible = false`, shows "Private · Hidden from AI/MCP"), Delete (confirmation dialog -> soft delete), Save/Sync indicator.
    - Compact metadata row: 7-token Mood selector chips (`calm`, `focused`, `grateful`, `stretched`, `flat`, `anxious`, `energized`), Energy 1–5 selector, Tag chip input.
    - Segmented switcher: **Write** (Markdown `BasicTextField` with Newsreader title + IBM Plex Sans body + lightweight formatting strip: Heading, Bullet, Quote, Checklist) vs **Ink** (`InkStudio`).
    - Conflict banner at top when `syncState == "CONFLICT"` or `conflictOfId != null`, opening `ConflictSheet` (side-by-side diff of local copy vs canonical entry: **Keep Both**, **Keep This Copy**, **Discard Copy**).
  - `TranscriptSheet`: `ModalBottomSheet` wrapped in `SecureWindowEffect(lockEnabled)`; shows stale provenance warning banner if `isTranscriptStale`, editable transcript box (manual save cancels in-flight transcription and preserves stale fingerprint), explicit ML Kit privacy opt-in dialog before first recognition, and "Replace existing transcript?" confirmation guard.

- [ ] **Step 4: Run test and verify PASS**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ui.EditorViewModelTest"`

---

### Task 10: Reviews, Open Loops & Proposals Inbox, Settings, Markdown Export & Final Verification

**Files:**
- Create: `app/src/main/java/app/almanac/journal/ui/reviews/{ReviewsViewModel.kt, ReviewsScreen.kt}`
- Create: `app/src/main/java/app/almanac/journal/ui/settings/{SettingsViewModel.kt, SettingsScreen.kt}`
- Test: `app/src/test/java/app/almanac/journal/ui/ReviewsAndSettingsTest.kt`

**Interfaces:**
- Consumes: `JournalRepository`, `AlmanacApiClient`, `SyncEngine`, `SecureConfigStore`, `AppLockManager`, `AppearancePrefs`, `CheckInReminders`, `TranscriptionController`, `MarkdownExporter`.
- Produces: `ReviewsScreen` (Reviews / Open Loops / AI Proposals), `SettingsScreen` (Hub sync, Biometric lock, Reminders, Appearance, Transcription opt-in, Export Markdown).

- [ ] **Step 1: Write failing Reviews, Proposals & Settings tests**

```kotlin
@RunWith(RobolectricTestRunner::class)
class ReviewsAndSettingsTest {
    private lateinit var server: MockWebServer
    private lateinit var db: AlmanacDatabase
    private lateinit var repo: JournalRepository
    private lateinit var api: AlmanacApiClient
    private lateinit var engine: SyncEngine

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AlmanacDatabase.buildInMemory(ctx)
        repo = JournalRepository(db)
        val store = SecureConfigStore.inMemory(server.url("/journal").toString(), "test-bearer-token-24-chars-ok", syncEnabled = true)
        api = AlmanacApiClient(store, allowTestCleartext = true)
        engine = SyncEngine(db, repo, api, store)
    }

    @After fun tearDown() {
        db.close()
        server.shutdown()
    }

    @Test fun applyProposalCallsCanonicalEndpointAndTriggersSync() = runTest {
        db.proposalDao().upsertAll(listOf(
            ProposalEntity("p-1", "Track 2 open loops", "From weekly notes", "[]", "pending", "assistant", 100L, 100L)
        ))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"cursor":1,"hasMore":false,"serverTime":"2026-10-20T00:00:00.000Z","entries":[],"openLoops":[],"reviews":[],"proposals":[]}"""))

        val vm = ReviewsViewModel(repo, api, engine)
        vm.applyProposal("p-1")
        advanceUntilIdle()

        val req = server.takeRequest()
        assertEquals("/journal/api/v3/proposals/p-1/apply", req.path)
        assertEquals("applied", db.proposalDao().get("p-1")?.status)
    }

    @Test fun testConnectionChecksHealthAndAuthStatusAndExportNotesStaleTranscript() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"status":"ready","version":3}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"ok":false,"error":{"code":"unauthorized","message":"Bad token"}}"""))

        val vm = SettingsViewModel(ApplicationProvider.getApplicationContext(), repo, api, engine)
        vm.testConnection()
        advanceUntilIdle()
        assertEquals(ConnectionStatus.AuthFailed, vm.uiState.value.connectionStatus)

        val staleEntry = EntryWithTags(
            entry = EntryEntity.newLocal("e-1", "2026-10-20", "Ink day", "Typed prose", 100L)
                .copy(inkFingerprint = "a".repeat(64), inkStrokeCount = 2, transcriptText = "Draft text", transcriptFingerprint = "b".repeat(64)),
            tags = listOf("sketch"),
        )
        val md = MarkdownExporter.export(listOf(staleEntry))
        assertTrue(md.contains("Typed prose"))
        assertTrue(md.contains("STALE"))
    }
}
```

- [ ] **Step 2: Run test to verify failure**
  Run: `./gradlew :app:testDebugUnitTest --tests "app.almanac.journal.ui.ReviewsAndSettingsTest"`

- [ ] **Step 3: Implement `ReviewsViewModel.kt`, `ReviewsScreen.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`**
  - `ReviewsScreen`: 3 segmented tabs:
    - **Reviews**: Lists Weekly/Monthly/Quarterly/Annual reviews from Room (`draft` / `finalized`) + `+ New Review` sheet with guided prompts (Highlights, Challenges, Patterns, Next Intentions) saved offline-first & synced.
    - **Open Loops**: Filterable by lowercase wire status (`open` / `resolved` / `snoozed` / `dismissed`), add manual loop (`sourceEntryId = null`), mark resolved/reopen/snooze (synced via outbox).
    - **Proposals**: Shows pending changes synced from hub (`summary` + human-readable ops list, whether authored by external MCP agents or optional built-in AI) with **Apply** and **Dismiss** buttons calling `POST /api/v3/proposals/{id}/apply|reject` (disabled with "Connect to hub to apply" notice when offline).
  - `SettingsScreen`:
    - **Almanac Hub & Sync**: Hub Base URL field, Bearer Token (masked, optional for Tailscale Serve), **Test Connection** (calls both `GET /api/v3/health` AND authenticated `GET /api/v3/op/get_status`), **Sync Now**, live `lastSyncedAt`, pending outbox count, error banner if `401`/offline.
    - **Appearance**: System / Light Linen / Dark Midnight Slate.
    - **Privacy & Security**: Biometric Lock toggle (requires auth to enable/disable), "Allow device PIN/pattern fallback" toggle.
    - **Daily Check-In**: Toggle + `TimePickerDialog` + API 33+ `POST_NOTIFICATIONS` permission launcher + notification settings fallback.
    - **Handwriting Recognition**: Consent status, privacy disclosure link, revoke consent button.
    - **Export**: "Export Readable Markdown" via `ActivityResultContracts.CreateDocument("text/markdown")` writing `MarkdownExporter.export(...)` on `Dispatchers.IO`.

- [ ] **Step 4: Run tests & full project verification gate**
  Run:
  ```bash
  ./gradlew testDebugUnitTest lintDebug assembleDebug
  ./gradlew -PalmanacAbis=arm64-v8a,armeabi-v7a assembleDebug
  ```
  Verify:
  1. All unit + Robolectric tests pass (`0 failures, 0 errors, 0 skips`).
  2. `lintDebug` passes with `0 errors`.
  3. Inspect `app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml` to confirm `MlKitInitProvider` and `EmojiCompatInitializer` are absent and `allowBackup="false"`.

---

## Pitfalls to Watch Out For
1. **ML Kit Manifest Merger**: ML Kit transitively injects `MlKitInitProvider`, which initializes Google telemetry on cold start before user consent. Keep `tools:node="remove"` on `MlKitInitProvider` in `AndroidManifest.xml` AND verify the merged manifest after adding WorkManager/Compose/Room.
2. **Compose vs Stylus `MotionEvent` Latency**: Compose `pointerInput` abstracts away `MotionEvent.getHistorical*()` and `TOOL_TYPE_ERASER`/`BUTTON_STYLUS_PRIMARY` edge cases and can drop high-frequency (120–240Hz) stylus samples. Hosting `InkCanvasView` inside `AndroidView` with offscreen `Bitmap` caching preserves native low-latency input while still integrating cleanly into Compose state.
3. **`FLAG_SECURE` Leakage on Compose Overlays**: Setting `FLAG_SECURE` only on `Activity.window` does **not** protect Compose `AlertDialog` or `ModalBottomSheet` windows (which create separate `Dialog` sub-windows). Every dialog/sheet containing private text or transcripts MUST invoke `SecureWindowEffect(lockEnabled)` inside its content lambda.
4. **Room `@Fts4` vs Real SQLite FTS5**: Room `2.6.1` has `@Fts4`, NOT `@Fts5`. Create `entries_fts USING fts5(...)` and its `AFTER INSERT/UPDATE/DELETE` triggers in `RoomDatabase.Callback.onCreate` and query via `@Query` joining `entries_fts`. Ensure `entries_fts` deletes rows when `deleted_at IS NOT NULL` so soft-deleted entries never appear in search results.
5. **BiometricPrompt Activity Type & `DEVICE_CREDENTIAL` on API 28–29**: `androidx.biometric.BiometricPrompt` requires `FragmentActivity` (not raw `ComponentActivity`), and on API 28–29 `PromptInfo.Builder` throws `IllegalArgumentException` if both `setNegativeButtonText` and `DEVICE_CREDENTIAL` are set. Branch cleanly on `allowDeviceCredential`.
6. **WorkManager + Tailnet / Self-Signed TLS**: Tailscale Serve (`*.ts.net`) uses valid Let's Encrypt certs (trusted by Android's default trust store without custom pinning). Never disable TLS verification; only permit cleartext `http://` for emulator `10.0.2.2`/`localhost`/`127.0.0.1` in `BuildConfig.DEBUG`. Handle HTTP `401` by returning `Result.success()` and surfacing a reconnect banner rather than infinite `Result.retry()` battery drain.
7. **Content-Addressed Ink Integrity**: Always validate downloaded ink JSON with `InkValidator.validate` AND verify `InkFingerprint.compute(doc.strokes) == requestedFingerprint` before persisting to `ink_blobs` or advancing `lastPullSeq`.
8. **Outbox Coalescing & Non-Blocking Saves**: Never block the main thread with `Future.get()` on pause; use `NonCancellable` coroutine flush on `Dispatchers.IO`, and coalesce duplicate unsent mutations in `sync_outbox` by merging `changedChannels` so rapid typing generates one clean push mutation.
