# Almanac Brand, Design System & Shared Contracts

> **For agentic workers:** This document is the single canonical specification for **Almanac** across Web (`almanac`) and Android (`papertrail-android` rebuilt as `app.almanac.journal`). Both implementation plans (`2026-12-14-almanac-02-web-host-mcp.md` and `2026-12-14-almanac-03-android-redesign.md`) MUST match every hex token, font family, byte offset, wire field name, enum value, and MCP tool signature in this spec verbatim.

**Goal:** Define the unified **Almanac** brand identity, Light/Dark color & typography tokens, crescent-and-rule folio iconography, canonical Ink v2 format + deterministic SHA-256 fingerprint, offline-first delta sync protocol, and 28-op Streamable-HTTP MCP surface.

**Architecture:** One canonical cross-platform contract governs both repositories: self-hosted offline editorial typography (`Newsreader`, `IBM Plex Sans`, `IBM Plex Mono`), Linen/Midnight Slate surface tokens, 4 WCAG AA-verified semantic ink tokens (`ink | teal | amber | crimson`), fixed-point big-endian Ink v2 hashing (`"ALMANAC_INK_V2\0"`), 4-channel orthogonal entry merge over `/api/v3/sync/*` + content-addressed `/api/v3/ink/:fingerprint`, and SQL-enforced `ai_visible` privacy redaction across all 28 `almanac_*` MCP tools.

**Tech Stack:** Web CSS Custom Properties (`@theme`, Tailwind CSS v4) + `@fontsource*` offline fonts; Android Compose Material 3 (`ColorScheme`, `Typography`, bundled `res/font/*.ttf`); SHA-256 binary canonicalization (Node `node:crypto` & JVM `java.security.MessageDigest`); JSON over HTTPS (Tailnet Serve + Bearer auth); Zod v4 + Streamable-HTTP MCP (`@modelcontextprotocol/server`).

## Global Constraints
- **Product Name & Tagline:** **Almanac** — *A personal chronicle of your days, rhythms, and seasonal reviews.*
- **Clean Break:** Zero backward compatibility with Papertrail v1 JSON backups, Agnes export, or `app.papertrail.journal`.
- **Local Testing Only on This Machine:** This Mac is used only for local dev/testing (`npm run dev`, disposable local Postgres container, Android unit/Robolectric/emulator testing); `deploy/hub/*` targets a separate remote hub and is only syntax-validated locally.
- **100% Functional Without AI (AI & `pgvector` Strictly Optional):** Every feature, structured workflow (dual-modality journaling, FTS search, writing rhythm/mood/theme analytics, entity directory, manual & cited open loops, deterministic reflection prompts, guided reviews, Proposals Inbox), and all **28 MCP tools** operate cleanly with zero AI API key and zero `pgvector`. Built-in AI Assistant and embeddings are strictly opt-in add-ons (`off` by default).
- **Self-Hosted Font Bundling:** Never rely on runtime CDN font fetches. Web bundles `@fontsource-variable/newsreader`, `@fontsource/ibm-plex-sans`, and `@fontsource/ibm-plex-mono`; Android bundles the OFL `.ttf` files under `app/src/main/res/font/`.
- **Ink v2 Bounds (Identical on Web & Android):** `pageWidth = 1000`, `pageHeight = 1400`, max `5,000` strokes/page, max `250,000` total points/page, max `5,242,880` bytes (5 MiB) UTF-8 JSON, `dtMs ∈ [0, 86_400_000]`. Empty strokes (`strokes.length === 0`) never persist an ink blob (`inkFingerprint = null`, `inkStrokeCount = 0`).
- **Privacy Invariant:** Per-entry `aiVisible` flag (`false` = UI `Private` badge) is hard-filtered in SQL (`WHERE ai_visible = true AND deleted_at IS NULL`) for all `ai` and `mcp:*` actors and excluded from embeddings. Direct ID access returns `404 not_found` to prevent existence leakage.

---

### 1. Design Token Sheet (Web CSS + Android Compose Material 3)

#### 1.1 Web CSS Custom Properties (`src/styles.css`, Tailwind v4 `@theme`)
- **Typography**:
  - `--font-display: "Newsreader Variable", "Newsreader", Georgia, "Times New Roman", serif;`
  - `--font-sans: "IBM Plex Sans", ui-sans-serif, system-ui, sans-serif;`
  - `--font-mono: "IBM Plex Mono", ui-monospace, SFMono-Regular, monospace;`
- **Radii & Elevation**:
  - `--radius-sm: 0.5rem; --radius-md: 0.75rem; --radius-lg: 0.9rem; --radius-xl: 1.125rem;`
  - `--shadow-panel: 0 1px 2px rgb(13 18 21 / 0.04), 0 4px 12px rgb(13 18 21 / 0.03);`

| Token | Light (`:root`, Linen) | Dark (`[data-theme="dark"]`, Midnight Slate) | Usage |
|---|---|---|---|
| `--paper` | `#F7F4EC` | `#0D1215` | App canvas / page background |
| `--surface` | `#FFFDF8` | `#141B20` | Cards, panels, editor sheet |
| `--surface-2` | `#EFECE3` | `#1C252C` | Recessed pills, table headers, hover |
| `--ink` | `#161A1D` (17.22:1) | `#ECF1F3` (15.28:1) | Primary body & display text |
| `--muted` | `#545E64` (6.53:1) | `#9BA9B2` (7.22:1) | Secondary labels, dates, subheads |
| `--faint` | `#626C73` (4.55:1 on s2) | `#85949E` (4.98:1 on s2) | Placeholders, mono metadata |
| `--line` | `#E3DEC9` | `#24313A` | Hairline borders & dividers |
| `--line-strong` | `#CFC8B4` | `#344551` | Input borders, outlined buttons |
| `--accent` | `#1B5E68` (7.25:1) | `#6FC2CE` (8.52:1) | Primary brand CTA, active nav |
| `--accent-fg` | `#F7FBFC` (7.08:1 on acc) | `#09181B` (8.88:1 on acc) | Foreground on `--accent` |
| `--accent-hover` | `#144B53` | `#8CD0DA` | Primary CTA hover |
| `--accent-soft` | `#E4F0F1` | `#162C33` | Active nav bg, subtle highlight |
| `--positive` | `#1E6B4F` (6.32:1) | `#5BC49B` (8.13:1) | Resolved loops, synced state |
| `--warn` | `#9A580F` (5.47:1) | `#E8AD52` (8.72:1) | Stale transcript, open loops, conflict |
| `--danger` | `#A63434` (6.53:1) | `#EB7A7A` (6.29:1) | Archive/destructive actions, errors |
| `--track` | `#E8E3D6` | `#202B33` | Progress tracks, segmented bg |
| `--bar` | `#1B5E68` | `#6FC2CE` | Default chart bar / fill |
| `--canvas` | `#FCF9F2` | `#11181D` | Vector ink paper background |
| `--canvas-rule` | `#E4DEC8` | `#233039` | Ruled paper guide lines (1px) |
| `--chart-1..8` | `#1B5E68`, `#1E6B4F`, `#B06A18`, `#5B4B8A`, `#A63434`, `#2E6F95`, `#8E4A6B`, `#6B7278` | `#6FC2CE`, `#5BC49B`, `#EAB159`, `#A897E3`, `#F0808A`, `#72B4DC`, `#D98CB2`, `#9BA9B2` | Recharts series |

#### 1.2 Four Semantic Ink Color Tokens (WCAG >= 4.5:1 Verified on `--canvas`)
| Token | Code (`uint8`) | Light Hex (on `#FCF9F2`) | Light Contrast | Dark Hex (on `#11181D`) | Dark Contrast |
|---|---|---|---|---|---|
| `ink` | `0` | `#1A2024` | `15.65:1` | `#EBF0F2` | `15.59:1` |
| `teal` | `1` | `#145A64` | `7.46:1` | `#6FC2CE` | `8.77:1` |
| `amber` | `2` | `#8F510A` | `5.96:1` | `#EAB159` | `9.33:1` |
| `crimson` | `3` | `#9E2A35` | `7.04:1` | `#F0808A` | `6.96:1` |

#### 1.3 Android Compose Material 3 (`AlmanacTheme.kt`)
- **`LightAlmanacColors = lightColorScheme(...)`**:
  - `background = Color(0xFFF7F4EC)`, `onBackground = Color(0xFF161A1D)`
  - `surface = Color(0xFFFFFDF8)`, `onSurface = Color(0xFF161A1D)`
  - `surfaceVariant = Color(0xFFEFECE3)`, `onSurfaceVariant = Color(0xFF545E64)`
  - `surfaceContainerLowest = Color(0xFFFFFDF8)`, `surfaceContainerLow = Color(0xFFF7F4EC)`, `surfaceContainer = Color(0xFFEFECE3)`, `surfaceContainerHigh = Color(0xFFE8E3D6)`, `surfaceContainerHighest = Color(0xFFE3DEC9)`
  - `primary = Color(0xFF1B5E68)`, `onPrimary = Color(0xFFF7FBFC)`, `primaryContainer = Color(0xFFE4F0F1)`, `onPrimaryContainer = Color(0xFF144B53)`
  - `secondary = Color(0xFF1E6B4F)`, `onSecondary = Color(0xFFF7FBFC)`, `secondaryContainer = Color(0xFFE2F1EB)`, `onSecondaryContainer = Color(0xFF154D38)`
  - `tertiary = Color(0xFF9A580F)`, `onTertiary = Color(0xFFFFFDF8)`, `tertiaryContainer = Color(0xFFF6E9D7)`, `onTertiaryContainer = Color(0xFF6E3E08)`
  - `error = Color(0xFFA63434)`, `onError = Color(0xFFFFFDF8)`, `errorContainer = Color(0xFFF9E3E3)`, `onErrorContainer = Color(0xFF7A2222)`
  - `outline = Color(0xFFCFC8B4)`, `outlineVariant = Color(0xFFE3DEC9)`
- **`DarkAlmanacColors = darkColorScheme(...)`**:
  - `background = Color(0xFF0D1215)`, `onBackground = Color(0xFFECF1F3)`
  - `surface = Color(0xFF141B20)`, `onSurface = Color(0xFFECF1F3)`
  - `surfaceVariant = Color(0xFF1C252C)`, `onSurfaceVariant = Color(0xFF9BA9B2)`
  - `surfaceContainerLowest = Color(0xFF0D1215)`, `surfaceContainerLow = Color(0xFF11181D)`, `surfaceContainer = Color(0xFF141B20)`, `surfaceContainerHigh = Color(0xFF1C252C)`, `surfaceContainerHighest = Color(0xFF24313A)`
  - `primary = Color(0xFF6FC2CE)`, `onPrimary = Color(0xFF09181B)`, `primaryContainer = Color(0xFF162C33)`, `onPrimaryContainer = Color(0xFF8CD0DA)`
  - `secondary = Color(0xFF5BC49B)`, `onSecondary = Color(0xFF072117)`, `secondaryContainer = Color(0xFF143127)`, `onSecondaryContainer = Color(0xFF86D9B8)`
  - `tertiary = Color(0xFFE8AD52)`, `onTertiary = Color(0xFF261602)`, `tertiaryContainer = Color(0xFF332512)`, `onTertiaryContainer = Color(0xFFF4C983)`
  - `error = Color(0xFFEB7A7A)`, `onError = Color(0xFF2B0A0A)`, `errorContainer = Color(0xFF3B1A1A)`, `onErrorContainer = Color(0xFFF5A3A3)`
  - `outline = Color(0xFF344551)`, `outlineVariant = Color(0xFF24313A)`
- **`LocalAlmanacExtras` (`AlmanacExtras` data class)**: `canvas` (`#FCF9F2` / `#11181D`), `canvasRule` (`#E4DEC8` / `#233039`), `faint` (`#626C73` / `#85949E`), `positive` (`#1E6B4F` / `#5BC49B`), `warn` (`#9A580F` / `#E8AD52`), `penInk` (`#1A2024` / `#EBF0F2`), `penTeal` (`#145A64` / `#6FC2CE`), `penAmber` (`#8F510A` / `#EAB159`), `penCrimson` (`#9E2A35` / `#F0808A`).
- **Compose `AlmanacTypography`**:
  - `displayLarge` (`Newsreader`, 34sp/40sp, SemiBold), `headlineLarge` (`Newsreader`, 26sp/32sp, SemiBold), `headlineMedium` (`Newsreader`, 22sp/28sp, Medium), `titleLarge` (`Newsreader`, 19sp/25sp, Medium)
  - `titleMedium` (`IBM Plex Sans`, 16sp/22sp, SemiBold), `bodyLarge` (`IBM Plex Sans`, 16sp/24sp, Normal), `bodyMedium` (`IBM Plex Sans`, 14sp/21sp, Normal), `labelLarge` (`IBM Plex Sans`, 14sp/20sp, Medium), `labelMedium` (`IBM Plex Sans`, 12sp/16sp, Medium)
  - `labelSmall` (`IBM Plex Mono`, 11sp/15sp, Medium, `fontFeatureSettings = "tnum"`).

---

### 2. Icon Spec: Almanac Crescent-and-Rule Folio Emblem

All artwork uses solid closed paths (zero thin hairlines; crisp at 16px favicon & 108dp Android adaptive safe circle `r <= 33dp`).

#### 2.1 Web `public/favicon.svg` (64×64)
```xml
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" width="64" height="64">
  <rect width="64" height="64" rx="14" fill="#1B5E68"/>
  <!-- Left folio margin rule -->
  <rect x="15.5" y="14" width="3" height="36" rx="1.5" fill="#F7F4EC"/>
  <!-- Waxing crescent moon (outer cx=35 cy=24 r=10, inner cx=40 cy=21 r=8.5) -->
  <path d="M 35.18 14.00 A 10 10 0 1 0 43.90 28.55 A 8.5 8.5 0 0 1 35.18 14.00 Z" fill="#F7F4EC"/>
  <!-- Three ruled folio lines -->
  <rect x="24" y="37.5" width="24" height="2.6" rx="1.3" fill="#F7F4EC" fill-opacity="0.95"/>
  <rect x="24" y="43.0" width="24" height="2.6" rx="1.3" fill="#F7F4EC" fill-opacity="0.78"/>
  <rect x="24" y="48.5" width="15" height="2.6" rx="1.3" fill="#F7F4EC" fill-opacity="0.62"/>
</svg>
```
*(In-app monochrome UI mark uses the exact same inner paths inside `<svg viewBox="0 0 64 64">` with `fill="currentColor"` and no background rect.)*

#### 2.2 Android Adaptive Icon (`res/mipmap-anydpi-v26/ic_launcher.xml` + `ic_launcher_round.xml`)
- **`ic_launcher_background.xml`** (`108dp × 108dp`): solid `#1B5E68` (`<path android:pathData="M0,0h108v108h-108z" android:fillColor="#1B5E68"/>`).
- **`ic_launcher_foreground.xml`** (`108dp × 108dp`, artwork scaled by `0.9375` translated `(24, 24)` — max corner radius from center `(54,54)` is `23.7dp <= 33dp` safe zone):
```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
  <group android:translateX="24" android:translateY="24" android:scaleX="0.9375" android:scaleY="0.9375">
    <path android:fillColor="#F7F4EC" android:pathData="M17,14 L17,14 A1.5,1.5 0 0,1 18.5,15.5 L18.5,48.5 A1.5,1.5 0 0,1 17,50 L17,50 A1.5,1.5 0 0,1 15.5,48.5 L15.5,15.5 A1.5,1.5 0 0,1 17,14 Z"/>
    <path android:fillColor="#F7F4EC" android:pathData="M35.18,14.00 A10,10 0 1,0 43.90,28.55 A8.5,8.5 0 0,1 35.18,14.00 Z"/>
    <path android:fillColor="#F7F4EC" android:fillAlpha="0.95" android:pathData="M25.3,37.5 L46.7,37.5 A1.3,1.3 0 0,1 48,38.8 A1.3,1.3 0 0,1 46.7,40.1 L25.3,40.1 A1.3,1.3 0 0,1 24,38.8 A1.3,1.3 0 0,1 25.3,37.5 Z"/>
    <path android:fillColor="#F7F4EC" android:fillAlpha="0.78" android:pathData="M25.3,43.0 L46.7,43.0 A1.3,1.3 0 0,1 48,44.3 A1.3,1.3 0 0,1 46.7,45.6 L25.3,45.6 A1.3,1.3 0 0,1 24,44.3 A1.3,1.3 0 0,1 25.3,43.0 Z"/>
    <path android:fillColor="#F7F4EC" android:fillAlpha="0.62" android:pathData="M25.3,48.5 L37.7,48.5 A1.3,1.3 0 0,1 39,49.8 A1.3,1.3 0 0,1 37.7,51.1 L25.3,51.1 A1.3,1.3 0 0,1 24,49.8 A1.3,1.3 0 0,1 25.3,48.5 Z"/>
  </group>
</vector>
```
- **`ic_launcher_monochrome.xml`**: Identical paths as `ic_launcher_foreground.xml` with `android:fillColor="#FFFFFF"` and `fillAlpha="1.0"` on all 5 paths so Android 13+ Material You themed icons tint uniformly.

---

### 3. Canonical Ink v2 Format & Deterministic SHA-256 Binary Fingerprint

#### 3.1 JSON Schema (`InkDocumentV2`)
```ts
export type InkColorToken = "ink" | "teal" | "amber" | "crimson";
export type InkPointV2 = [x: number, y: number, pressure: number, dtMs: number];
export interface InkStrokeV2 {
  id: string;                 // UUIDv4 (client undo/erase identity; NOT part of content fingerprint)
  colorToken: InkColorToken;
  width: number;              // finite float in [0.5, 200.0] in 1000x1400 page units
  points: InkPointV2[];       // length >= 1; x in [0,1000], y in [0,1400], pressure in [0,1], dtMs int in [0,86_400_000]
}
export interface InkDocumentV2 {
  version: 2;
  pageWidth: 1000;
  pageHeight: 1400;
  strokes: InkStrokeV2[];     // ordered bottom-to-top z-order
}
```
- **Validation Bounds (identical on Android & Server)**:
  - `version === 2`, `pageWidth === 1000`, `pageHeight === 1400`.
  - Max `5_000` strokes/page, max `250_000` total points/page, max `5_242_880` bytes (5 MiB) UTF-8 JSON.
  - All floats finite (`Number.isFinite` / `Double.isFinite`); `dtMs` integer clamped `[0, 86_400_000]`.
  - **Empty Sentinel**: `strokes.length === 0` ⇒ `inkFingerprint = null`, `inkStrokeCount = 0` (no blob persisted or uploaded).

#### 3.2 Deterministic Binary Canonicalization (`almanac-ink-v2` SHA-256)
Fixed-point big-endian byte stream (eliminates JSON float/key-order/`-0.0` drift between JS & JVM):
1. Header (15 bytes ASCII): `"ALMANAC_INK_V2\0"` (`41 4C 4D 41 4E 41 43 5F 49 4E 4B 5F 56 32 00`).
2. `pageWidth`: `uint32 BE` (`1000`).
3. `pageHeight`: `uint32 BE` (`1400`).
4. `strokeCount`: `uint32 BE` (`strokes.length`).
5. For each stroke in `strokes` order (excluding `stroke.id`):
   - `colorCode`: `uint8` (`ink=0, teal=1, amber=2, crimson=3`).
   - `widthQ`: `uint32 BE` = `floor(clamp(width, 0.5, 200.0) * 100.0 + 0.5)` (0.01 precision; explicit half-up avoids bankers' rounding divergence).
   - `pointCount`: `uint32 BE` (`stroke.points.length`).
   - For each point `[x, y, pressure, dtMs]`:
     - `xQ`: `uint32 BE` = `floor(clamp(x, 0.0, 1000.0) * 100.0 + 0.5)`
     - `yQ`: `uint32 BE` = `floor(clamp(y, 0.0, 1400.0) * 100.0 + 0.5)`
     - `pQ`: `uint16 BE` = `floor(clamp(pressure, 0.0, 1.0) * 10000.0 + 0.5)`
     - `dtQ`: `uint32 BE` = `clamp(trunc(dtMs), 0, 86_400_000)`
6. Digest = lowercase 64-char hex `SHA-256(bytes)`.

#### 3.3 Cross-Platform Golden Test Vector (MUST be asserted in both TS & Kotlin tests)
Input strokes (`pageWidth=1000, pageHeight=1400`):
- Stroke 0: `colorToken: "teal"`, `width: 3.5`, `points: [[100.25, 200.5, 0.75, 0], [112.75, 205.0, 0.825, 16]]`
- Stroke 1: `colorToken: "ink"`, `width: 2.0`, `points: [[50.0, 60.0, 0.5, 0]]`
- **Canonical byte length**: `87` bytes
- **Expected SHA-256**: `f43f1a246cdce244369602de79b8626e8858fcc59af06aea41ef99b1c3f44466`

---

### 4. Sync Protocol Contract (Offline-First Delta Sync)

Auth: Tailnet proxy OR `Authorization: Bearer <token>` on all `/api/v3/sync/*`, `/api/v3/ink/*`, and `/api/v3/proposals/*` routes. All timestamps are ISO-8601 UTC (`YYYY-MM-DDTHH:mm:ss.sssZ`).

#### 4.1 Shared Sync DTOs (TypeScript / Kotlin `@Serializable` exact field names)
```ts
export type MoodToken = "calm" | "focused" | "grateful" | "stretched" | "flat" | "anxious" | "energized";
export type EntryChannel = "text" | "ink" | "transcript" | "meta";

export interface TranscriptDto {
  text: string;
  engine: string;         // e.g. "mlkit-en-US" | "vision-llm" | "manual"
  language: string;       // BCP-47, e.g. "en-US"
  editedByUser: boolean;
  inkFingerprint: string; // 64-char hex of ink when transcribed
  updatedAt: string;
}
// Derived deterministically (never stored separately):
// transcriptStatus = !inkFingerprint ? "none" : !transcript ? "none" : transcript.inkFingerprint === inkFingerprint ? "fresh" : "stale"

export interface SyncEntryDto {
  id: string;             // UUIDv4
  entryDate: string;      // local YYYY-MM-DD
  title: string;
  bodyMarkdown: string;
  tags: string[];         // lowercase canonical slugs, sorted ascending
  mood: MoodToken | null;
  energy: number | null;  // int 1..5 or null
  starred: boolean;
  aiVisible: boolean;     // default true; false = "Private" (redacted from AI/MCP/embeddings)
  inkFingerprint: string | null;
  inkStrokeCount: number; // 0 if inkFingerprint is null
  transcript: TranscriptDto | null;
  conflictOfId: string | null;
  revision: number;       // int >= 1
  syncSeq: number;        // server monotonic BIGINT cursor
  channelRevs: { text: number; ink: number; transcript: number; meta: number };
  createdAt: string;
  updatedAt: string;
  deletedAt: string | null;
}

export interface SyncOpenLoopDto {
  id: string; sourceEntryId: string | null; quote: string; title: string;
  status: "open" | "snoozed" | "resolved" | "dismissed";
  revisitDate: string | null; resolvedByEntryId: string | null; resolutionNote: string | null;
  revision: number; syncSeq: number; createdAt: string; updatedAt: string; deletedAt: string | null;
}

export interface SyncReviewDto {
  id: string; kind: "weekly" | "monthly" | "quarterly" | "annual"; periodKey: string; // e.g. 2026-W42, 2026-10, 2026-Q4, 2026
  status: "draft" | "finalized"; title: string; bodyMarkdown: string;
  citedEntryIds: string[]; focusIntentions: string[];
  conflictOfId: string | null;
  revision: number; syncSeq: number; createdAt: string; updatedAt: string; deletedAt: string | null;
}

export interface SyncProposalDto {
  id: string; summary: string; rationale: string | null;
  changes: Array<{ op: string; args: Record<string, unknown> }>;
  status: "pending" | "applied" | "rejected";
  source: "assistant" | "mcp"; syncSeq: number; createdAt: string; updatedAt: string;
}
```

#### 4.2 Content-Addressed Ink Endpoints
- `HEAD /api/v3/ink/:fingerprint` → `204` if present for `owner`, `404` otherwise.
- `PUT /api/v3/ink/:fingerprint` (`Content-Type: application/json`, body = `InkDocumentV2`, `1 <= strokes.length <= 5000`, `<= 5 MiB`):
  - Server validates bounds + recomputes `almanac-ink-v2` SHA-256. Mismatch ⇒ `400 { ok: false, error: { code: "fingerprint_mismatch", ... } }`.
  - Stores idempotently (`ON CONFLICT DO NOTHING`) and returns `200 { ok: true, fingerprint, strokeCount, byteSize }`.
  - **Client invariant**: Always upload any new `inkFingerprint` via `PUT` *before* calling `POST /api/v3/sync/push` referencing it; if missing, server returns per-item `{ mutationId, entity: "entry", id, status: "rejected", error: { code: "missing_ink_blob", message: "..." } }` inside the `200 OK` push batch response.
- `GET /api/v3/ink/:fingerprint` → `200` raw `InkDocumentV2` JSON (`Cache-Control: private, max-age=31536000, immutable`, `ETag: "<fingerprint>"`).

#### 4.3 Delta Pull (`GET /api/v3/sync/pull?cursor=<int>&limit=<1..500, default 200>`)
Response:
```ts
{
  ok: true,
  cursor: number,         // pass back as next cursor (max syncSeq in this page, or input cursor if empty)
  hasMore: boolean,
  serverTime: string,
  entries: SyncEntryDto[],
  openLoops: SyncOpenLoopDto[],
  reviews: SyncReviewDto[],
  proposals: SyncProposalDto[]
}
```
- Ordered strictly by `sync_seq ASC` across all 4 tables (single PostgreSQL sequence `almanac_sync_seq`). Tombstones (`deletedAt != null`) are included so clients propagate soft-deletes.

#### 4.4 Delta Push (`POST /api/v3/sync/push`) & Online Proposal Decisions
Request:
```ts
{
  deviceId: string,
  mutations: Array<
    | { mutationId: string; entity: "entry"; id: string; baseRevision: number; dirtyChannels: EntryChannel[]; payload: Omit<SyncEntryDto, "revision" | "syncSeq" | "channelRevs" | "conflictOfId"> }
    | { mutationId: string; entity: "open_loop"; id: string; baseRevision: number; payload: Omit<SyncOpenLoopDto, "revision" | "syncSeq"> }
    | { mutationId: string; entity: "review"; id: string; baseRevision: number; payload: Omit<SyncReviewDto, "revision" | "syncSeq" | "conflictOfId"> }
  > // max 100 mutations per batch
}
```
Response (`200 OK`):
```ts
{
  ok: true,
  results: Array<{
    mutationId: string;
    entity: string;
    id: string;
    status: "applied" | "merged" | "conflict_copy" | "rejected";
    record?: SyncEntryDto | SyncOpenLoopDto | SyncReviewDto;
    conflictCopy?: SyncEntryDto | SyncReviewDto; // populated only when status === "conflict_copy"
    error?: { code: string; message: string };   // e.g. code === "missing_ink_blob"
  }>
}
```
- **Proposals (online-only action):** Both Web and Android act on pending proposals via `POST /api/v3/proposals/:id/apply` and `POST /api/v3/proposals/:id/reject` (never queued offline in `sync/push`).

#### 4.5 Orthogonal Channel Merge & Conflict-Copy Rules (Entries)
Channels: `text` (`title`, `bodyMarkdown`), `ink` (`inkFingerprint`, `inkStrokeCount`), `transcript` (`transcript`), `meta` (`entryDate`, `tags`, `mood`, `energy`, `starred`, `aiVisible`).
1. **Idempotency**: Server checks `almanac_sync_mutations(owner_id, mutation_id)` (**30-day TTL**); duplicate `mutationId` returns exact cached result.
2. **Insert (`row` absent)**: Insert at `revision = 1`, `channelRevs = { text:1, ink:1, transcript:1, meta:1 }` → `applied`.
3. **Fast-forward (`server.revision === baseRevision`)**: Apply `dirtyChannels` (and `deletedAt` if set), `newRev = server.revision + 1`, set `channelRevs[ch] = newRev` for each `ch ∈ dirtyChannels` → `applied`.
4. **Concurrent (`server.revision > baseRevision`)**:
   - Let `serverDirty = { ch | server.channelRevs[ch] > baseRevision }`.
   - **Disjoint channels (`dirtyChannels ∩ serverDirty == ∅`) AND neither side toggled `deletedAt`**: Auto-merge! Apply *only* `dirtyChannels` onto current server row, bump `revision`, update `channelRevs[ch] = newRev` for `ch ∈ dirtyChannels` → `merged` (returns merged `record`).
   - **Overlapping channel OR delete-vs-edit**: Preserve server row untouched. Create a deterministic conflict-copy UUID (`uuidv5(mutationId, ALMANAC_CONFLICT_NS)`) with `conflictOfId = server.id`, `title = "${payload.title} (Conflict copy)"`, full client snapshot, `deletedAt = null`, `revision = 1`, new `syncSeq` → `conflict_copy` (returns server `record` + new `conflictCopy`). Neither side ever loses a keystroke or stroke!
5. **Open Loops / Reviews**: `open_loop` uses LWW on `updatedAt` when `server.revision > baseRevision`; `review` uses the same non-destructive `conflict_copy` rule if `bodyMarkdown` diverged (`conflictOfId = server.id`, allowed by partial unique index `WHERE deleted_at IS NULL AND conflict_of_id IS NULL`).

---

### 5. Exact MCP Tool Surface (`almanac_*`, 28 Ops)

Registered in single Zod registry `src/lib/core/ops.ts`, exposed at `/journal/api/mcp` with prefix `almanac_`, annotations `{ readOnlyHint: effect === "read", destructiveHint: !!destructive, idempotentHint: effect === "read", openWorldHint: false }`.

#### Hard Privacy & Guardrail Rules (Enforced in `runOp` + SQL, NEVER prompt-only)
1. **Visibility Gate**: Whenever `ctx.actor === "ai"` or `ctx.actor.startsWith("mcp:")`, `ctx.aiRestricted = true`. Every query touching entries MUST enforce `AND e.ai_visible = true AND e.deleted_at IS NULL`. Direct ID operations (`get_entry`, `update_entry`, `append_to_entry`, `archive_entry`, `create_open_loop`, `update_open_loop`, `tag_entries`, `upsert_entity` with `entryIds`) against an `ai_visible = false` entry return `404 not_found` (identical to nonexistent UUID — zero existence leakage). Embeddings table never indexes `ai_visible = false` rows.
2. **Ink Payload Protection**: Raw `InkDocumentV2` point arrays are NEVER returned in MCP tools (only `{ hasInk, inkStrokeCount, inkFingerprint, transcriptStatus, transcript }`).
3. **Bounded Reads & Optimistic Writes**: `limit` capped (`<= 100` for entries/loops/reviews, `<= 200` for headers), `includeBody` defaults to `false` on `list_entries`, `expectedRevision` required on `update_entry`/`append_to_entry`, and MCP output truncated cleanly at 60,000 chars.
4. **UI/REST-Only Ops (`mcp: false, ai: false`)**: `set_entry_privacy`, `restore_entry`, `apply_proposal`, `reject_proposal`, `get_settings`, `update_settings`, `list_audit`, `export_markdown_ui`. No agent can ever un-redact a Private entry or self-approve a proposal.

#### Complete 28-Op MCP Registry

| # | Op Name (`almanac_*`) | Effect | Destr. | AI | Key Input Fields (Zod) | Output Summary |
|---|---|---|---|---|---|---|
| 1 | `get_overview` | read | no | yes | `date?` (`YYYY-MM-DD`, default today) | `{ today, todayEntries[], cadence, openLoops[], pendingProposalsCount, latestReview, onThisDay[] }` |
| 2 | `get_status` | read | no | yes | `{}` | `{ ok, version, today, counts: { entries, inkEntries, openLoops, reviews, pendingProposals }, syncWatermark }` |
| 3 | `list_entries` | read | no | yes | `from?, to?, tag?, mood?, hasInk?, transcriptStatus? ("fresh"\|"stale"\|"none"), starred?, includeBody=false, limit=50 (max 100), offset=0` | `{ total, items: EntrySummary[] }` (body omitted unless `includeBody=true`) |
| 4 | `get_entry` | read | no | yes | `id: uuid` | Full entry (markdown, tags, mood, energy, starred, transcript + `transcriptStatus`, ink summary, linked `openLoops[]`, `revision`); `404` if private/deleted |
| 5 | `search_entries` | read | no | yes | `q: string (1..300), mode="hybrid" ("fts"\|"semantic"\|"hybrid"), from?, to?, tag?, limit=20 (max 50)` | `{ modeUsed, hits: [{ entryId, entryDate, title, matchedIn, snippet, score }] }` (falls back gracefully to `fts` if embeddings disabled) |
| 6 | `get_on_this_day` | read | no | yes | `date?` (default today), `includeMonthsAgo=[1,6]` | `{ date, yearsAgo: EntrySummary[], monthsAgo: EntrySummary[] }` |
| 7 | `create_entry` | write | no | yes | `entryDate, title (max 200), bodyMarkdown (max 100_000), tags?: string[] (max 20), mood?, energy? (1..5), starred?` | Created `EntryDetail` (`aiVisible` always `true` for MCP/AI) |
| 8 | `append_to_entry` | write | no | yes | `id: uuid, expectedRevision: int, markdown: string (1..50_000), heading?: string` | Updated `EntryDetail` (appends separator + optional heading + markdown; `409 revision_conflict` on mismatch) |
| 9 | `update_entry` | write | no | yes | `id: uuid, expectedRevision: int, title?, bodyMarkdown?, tags?, mood?, energy?, starred?, entryDate?` | Updated `EntryDetail` (ink untouched; `409` on revision mismatch) |
| 10 | `archive_entry` | write | **yes** | yes | `id: uuid, expectedRevision?: int` | `{ id, archived: true, deletedAt }` (reversible soft-delete; never hard-deletes) |
| 11 | `list_tags` | read | no | yes | `limit=100 (max 200)` | `[{ tag, count, lastUsedDate }]` |
| 12 | `tag_entries` | write | no | yes | `entryIds: uuid[] (1..100), add?: string[], remove?: string[]` | `{ updatedCount, entryIds }` (`404` if any requested ID is private or deleted) |
| 13 | `list_entities` | read | no | yes | `kind? ("person"\|"place"\|"project"\|"topic"), status? ("suggested"\|"confirmed"), q?, limit=50 (max 200)` | `[{ id, kind, name, status, mentionCount, firstSeenDate, lastSeenDate }]` |
| 14 | `upsert_entity` | write | no | yes | `kind ("person"\|"place"\|"project"\|"topic"), name (1..120), entryIds?: uuid[] (max 100), notes?` | Upserted entity + linked count (MCP/AI defaults `status: "suggested"` on insert and enforces `404` if any `entryIds` is private/deleted) |
| 15 | `update_entity` | write | no | yes | `id: uuid, name?, kind?, status? ("confirmed"\|"dismissed"), mergeIntoId?: uuid` | Updated entity or merge summary |
| 16 | `get_writing_stats` | read | no | yes | `from, to` | `{ activeDays, totalEntries, totalWords, inkEntries, totalStrokes, byWeekday[], byHour[], heatmap: [{ date, count, words }] }` |
| 17 | `get_theme_trends` | read | no | yes | `from, to, granularity="week" ("week"\|"month"), topN=8 (max 20)` | `{ buckets: [{ period, entryCount, avgEnergy, moodCounts, topTags: [{ tag, count, sampleEntryIds[] }] }] }` |
| 18 | `list_open_loops` | read | no | yes | `status? ("open"\|"snoozed"\|"resolved"\|"dismissed"), olderThanDays?, dueBefore?, limit=50 (max 100)` | `[{ id, title, quote, sourceEntryId, sourceEntryDate, status, revisitDate, ageDays, revision }]` |
| 19 | `create_open_loop` | write | no | yes | `sourceEntryId?: uuid \| null, quote?: string (max 500), title: string (1..160), revisitDate?` | Created `OpenLoop` (`sourceEntryId` optional for standalone loops; if provided, must be `ai_visible` or returns `404`) |
| 20 | `update_open_loop` | write | no | yes | `id: uuid, status?, title?, revisitDate?, resolvedByEntryId?: uuid, resolutionNote? (max 500)` | Updated `OpenLoop` |
| 21 | `get_reflection_prompts` | read | no | yes | `date?, limit=5 (max 10)` | `[{ id, prompt, reason, provenanceType ("open_loop"\|"theme"\|"on_this_day"\|"stale_transcript"), citedEntryIds[] }]` |
| 22 | `get_review_brief` | read | no | yes | `kind ("weekly"\|"monthly"\|"quarterly"\|"annual"), periodKey` | `{ kind, periodKey, from, to, stats, moodSummary, topTags, starredEntries[], loopsOpened[], loopsResolved[], loopsStillOpen[], entryExcerpts[] }` |
| 23 | `list_reviews` | read | no | yes | `kind?, year?, status?, limit=50 (max 100)` | `[{ id, kind, periodKey, status, title, updatedAt }]` |
| 24 | `get_review` | read | no | yes | `id?: uuid, kind?, periodKey?` (either `id` or `kind+periodKey`) | Full `Review` with `bodyMarkdown`, `citedEntryIds[]`, `focusIntentions[]`, `conflictOfId`, `revision` |
| 25 | `upsert_review` | write | no | yes | `kind, periodKey, title, bodyMarkdown (max 100_000), citedEntryIds?: uuid[], focusIntentions?: string[] (max 5)` | Saved `Review` (MCP/AI always saves `status: "draft"`; refuses overwrite if existing review is `finalized` with `409 review_finalized`) |
| 26 | `list_proposals` | read | no | yes | `status? ("pending"\|"applied"\|"rejected"), limit=30 (max 100)` | `[{ id, summary, rationale, changes[], status, source, createdAt }]` |
| 27 | `create_proposal` | write | no | yes | `summary (max 240), rationale? (max 1000), changes: [{ op, args }] (1..25)` | `{ id, status: "pending", validatedChanges }` (Zod-validates every `op` is an `ai:true` write op; persists to Inbox for 1-click user Apply/Dismiss) |
| 28 | `export_markdown` | read | no | yes | `from?, to?, reviewId?, includeTranscripts=true` | `{ filename, entryCount, markdown }` (deterministic cited Markdown; notes untranscribed/stale ink honestly; excludes `ai_visible=false`) |

#### Zero-AI Deterministic Workflows & External MCP Workflows
- **Standalone (Zero LLM, Zero `pgvector`)**: Every product workflow works deterministically out of the box — dual-modality authoring & vector ink viewing, PostgreSQL FTS (`tsvector` + `pg_trgm`) & Android FTS5 search, writing cadence heatmaps & mood/energy/theme trends, manual entity directory & merging, standalone or entry-linked open loops with revisit scheduling, SQL-derived `get_reflection_prompts` (from overdue loops, active themes, stale ink transcripts, and On This Day), guided `get_review_brief` dossiers + `upsert_review` rituals, and the Proposals Inbox.
- **External MCP Agents (`almanac_*`)**: Any MCP client (e.g. Claude Code, Antigravity, stdio relay) connects directly to `/journal/api/mcp` with full access to all 28 structured tools — searching FTS, extracting/linking `suggested` entities (`upsert_entity`), surfacing open loops (`create_open_loop`), drafting period reviews (`upsert_review`), or staging batched edits in the user's Proposals Inbox (`create_proposal`) without ever requiring the built-in Web AI Assistant to be enabled.
