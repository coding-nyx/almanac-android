# Almanac Web Host, PostgreSQL, MCP, AI & Hub Deployment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the **Almanac** personal journal web host (`/Users/raj-13766/Projects/personal projects/almanac`) with PostgreSQL 17 storage (FTS core + strictly optional `pgvector`), offline-first Android sync API, in-process Streamable HTTP MCP server (**28 complete `almanac_*` tools**), standalone structured workflows (requiring zero AI), strictly optional DeepSeek/OpenAI-compatible AI assistant, crisp vector Ink v2 viewer, and config-validated deployment assets for a separate remote Tailscale/Caddy hub at `/journal/` (`127.0.0.1:3002`).

**Architecture:** Mirrors `/Users/raj-13766/Projects/personal projects/tally` v3 directly: a single Zod-typed operation registry (`src/lib/core/ops.ts`) powers TanStack Start UI queries/mutations, `/api/v3/op/:name`, `/api/mcp` (in-process Streamable HTTP MCP), and the optional AI assistant. Content-addressed ink blobs (`HEAD|GET|PUT /api/v3/ink/:fingerprint`), delta sync (`/api/v3/sync/pull|push`), and proposal apply/reject endpoints (`POST /api/v3/proposals/:id/apply|reject`) live on `/api/v3` beside `ops`. Privacy (`ai_visible = false`) is enforced at the SQL layer for all `ai` and `mcp:*` actors.

**Tech Stack:** Node 22+, TypeScript 5.7, Vite 8.2, React 19.2, TanStack Start 1.168 / Router 1.170 / Query 5.101, Nitro 3 (`node_server`), Tailwind CSS v4 (`@tailwindcss/vite`), Self-hosted OFL fonts (`@fontsource-variable/newsreader`, `@fontsource/ibm-plex-sans`, `@fontsource/ibm-plex-mono`), Radix UI Dialog, Lucide, Recharts, Sonner, Zod 4.4, `pg` 8.16, `@modelcontextprotocol/server` & `@modelcontextprotocol/client` 2.3.1, PostgreSQL 17 (+ optional `pgvector`).

**Spec:** [2026-12-14-almanac-01-brand-and-contracts.md](./2026-12-14-almanac-01-brand-and-contracts.md)

## Global Constraints
- Repo root: `/Users/raj-13766/Projects/personal projects/almanac`. Hub base path: `/journal/`. Loopback port: `127.0.0.1:3002`. Clean break: zero Papertrail v1 / Agnes compatibility code.
- **Local Testing Only on This Machine:** This Mac runs local dev (`npm run dev` on `127.0.0.1:8082`) and disposable local test PostgreSQL containers only. `deploy/hub/*` targets a separate remote host and is only syntax/build-validated locally (`docker compose config --quiet`, `npm run build:hub`) — never deployed as a persistent production stack here.
- **100% Functional Without AI (AI & `pgvector` Strictly Optional, Off by Default):** Every core and innovative workflow (dual-modality authoring, PostgreSQL FTS search, writing rhythm/mood/theme analytics, entity directory, manual/cited open loops, deterministic SQL reflection prompts, guided weekly/monthly/quarterly/annual reviews, Proposals Inbox, and all **28 MCP tools**) works completely standalone with zero AI API key and zero `pgvector`. Built-in AI chat and semantic embeddings are strictly opt-in add-ons.
- Palette: Light Linen (`#F7F4EC` paper, `#FFFDF8` surface, `#EFECE3` surface-2, `#161A1D` ink, `#545E64` muted, `#E3DEC9` line, `#1B5E68` deep teal accent, `#F7FBFC` accent-fg, `#FCF9F2` canvas, `#E4DEC8` canvas-rule) & Dark Midnight Slate (`#0D1215` paper, `#141B20` surface, `#1C252C` surface-2, `#ECF1F3` ink, `#9BA9B2` muted, `#24313A` line, `#6FC2CE` seafoam accent, `#09181B` accent-fg, `#11181D` canvas, `#233039` canvas-rule). Self-hosted fonts: `Newsreader`, `IBM Plex Sans`, `IBM Plex Mono`.
- Semantic ink tokens (`ink | teal | amber | crimson`) on `--canvas`: Light (`#1A2024`, `#145A64`, `#8F510A`, `#9E2A35`), Dark WCAG >=4.5:1 (`#EBF0F2`, `#6FC2CE`, `#EAB159`, `#F0808A`).
- Ink v2 bounds: `pageWidth = 1000`, `pageHeight = 1400`, max `5,000` strokes, max `250,000` points, max `5,242,880` bytes (5 MiB), `dtMs ∈ [0, 86_400_000]`, `stroke_count >= 1` (never PUT/store empty ink).
- Privacy invariant: entries with `ai_visible = false` are SQL-hidden from `ai` and `mcp:*` actors across all read and write ops (direct ID calls return `404 not_found`, identical to unknown UUID); never embedded in `almanac_entry_embeddings`; `set_entry_privacy` and `restore_entry` are `mcp: false, ai: false`.
- Least-privilege DB: `almanac_admin` owns schema and runs migrations; `almanac_runtime` is granted explicit per-table privileges inside each migration (no `DELETE` on `almanac_entries`, `almanac_ink_blobs`, `almanac_open_loops`, or `almanac_reviews`).
- Git hygiene: never commit secrets/dumps; never add AI attribution trailers to commits; ask user approval before running `git commit`/`git push`.

---

## File Structure Map

```text
almanac/
├── package.json, vite.config.ts, tsconfig.json, eslint.config.mjs, .prettierrc
├── .github/workflows/ci.yml
├── public/favicon.svg
├── migrations/
│   ├── 0001_core.sql                   # entries (+FTS), ink_blobs, tags, entities, settings
│   ├── 0002_loops_reviews.sql          # open_loops, reviews
│   ├── 0003_ai_audit_sync.sql          # ai conversations/messages/proposals, idempotency, sync_mutations, audit_log
│   └── 0004_embeddings_optional.sql    # optional pgvector extension + almanac_entry_embeddings (graceful if ext missing)
├── scripts/
│   ├── deployment-settings.mjs         # ALMANAC_DEPLOY_TARGET & ALMANAC_BASE_PATH (/journal/)
│   ├── migrate.mjs                     # advisory-locked SHA-256 checksum migration runner
│   ├── start-almanac.mjs               # *_FILE secret loader + Nitro server boot + unhandledRejection guard
│   └── almanac-mcp.ts                  # thin stdio <-> Streamable HTTP relay to <ALMANAC_URL>/api/mcp
├── deploy/hub/
│   ├── Dockerfile, compose.yaml, postgres.compose.yaml, tailnet-access.compose.yaml
│   ├── Caddyfile.snippet, backup-database.sh, release.sh, README.md
└── src/
    ├── router.tsx, routeTree.gen.ts, styles.css
    ├── lib/
    │   ├── api.ts, prefs.ts, error-component.tsx
    │   └── core/
    │       ├── errors.ts, dates.ts, ink.ts, privacy.ts
    │       ├── db.server.ts, auth.server.ts, settings.server.ts
    │       ├── entries.server.ts, ink.server.ts, search.server.ts, embeddings.server.ts
    │       ├── analytics.server.ts, loops.server.ts, reviews.server.ts, proposals.server.ts
    │       ├── sync.server.ts, ops.ts, http.server.ts, mcp.server.ts, ai.server.ts
    │       └── __tests__/
    │           ├── pure.test.ts        # ink fingerprint + golden vector, dates, privacy, auth, markdown
    │           └── db/
    │               ├── entries-privacy.test.ts
    │               ├── sync-conflicts.test.ts
    │               ├── loops-reviews.test.ts
    │               └── mcp-ai-proposals.test.ts
    ├── components/
    │   ├── ui/primitives.tsx           # Button, Input, Textarea, Select, Field, PageHeader, Panel, Stat, Empty, Sheet, Pill, Segmented, Progress, Switch
    │   ├── ink-viewer.tsx              # Canvas/SVG variable-width pressure ribbon viewer on --canvas + zoom/pan + dark ink re-theming
    │   ├── entry-sheet.tsx             # Quick-capture / edit sheet (Markdown, mood/energy, tags, private toggle)
    │   ├── charts.tsx, charts-impl.tsx # Lazy Recharts: writing heatmap, mood/energy line, theme trends, modality bar
    │   └── proposal-card.tsx           # Reusable 1-click Apply/Dismiss proposal card (Inbox + Assistant)
    └── routes/
        ├── __root.tsx                  # Shell, nav, theme toggle, privacy blur (`L`), quick entry (`N`), favicon
        ├── index.tsx                   # Home/Overview (stats, On This Day, open loops, pending proposals, recent)
        ├── journal.tsx                 # Calendar + Timeline + filters + quick-capture
        ├── journal_.$id.tsx            # Full Entry workspace (Markdown editor + Ink v2 viewer + editable transcript)
        ├── insights.tsx                # FTS/Semantic Search + Writing rhythm + Themes/Entities + Mood/Energy
        ├── loops.tsx                   # Open Loops triage + AI Proposals Inbox
        ├── reviews.tsx                 # Guided Weekly/Monthly/Quarterly/Annual Review ritual + On This Day
        ├── assistant.tsx               # Chat UI + persisted threads + tool trace + ProposalCards
        ├── settings.tsx                # AI provider, Sync/Bearer tokens info, Export Markdown/JSON, Audit log
        ├── api.v3.$.ts                 # TanStack Start catch-all -> handleApi
        └── api.mcp.ts                  # TanStack Start MCP route -> handleApi
```

---

### Task 1: Project Scaffolding, Design System & Pure Domain Utilities (`ink.ts`, `dates.ts`, `errors.ts`)

**Files:**
- Create: `package.json`, `vite.config.ts`, `tsconfig.json`, `eslint.config.mjs`, `.prettierrc`, `scripts/deployment-settings.mjs`, `scripts/start-almanac.mjs`, `public/favicon.svg`, `src/styles.css`, `src/lib/core/errors.ts`, `src/lib/core/dates.ts`, `src/lib/core/ink.ts`
- Test: `src/lib/core/__tests__/pure.test.ts`

**Interfaces:**
- Consumes: Node 22 built-ins (`node:crypto`, `node:test`, `node:assert/strict`), `zod ^4.4.0`.
- Produces:
  - `AppError`, `fail(code, message, status?, details?)`, `notFound(what)` (`src/lib/core/errors.ts`)
  - `todayISO()`, `isISODate(s)`, `periodBounds(kind: "weekly"|"monthly"|"quarterly"|"annual", periodKey: string): { from: string; to: string; label: string }` (`src/lib/core/dates.ts`)
  - `InkColorToken = "ink" | "teal" | "amber" | "crimson"`, `InkDocumentSchema`, `InkDocument`, `INK_MAX_BYTES = 5_242_880`, `INK_MAX_STROKES = 5_000`, `INK_MAX_POINTS = 250_000`, `canonicalInkBytes(doc: InkDocument): Uint8Array`, `canonicalInkFingerprint(doc: InkDocument): string` (`src/lib/core/ink.ts`)
  - `deploymentSettings(env?): { base: string; preset: "node_server" | "vercel" }` (`scripts/deployment-settings.mjs`)

- [ ] **Step 1: Initialize package config, Vite/Nitro/Tailwind v4, self-hosted fonts, favicon, and CSS tokens**
  - `package.json`: mirrors Tally versions (`vite ^8.2.0`, `react ^19.2.0`, `@tanstack/react-start ^1.168.60`, `@tanstack/react-router ^1.170.0`, `@tanstack/react-query ^5.101.0`, `nitro 3.0.260610-beta`, `tailwindcss ^4.3.0`, `@tailwindcss/vite ^4.3.0`, `@fontsource-variable/newsreader`, `@fontsource/ibm-plex-sans`, `@fontsource/ibm-plex-mono`, `@radix-ui/react-dialog ^1.1.15`, `lucide-react ^0.510.0`, `recharts ^2.13.0`, `sonner ^2.0.7`, `clsx ^2.1.1`, `tailwind-merge ^3.5.0`, `zod ^4.4.0`, `pg ^8.16.3`, `@modelcontextprotocol/server 2.3.1`, `@modelcontextprotocol/client 2.3.1`).
  - Scripts in `package.json`:
    ```json
    {
      "dev": "vite dev",
      "build": "vite build",
      "build:hub": "ALMANAC_DEPLOY_TARGET=node ALMANAC_BASE_PATH=/journal/ npm run build",
      "typecheck": "tsc --noEmit",
      "test": "node --experimental-strip-types --test src/lib/core/__tests__/*.test.ts",
      "test:db": "node --experimental-strip-types --test src/lib/core/__tests__/db/*.test.ts",
      "lint": "eslint .",
      "format": "prettier --write .",
      "db:migrate": "ALMANAC_ENABLED=true node scripts/migrate.mjs",
      "mcp:stdio": "node --experimental-strip-types scripts/almanac-mcp.ts"
    }
    ```
  - `vite.config.ts`: `base: deploymentSettings().base`, `server: { host: "127.0.0.1", port: 8082, strictPort: true }`, `ssr: { noExternal: ["recharts"] }`, plugins `[tailwindcss(), tanstackStart(), ...(command === "build" || isPreview ? [nitro({ preset: deploymentSettings().preset, baseURL: deploymentSettings().base })] : []), viteReact()]`.
  - `scripts/start-almanac.mjs`: loads `*_FILE` for `ALMANAC_DATABASE_URL`, `ALMANAC_ACCESS_TOKENS`, `ALMANAC_AI_API_KEY`; registers `process.on("unhandledRejection", ...)` logging without crashing silently; imports `server/index.mjs`.
  - `src/styles.css`: imports `@fontsource-variable/newsreader`, `@fontsource/ibm-plex-sans`, `@fontsource/ibm-plex-mono`, Tailwind v4 `@import "tailwindcss"`, `@custom-variant dark`, `@theme` fonts, exact Plan 1 Linen light (`:root`) & Midnight Slate dark (`@media (prefers-color-scheme: dark)` + `:root[data-theme="dark"]`) tokens including `--canvas`, `--canvas-rule`, and `--ink-stroke-ink|teal|amber|crimson` (`#1A2024/#EBF0F2`, `#145A64/#6FC2CE`, `#8F510A/#EAB159`, `#9E2A35/#F0808A`), `.privacy-blur [data-private-content]` blur filter (`filter: blur(8px); user-select: none;`), and Tally-parity `.panel`, `.btn*`, `.field`, `.seg`, `.dialog`, `.nav-link`, `.table`, `.prose-chat`.
  - `public/favicon.svg`: exact 64×64 crescent-and-rule folio emblem from Plan 1 Section 2.1.

- [ ] **Step 2: Write failing pure tests in `src/lib/core/__tests__/pure.test.ts`**
  ```ts
  import { describe, it } from "node:test";
  import assert from "node:assert/strict";
  import { canonicalInkBytes, canonicalInkFingerprint, InkDocumentSchema } from "../ink.ts";
  import { periodBounds } from "../dates.ts";

  describe("ink canonical fingerprint", () => {
    it("matches the canonical 87-byte golden SHA-256 vector from Plan 1", () => {
      const doc = InkDocumentSchema.parse({
        version: 2,
        pageWidth: 1000,
        pageHeight: 1400,
        strokes: [
          {
            id: "11111111-1111-4111-8111-111111111111",
            colorToken: "teal",
            width: 3.5,
            points: [
              [100.25, 200.5, 0.75, 0],
              [112.75, 205.0, 0.825, 16],
            ],
          },
          {
            id: "22222222-2222-4222-8222-222222222222",
            colorToken: "ink",
            width: 2.0,
            points: [[50.0, 60.0, 0.5, 0]],
          },
        ],
      });
      const bytes = canonicalInkBytes(doc);
      assert.equal(bytes.length, 87);
      assert.equal(
        canonicalInkFingerprint(doc),
        "f43f1a246cdce244369602de79b8626e8858fcc59af06aea41ef99b1c3f44466",
      );
    });

    it("produces identical SHA-256 regardless of stroke ID changes and rejects empty strokes", () => {
      const a = InkDocumentSchema.parse({
        version: 2, pageWidth: 1000, pageHeight: 1400,
        strokes: [{ id: "s1", colorToken: "teal", width: 4.5, points: [[10.1234, 20.5, 0.75, 0], [12.0, 22.0, 0.8, 16]] }],
      });
      const b = InkDocumentSchema.parse({
        version: 2, pageWidth: 1000, pageHeight: 1400,
        strokes: [{ id: "different-id", colorToken: "teal", width: 4.5, points: [[10.1234, 20.5, 0.75, 0], [12.0, 22.0, 0.8, 16]] }],
      });
      assert.equal(canonicalInkFingerprint(a), canonicalInkFingerprint(b));
      assert.throws(() => InkDocumentSchema.parse({ version: 2, pageWidth: 1000, pageHeight: 1400, strokes: [] }));
    });
  });

  describe("periodBounds", () => {
    it("resolves ISO week, month, quarter, and annual keys", () => {
      assert.deepEqual(periodBounds("monthly", "2026-10"), { from: "2026-10-01", to: "2026-10-31", label: "October 2026" });
      assert.deepEqual(periodBounds("quarterly", "2026-Q4"), { from: "2026-10-01", to: "2026-12-31", label: "Q4 2026" });
      assert.deepEqual(periodBounds("annual", "2026"), { from: "2026-01-01", to: "2026-12-31", label: "2026" });
      const wk = periodBounds("weekly", "2026-W42");
      assert.equal(wk.from, "2026-10-12");
      assert.equal(wk.to, "2026-10-18");
    });
  });
  ```

- [ ] **Step 3: Run test to verify failure**
  Run: `npm test` -> Expected: FAIL (`ERR_MODULE_NOT_FOUND` for `../ink.ts`, `../dates.ts`).

- [ ] **Step 4: Implement `errors.ts`, `dates.ts`, and `ink.ts`**
  - `src/lib/core/ink.ts`: Zod schema for `InkDocument` (`version: 2`, `pageWidth: 1000`, `pageHeight: 1400`, `strokes` length `1..5_000`, total points `<= 250_000`, `width` in `[0.5, 200]`, `x` in `[0, 1000]`, `y` in `[0, 1400]`, `pressure` in `[0, 1]`, `dtMs` int in `[0, 86_400_000]`).
  - `canonicalInkBytes(doc)` & `canonicalInkFingerprint(doc)` implement Plan 1 Section 3.2 byte-for-byte:
    ```ts
    const HEADER = Buffer.from("ALMANAC_INK_V2\0", "ascii"); // 15 bytes
    const COLOR_CODE: Record<InkColorToken, number> = { ink: 0, teal: 1, amber: 2, crimson: 3 };
    const clamp = (v: number, lo: number, hi: number) => (v < lo ? lo : v > hi ? hi : v);
    const q100 = (v: number, lo: number, hi: number) => Math.floor(clamp(v, lo, hi) * 100.0 + 0.5);
    const q10000 = (v: number, lo: number, hi: number) => Math.floor(clamp(v, lo, hi) * 10000.0 + 0.5);

    export function canonicalInkBytes(doc: InkDocument): Uint8Array {
      const totalPoints = doc.strokes.reduce((n, s) => n + s.points.length, 0);
      const buf = Buffer.allocUnsafe(15 + 12 + doc.strokes.length * 9 + totalPoints * 14);
      let off = HEADER.copy(buf, 0);
      off = buf.writeUInt32BE(doc.pageWidth, off);
      off = buf.writeUInt32BE(doc.pageHeight, off);
      off = buf.writeUInt32BE(doc.strokes.length, off);
      for (const stroke of doc.strokes) {
        buf.writeUInt8(COLOR_CODE[stroke.colorToken], off);
        off += 1;
        off = buf.writeUInt32BE(q100(stroke.width, 0.5, 200.0), off);
        off = buf.writeUInt32BE(stroke.points.length, off);
        for (const [x, y, p, dtMs] of stroke.points) {
          off = buf.writeUInt32BE(q100(x, 0.0, 1000.0), off);
          off = buf.writeUInt32BE(q100(y, 0.0, 1400.0), off);
          off = buf.writeUInt16BE(q10000(p, 0.0, 1.0), off);
          off = buf.writeUInt32BE(clamp(Math.trunc(dtMs), 0, 86_400_000), off);
        }
      }
      return buf;
    }

    export function canonicalInkFingerprint(doc: InkDocument): string {
      return createHash("sha256").update(canonicalInkBytes(doc)).digest("hex");
    }
    ```

- [ ] **Step 5: Verify**
  Run: `npm test && npm run typecheck && npm run lint` -> Expected: PASS.

---

### Task 2: PostgreSQL Schema Migrations, Pool/Tx Layer & Migration Runner

**Files:**
- Create: `migrations/0001_core.sql`, `migrations/0002_loops_reviews.sql`, `migrations/0003_ai_audit_sync.sql`, `migrations/0004_embeddings_optional.sql`, `scripts/migrate.mjs`, `src/lib/core/db.server.ts`
- Test: `src/lib/core/__tests__/db/entries-privacy.test.ts` (smoke migration + role grant test)

**Interfaces:**
- Consumes: `pg ^8.16.3`, `AppError` (`errors.ts`).
- Produces:
  - `Db`, `Ctx = { db: Db; owner: string; actor: string; aiRestricted: boolean }`, `getPool(env?)`, `setPool(pool)`, `withTx<T>(owner, actor, work, readOnly?)`, `ping()`, `num(v)`, `nullableNum(v)`, `audit(ctx, action, entity, entityId, detail?)` (`src/lib/core/db.server.ts`).
  - Monotonic workspace sequence `almanac_sync_seq` for delta sync cursors.

- [ ] **Step 1: Write `migrations/0001_core.sql` .. `migrations/0004_embeddings_optional.sql`**

```sql
-- migrations/0001_core.sql
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE SEQUENCE IF NOT EXISTS almanac_sync_seq START 1;

CREATE TABLE IF NOT EXISTS almanac_ink_blobs (
  owner_id text NOT NULL,
  fingerprint text NOT NULL CHECK (fingerprint ~ '^[a-f0-9]{64}$'),
  version smallint NOT NULL DEFAULT 2 CHECK (version = 2),
  stroke_count integer NOT NULL CHECK (stroke_count >= 1 AND stroke_count <= 5000),
  point_count integer NOT NULL CHECK (point_count >= 1 AND point_count <= 250000),
  byte_size integer NOT NULL CHECK (byte_size BETWEEN 2 AND 5242880),
  payload bytea NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, fingerprint)
);

CREATE TABLE IF NOT EXISTS almanac_entries (
  owner_id text NOT NULL,
  id uuid NOT NULL,
  entry_date date NOT NULL,
  title text NOT NULL DEFAULT '' CHECK (length(title) <= 200),
  body_markdown text NOT NULL DEFAULT '',
  ink_fingerprint text,
  ink_stroke_count integer NOT NULL DEFAULT 0 CHECK (ink_stroke_count >= 0),
  transcript_text text NOT NULL DEFAULT '',
  transcript_engine text,
  transcript_language text,
  transcript_edited_by_user boolean NOT NULL DEFAULT false,
  transcript_ink_fingerprint text,
  transcript_updated_at timestamptz,
  mood text CHECK (mood IS NULL OR mood IN ('calm','focused','grateful','stretched','flat','anxious','energized')),
  energy smallint CHECK (energy IS NULL OR energy BETWEEN 1 AND 5),
  starred boolean NOT NULL DEFAULT false,
  ai_visible boolean NOT NULL DEFAULT true,
  conflict_of_id uuid,
  -- Orthogonal per-channel revision numbers matching Plan 1 Section 4.5
  text_rev integer NOT NULL DEFAULT 1 CHECK (text_rev >= 1),
  ink_rev integer NOT NULL DEFAULT 1 CHECK (ink_rev >= 1),
  transcript_rev integer NOT NULL DEFAULT 1 CHECK (transcript_rev >= 1),
  meta_rev integer NOT NULL DEFAULT 1 CHECK (meta_rev >= 1),
  word_count integer NOT NULL DEFAULT 0,
  revision integer NOT NULL DEFAULT 1 CHECK (revision >= 1),
  sync_seq bigint NOT NULL DEFAULT nextval('almanac_sync_seq'),
  source text NOT NULL DEFAULT 'web' CHECK (source IN ('web','android','mcp','ai','import')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  deleted_at timestamptz,
  search_tsv tsvector GENERATED ALWAYS AS (
    setweight(to_tsvector('english', coalesce(title, '')), 'A') ||
    setweight(to_tsvector('english', coalesce(body_markdown, '')), 'B') ||
    setweight(to_tsvector('english', coalesce(transcript_text, '')), 'C')
  ) STORED,
  PRIMARY KEY (owner_id, id),
  FOREIGN KEY (owner_id, ink_fingerprint) REFERENCES almanac_ink_blobs(owner_id, fingerprint),
  FOREIGN KEY (owner_id, conflict_of_id) REFERENCES almanac_entries(owner_id, id)
);
CREATE INDEX IF NOT EXISTS almanac_entries_by_date ON almanac_entries(owner_id, entry_date DESC, created_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS almanac_entries_by_sync ON almanac_entries(owner_id, sync_seq);
CREATE INDEX IF NOT EXISTS almanac_entries_fts ON almanac_entries USING GIN (search_tsv);
CREATE INDEX IF NOT EXISTS almanac_entries_trgm ON almanac_entries USING GIN ((title || ' ' || body_markdown || ' ' || transcript_text) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS almanac_entries_on_this_day ON almanac_entries(owner_id, (extract(month FROM entry_date)::int), (extract(day FROM entry_date)::int)) WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS almanac_entry_tags (
  owner_id text NOT NULL,
  entry_id uuid NOT NULL,
  tag text NOT NULL CHECK (tag ~ '^[a-z0-9][a-z0-9_-]{0,47}$'),
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, entry_id, tag),
  FOREIGN KEY (owner_id, entry_id) REFERENCES almanac_entries(owner_id, id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS almanac_tags_by_tag ON almanac_entry_tags(owner_id, tag);

CREATE TABLE IF NOT EXISTS almanac_entities (
  owner_id text NOT NULL,
  id uuid NOT NULL,
  kind text NOT NULL CHECK (kind IN ('person','place','project','topic')),
  name text NOT NULL CHECK (length(name) BETWEEN 1 AND 120),
  normalized text NOT NULL,
  status text NOT NULL DEFAULT 'suggested' CHECK (status IN ('suggested','confirmed','dismissed')),
  notes text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, id),
  UNIQUE (owner_id, kind, normalized)
);

CREATE TABLE IF NOT EXISTS almanac_entry_entities (
  owner_id text NOT NULL,
  entry_id uuid NOT NULL,
  entity_id uuid NOT NULL,
  PRIMARY KEY (owner_id, entry_id, entity_id),
  FOREIGN KEY (owner_id, entry_id) REFERENCES almanac_entries(owner_id, id) ON DELETE CASCADE,
  FOREIGN KEY (owner_id, entity_id) REFERENCES almanac_entities(owner_id, id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS almanac_settings (
  owner_id text NOT NULL,
  key text NOT NULL,
  value jsonb NOT NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, key)
);

DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'almanac_runtime') THEN
    GRANT USAGE, SELECT ON SEQUENCE almanac_sync_seq TO almanac_runtime;
    GRANT SELECT, INSERT ON almanac_ink_blobs TO almanac_runtime;
    GRANT SELECT, INSERT, UPDATE ON almanac_entries TO almanac_runtime;
    GRANT SELECT, INSERT, UPDATE, DELETE ON almanac_entry_tags, almanac_entities, almanac_entry_entities, almanac_settings TO almanac_runtime;
  END IF;
END $$;
```

```sql
-- migrations/0002_loops_reviews.sql
CREATE TABLE IF NOT EXISTS almanac_open_loops (
  owner_id text NOT NULL,
  id uuid NOT NULL,
  title text NOT NULL CHECK (length(title) BETWEEN 1 AND 160),
  quote text NOT NULL DEFAULT '' CHECK (length(quote) <= 500),
  source_entry_id uuid,
  resolved_by_entry_id uuid,
  resolution_note text CHECK (resolution_note IS NULL OR char_length(resolution_note) <= 500),
  status text NOT NULL DEFAULT 'open' CHECK (status IN ('open','snoozed','resolved','dismissed')),
  revisit_date date,
  revision integer NOT NULL DEFAULT 1,
  sync_seq bigint NOT NULL DEFAULT nextval('almanac_sync_seq'),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  deleted_at timestamptz,
  PRIMARY KEY (owner_id, id),
  FOREIGN KEY (owner_id, source_entry_id) REFERENCES almanac_entries(owner_id, id),
  FOREIGN KEY (owner_id, resolved_by_entry_id) REFERENCES almanac_entries(owner_id, id)
);
CREATE INDEX IF NOT EXISTS almanac_loops_by_status ON almanac_open_loops(owner_id, status, revisit_date NULLS LAST) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS almanac_loops_by_sync ON almanac_open_loops(owner_id, sync_seq);

CREATE TABLE IF NOT EXISTS almanac_reviews (
  owner_id text NOT NULL,
  id uuid NOT NULL,
  kind text NOT NULL CHECK (kind IN ('weekly','monthly','quarterly','annual')),
  period_key text NOT NULL CHECK (period_key ~ '^(\d{4}-W(0[1-9]|[1-4]\d|5[0-3])|\d{4}-(0[1-9]|1[0-2])|\d{4}-Q[1-4]|\d{4})$'),
  status text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft','finalized')),
  title text NOT NULL DEFAULT '',
  body_markdown text NOT NULL DEFAULT '',
  focus_intentions jsonb NOT NULL DEFAULT '[]',
  cited_entry_ids uuid[] NOT NULL DEFAULT '{}',
  conflict_of_id uuid,
  revision integer NOT NULL DEFAULT 1,
  sync_seq bigint NOT NULL DEFAULT nextval('almanac_sync_seq'),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  deleted_at timestamptz,
  PRIMARY KEY (owner_id, id),
  FOREIGN KEY (owner_id, conflict_of_id) REFERENCES almanac_reviews(owner_id, id)
);
CREATE UNIQUE INDEX IF NOT EXISTS almanac_reviews_active_period_uidx
  ON almanac_reviews (owner_id, kind, period_key)
  WHERE deleted_at IS NULL AND conflict_of_id IS NULL;
CREATE INDEX IF NOT EXISTS almanac_reviews_by_sync ON almanac_reviews(owner_id, sync_seq);

DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'almanac_runtime') THEN
    GRANT SELECT, INSERT, UPDATE ON almanac_open_loops, almanac_reviews TO almanac_runtime;
  END IF;
END $$;
```

```sql
-- migrations/0003_ai_audit_sync.sql
CREATE TABLE IF NOT EXISTS almanac_ai_conversations (
  owner_id text NOT NULL,
  id uuid NOT NULL,
  title text NOT NULL DEFAULT 'New conversation',
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, id)
);
CREATE TABLE IF NOT EXISTS almanac_ai_messages (
  owner_id text NOT NULL,
  id uuid NOT NULL,
  conversation_id uuid NOT NULL,
  seq integer NOT NULL,
  role text NOT NULL CHECK (role IN ('system','user','assistant','tool')),
  content text NOT NULL DEFAULT '',
  tool_calls jsonb,
  tool_call_id text,
  name text,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, id),
  FOREIGN KEY (owner_id, conversation_id) REFERENCES almanac_ai_conversations(owner_id, id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS almanac_ai_messages_seq ON almanac_ai_messages(owner_id, conversation_id, seq);

CREATE TABLE IF NOT EXISTS almanac_proposals (
  owner_id text NOT NULL,
  id uuid NOT NULL,
  conversation_id uuid,
  source text NOT NULL DEFAULT 'assistant' CHECK (source IN ('assistant','mcp')),
  summary text NOT NULL,
  rationale text,
  changes jsonb NOT NULL,
  status text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','applied','rejected')),
  result jsonb,
  sync_seq bigint NOT NULL DEFAULT nextval('almanac_sync_seq'),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, id)
);
CREATE INDEX IF NOT EXISTS almanac_proposals_by_status ON almanac_proposals(owner_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS almanac_proposals_by_sync ON almanac_proposals(owner_id, sync_seq);

CREATE TABLE IF NOT EXISTS almanac_idempotency (
  owner_id text NOT NULL,
  key text NOT NULL,
  fingerprint text NOT NULL,
  response jsonb NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, key)
);

CREATE TABLE IF NOT EXISTS almanac_sync_mutations (
  owner_id text NOT NULL,
  mutation_id uuid NOT NULL,
  device_id text NOT NULL,
  response jsonb NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (owner_id, mutation_id)
);

CREATE TABLE IF NOT EXISTS almanac_audit_log (
  owner_id text NOT NULL,
  id bigserial PRIMARY KEY,
  at timestamptz NOT NULL DEFAULT now(),
  actor text NOT NULL,
  action text NOT NULL,
  entity text,
  entity_id text,
  detail jsonb
);
CREATE INDEX IF NOT EXISTS almanac_audit_by_owner ON almanac_audit_log(owner_id, id DESC);

DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'almanac_runtime') THEN
    GRANT SELECT, INSERT, UPDATE, DELETE ON almanac_ai_conversations, almanac_ai_messages, almanac_proposals, almanac_idempotency, almanac_sync_mutations, almanac_audit_log TO almanac_runtime;
    GRANT USAGE, SELECT ON SEQUENCE almanac_audit_log_id_seq TO almanac_runtime;
  END IF;
END $$;
```

```sql
-- migrations/0004_embeddings_optional.sql
-- Installs pgvector table only when the pgvector extension is available on the PostgreSQL server.
DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM pg_available_extensions WHERE name = 'vector') THEN
    CREATE EXTENSION IF NOT EXISTS vector;
    CREATE TABLE IF NOT EXISTS almanac_entry_embeddings (
      owner_id text NOT NULL,
      entry_id uuid NOT NULL,
      model text NOT NULL,
      content_hash text NOT NULL,
      embedding vector(1536) NOT NULL,
      updated_at timestamptz NOT NULL DEFAULT now(),
      PRIMARY KEY (owner_id, entry_id),
      FOREIGN KEY (owner_id, entry_id) REFERENCES almanac_entries(owner_id, id) ON DELETE CASCADE
    );
    CREATE INDEX IF NOT EXISTS almanac_embeddings_hnsw ON almanac_entry_embeddings USING hnsw (embedding vector_cosine_ops);
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'almanac_runtime') THEN
      GRANT SELECT, INSERT, UPDATE, DELETE ON almanac_entry_embeddings TO almanac_runtime;
    END IF;
  END IF;
END $$;
```

- [ ] **Step 2: Implement `scripts/migrate.mjs` and `src/lib/core/db.server.ts`**
  - `scripts/migrate.mjs`: identical safety model to Tally (`ALMANAC_ENABLED=true`, `pg_advisory_xact_lock(8421053)`, `almanac_schema_migrations(version, sha256)`, aborts if any applied SQL file changed).
  - `src/lib/core/db.server.ts`: `pg.types.setTypeParser(1082, v => v)`, `Pool({ max: 8, connectionTimeoutMillis: 5000, idleTimeoutMillis: 30000 })`, `withTx(owner, actor, work, readOnly)` computes `aiRestricted = actor === "ai" || actor.startsWith("mcp:")` and passes `{ db, owner, actor, aiRestricted }`.
- [ ] **Step 3: Verify against disposable Postgres container**
  Run: `docker run --rm -d --name almanac-test-pg -e POSTGRES_PASSWORD=test -e POSTGRES_DB=almanac -p 127.0.0.1:5439:5432 postgres:17-bookworm` then `ALMANAC_ENABLED=true ALMANAC_DATABASE_URL=postgres://postgres:test@127.0.0.1:5439/almanac node scripts/migrate.mjs` twice (verifying idempotency) -> Expected: PASS.

---

### Task 3: Authentication (`tailnet` | `bearer` | `dev`), Privacy Helper & Settings

**Files:**
- Create: `src/lib/core/auth.server.ts`, `src/lib/core/privacy.ts`, `src/lib/core/settings.server.ts`
- Modify: `src/lib/core/__tests__/pure.test.ts` (add auth & privacy unit tests)

**Interfaces:**
- Consumes: `db.server.ts`, `errors.ts`.
- Produces:
  - `Principal = { owner: string; actor: string; mode: "tailnet" | "bearer" | "dev" }`, `authenticate(request, env?): Principal`, `authMode(env?)`, `workspaceId(env?)` (`src/lib/core/auth.server.ts`)
  - `isAiRestricted(actor: string): boolean`, `visibilityClause(ctx: Ctx, alias?: string): string` (`src/lib/core/privacy.ts`)
  - `Settings`, `getSettings(ctx, env?)`, `updateSettings(ctx, patch)`, `aiCredentials(ctx, env?)` (`src/lib/core/settings.server.ts`)

- [ ] **Step 1: Write failing tests in `pure.test.ts` for `authenticate()`**
  - Tests: (a) `dev` mode accepts `127.0.0.1` and rejects public host with `403`; (b) `bearer` token (>=24 chars) authenticates in BOTH `bearer` and `tailnet` mode via `timingSafeEqual` SHA-256 before proxy-hop checks, rejects bad/short token with `401`; (c) `tailnet` mode verifies `ALMANAC_TRUSTED_PROXY_IPS`, 2-hop `X-Forwarded-For` (`100.64.x.y, 127.0.0.1`), `X-Forwarded-Host`, `X-Forwarded-Proto=https`, rejects `tailscale-funnel-request`, rejects cross-site write `Sec-Fetch-Site: cross-site`.
- [ ] **Step 2: Run `npm test` -> FAIL.**
- [ ] **Step 3: Implement `auth.server.ts`, `privacy.ts`, `settings.server.ts`**
  - `auth.server.ts`: reads `ALMANAC_ACCESS_TOKENS` or `ALMANAC_ACCESS_TOKENS_FILE` (supports optional `label:secret` format so audit logs record `token:<label>` without exposing the secret).
  - `privacy.ts`: `visibilityClause(ctx, alias = "e")` returns `ctx.aiRestricted ? \`AND ${alias}.ai_visible = true\` : ""`.
  - `settings.server.ts`: defaults `{ theme: "system", weekStart: "monday", ai: { provider: "deepseek", baseUrl: "https://api.deepseek.com", model: "deepseek-chat", embeddingsEnabled: false, embeddingModel: "text-embedding-3-small", hasKey: false }, privacy: { defaultAiVisible: true } }`.
- [ ] **Step 4: Run `npm test && npm run typecheck` -> PASS.**

---

### Task 4: Entries, Content-Addressed Ink Blobs, Tags, Entities & FTS/pgvector Search

**Files:**
- Create: `src/lib/core/ink.server.ts`, `src/lib/core/entries.server.ts`, `src/lib/core/embeddings.server.ts`, `src/lib/core/search.server.ts`
- Create: `src/lib/core/__tests__/db/entries-privacy.test.ts`

**Interfaces:**
- Consumes: `db.server.ts`, `ink.ts`, `privacy.ts`, `settings.server.ts`, `errors.ts`.
- Produces:
  - `hasInkBlob(ctx, fingerprint): Promise<boolean>`, `putInkBlob(ctx, fingerprint, rawJsonBytes): Promise<{ ok: true; fingerprint: string; strokeCount: number; byteSize: number; existing: boolean }>`, `getInkBlob(ctx, fingerprint): Promise<Buffer>` (`ink.server.ts`)
  - `EntryView`, `listEntries(ctx, filter)`, `getEntry(ctx, id)`, `createEntry(ctx, input)`, `updateEntry(ctx, input)`, `appendToEntry(ctx, input)`, `archiveEntry(ctx, { id, expectedRevision? })`, `restoreEntry(ctx, id)`, `setEntryPrivacy(ctx, id, aiVisible)`, `getOnThisDay(ctx, date?, includeMonthsAgo?)`, `listTags(ctx, limit?)`, `tagEntries(ctx, { entryIds, add?, remove? })`, `listEntities(ctx, filter)`, `upsertEntity(ctx, input)`, `updateEntity(ctx, id, patch)` (`entries.server.ts`)
  - `hasPgVector(ctx)`, `syncEntryEmbedding(ctx, entryId, env?)`, `deleteEntryEmbedding(ctx, entryId)` (`embeddings.server.ts`)
  - `searchEntries(ctx, { q, mode: "fts"|"semantic"|"hybrid", from?, to?, tag?, limit?, offset? }, env?)` (`search.server.ts`)

- [ ] **Step 1: Write failing DB integration tests in `src/lib/core/__tests__/db/entries-privacy.test.ts`**
  ```ts
  // Key assertions:
  // 1. Create public entry E1 and private entry E2 (aiVisible: false) as actor "ui".
  // 2. As actor "mcp:claude" and "ai":
  //    - listEntries() returns only E1; listTags() counts reflect E1 only.
  //    - getEntry(E2.id), updateEntry({ id: E2.id, ... }), appendToEntry({ id: E2.id, ... }),
  //      archiveEntry({ id: E2.id }), and tagEntries({ entryIds: [E2.id], add: ["x"] })
  //      all throw AppError("not_found", ..., 404).
  //    - searchEntries({ q: E2_secret_word, mode: "fts" }) returns 0 hits.
  //    - getOnThisDay() excludes E2.
  // 3. putInkBlob rejects empty strokes (400), mismatched SHA-256 (400), >5MiB (413), and deduplicates identical blobs.
  // 4. Transcript staleness: transcriptStatus === (!inkFingerprint || !transcript ? "none" : transcript.inkFingerprint === inkFingerprint ? "fresh" : "stale").
  // 5. setEntryPrivacy(E1.id, false) deletes any row in almanac_entry_embeddings and hides E1 from MCP immediately.
  ```
- [ ] **Step 2: Run `npm run test:db` -> FAIL.**
- [ ] **Step 3: Implement `ink.server.ts`, `entries.server.ts`, `embeddings.server.ts`, `search.server.ts`**
  - `ink.server.ts`: checks byte length `<= 5_242_880` before parsing JSON (413), parses & validates `InkDocumentSchema` (`1..5_000` strokes, `<= 250_000` points), verifies `canonicalInkFingerprint(doc) === fingerprint` (400 on mismatch), inserts with `ON CONFLICT DO NOTHING`, and returns `{ ok: true, fingerprint, strokeCount, byteSize, existing }`. `hasInkBlob` returns boolean for `HEAD /api/v3/ink/:fingerprint`.
  - `entries.server.ts`:
    - `updateEntry` & `appendToEntry` require `expectedRevision` (`409 revision_conflict` on mismatch); `appendToEntry` supports optional `heading` and appends `\n\n---\n\n` + heading + markdown.
    - Increments `revision`, `sync_seq = nextval('almanac_sync_seq')`, and specific per-channel revision (`text_rev`, `ink_rev`, `transcript_rev`, `meta_rev`) on every write.
    - **All** direct-ID reads & writes (`getEntry`, `updateEntry`, `appendToEntry`, `archiveEntry`, `tagEntries`, `upsertEntity` with `entryIds`) filter `WHERE owner_id = $1 AND id = $2 AND deleted_at IS NULL ${visibilityClause(ctx, "e")}` and throw `notFound("Entry")` (`404`) when no row matches, preventing existence leakage for `ai_visible = false` entries. `upsertEntity` defaults `status = "suggested"` when called by `ai` or `mcp:*`.
    - `archiveEntry` sets `deleted_at = now()`, bumps `revision` & `sync_seq` (never SQL `DELETE`); `restoreEntry` requires `!ctx.aiRestricted` and clears `deleted_at`.
    - `setEntryPrivacy` throws `403 forbidden` if `ctx.aiRestricted`, flips `ai_visible`, bumps `revision`, `meta_rev`, & `sync_seq`, and calls `deleteEntryEmbedding` when set to `false`.
  - `search.server.ts`: `fts` uses `websearch_to_tsquery('english', $q)` + `ts_rank_cd` + `ts_headline` with `pg_trgm` fallback for short/partial queries; `semantic` checks `hasPgVector(ctx)` + embeddings config and runs cosine distance (`<=>`) joined to `almanac_entries` with `AND e.deleted_at IS NULL ${visibilityClause(ctx, "e")}`; `hybrid` combines FTS + semantic via Reciprocal Rank Fusion (RRF), gracefully falling back to `fts` if `pgvector` or embeddings are disabled.
- [ ] **Step 4: Run `npm run test:db` -> PASS.**

---

### Task 5: Analytics, Open Loops, Reflection Prompts, Reviews & Proposals

**Files:**
- Create: `src/lib/core/analytics.server.ts`, `src/lib/core/loops.server.ts`, `src/lib/core/reviews.server.ts`, `src/lib/core/proposals.server.ts`
- Create: `src/lib/core/__tests__/db/loops-reviews.test.ts`

**Interfaces:**
- Consumes: `db.server.ts`, `privacy.ts`, `dates.ts`, `entries.server.ts`.
- Produces:
  - `getOverview(ctx, date?)`, `getWritingStats(ctx, { from, to })`, `getThemeTrends(ctx, { from, to, granularity: "week"|"month", topN?: number })` (`analytics.server.ts`)
  - `listOpenLoops(ctx, filter)`, `createOpenLoop(ctx, input)`, `updateOpenLoop(ctx, id, patch)`, `getReflectionPrompts(ctx, { date?, limit? })` (`loops.server.ts`)
  - `getReviewBrief(ctx, { kind, periodKey })`, `listReviews(ctx, filter)`, `getReview(ctx, idOrPeriod)`, `upsertReview(ctx, input)`, `exportMarkdown(ctx, filter)` (`reviews.server.ts`)
  - `listProposals(ctx, filter)`, `createProposal(ctx, input)`, `applyProposal(ctx, id, actor)`, `rejectProposal(ctx, id)` (`proposals.server.ts`)

- [ ] **Step 1: Write failing DB tests in `loops-reviews.test.ts`**
  - Assertions:
    - (a) Manual open loops (`source_entry_id IS NULL`) appear in `listOpenLoops` for both UI and MCP, while loops referencing a private entry (`ai_visible = false`) are hidden from `mcp:*`/`ai` actors in `listOpenLoops` and `getReflectionPrompts`, and `createOpenLoop` / `updateOpenLoop` against a private `sourceEntryId` returns `404 not_found` for `mcp:*`/`ai`;
    - (b) `upsertReview` called by `mcp:*` or `ai` actor enforces `status = "draft"` and rejects overwriting a `"finalized"` review with `409 review_finalized`;
    - (c) `getReviewBrief` returns stats, top tags, moodCounts, energy average, starred entries, loop counts, and bounded excerpts — excluding private entries for `ai`/`mcp:*`;
    - (d) `exportMarkdown` strips private entries for `mcp:*` and preserves them for `ui`.
- [ ] **Step 2: Run `npm run test:db` -> FAIL.**
- [ ] **Step 3: Implement `analytics.server.ts`, `loops.server.ts`, `reviews.server.ts`, `proposals.server.ts`**
  - `listOpenLoops` uses `LEFT JOIN almanac_entries e ON e.owner_id = l.owner_id AND e.id = l.source_entry_id` with `AND (l.source_entry_id IS NULL OR (e.deleted_at IS NULL ${visibilityClause(ctx, "e")}))` so manual/standalone loops (`source_entry_id IS NULL`) are preserved while loops tied to private or deleted entries are safely redacted for AI/MCP. `createOpenLoop` treats `sourceEntryId` as optional/nullable and enforces `visibilityClause` + `404 not_found` whenever provided.
  - `getReflectionPrompts(ctx, { date, limit = 5 })` and `getReviewBrief(ctx, { kind, periodKey })` are **100% deterministic SQL/domain functions requiring zero LLM calls**: `getReflectionPrompts` surfaces 1..10 grounded prompts (`"open_loop" | "theme" | "on_this_day" | "stale_transcript"`) with `citedEntryIds[]` strictly excluding `ai_visible = false` entries when `ctx.aiRestricted`.
  - `proposals.server.ts`: `createProposal` validates every `{ op, args }` against `ops[op].input`, rejects unknown/read-only/`ai: false` ops (`set_entry_privacy`, `restore_entry`, `update_settings`, `create_proposal`), persists to `almanac_proposals` (`status='pending'`, `source = ctx.actor.startsWith("mcp:") ? "mcp" : "assistant"`, bumping `sync_seq`). `applyProposal` executes each op via `runOp` with `actor = "ui"`, marks `applied` only if all succeed.
- [ ] **Step 4: Run `npm run test:db` -> PASS.**

---

### Task 6: Offline-First Sync Engine (`/api/v3/sync/pull`, `/api/v3/sync/push`)

**Files:**
- Create: `src/lib/core/sync.server.ts`
- Create: `src/lib/core/__tests__/db/sync-conflicts.test.ts`

**Interfaces:**
- Consumes: `db.server.ts`, `entries.server.ts`, `ink.server.ts`, `loops.server.ts`, `reviews.server.ts`, `errors.ts`.
- Produces:
  - `SyncPullResult = { ok: true; cursor: number; hasMore: boolean; serverTime: string; entries: SyncEntryDto[]; openLoops: SyncOpenLoopDto[]; reviews: SyncReviewDto[]; proposals: SyncProposalDto[] }`
  - `SyncPushRequest = { deviceId: string; mutations: SyncMutation[] }`
  - `SyncPushResult = { ok: true; results: Array<{ mutationId: string; entity: string; id: string; status: "applied" | "merged" | "conflict_copy" | "rejected"; record?: SyncEntryDto | SyncOpenLoopDto | SyncReviewDto; conflictCopy?: SyncEntryDto | SyncReviewDto; error?: { code: string; message: string } }> }`
  - `syncPull(ctx, { cursor: number, limit: number }): Promise<SyncPullResult>`
  - `syncPush(ctx, input: SyncPushRequest): Promise<SyncPushResult>`

- [ ] **Step 1: Write failing DB tests in `sync-conflicts.test.ts`**
  - Assertions:
    1. **Delta pull**: returns all records with `sync_seq > cursor` ordered by `sync_seq ASC` (including soft-deleted tombstones where `deleted_at IS NOT NULL`) with integer `cursor`, `hasMore`, `serverTime`, and nested `transcript: TranscriptDto | null`.
    2. **Idempotent push**: replaying the same `mutationId` returns the cached `results` entry without bumping `revision` or duplicating data.
    3. **Orthogonal channel merge**: Entry at rev 1 (`channelRevs = { text:1, ink:1, transcript:1, meta:1 }`); Device A updates `text` (rev 2, `textRev: 2`); Device B pushes `dirtyChannels: ["ink"]` with `baseRevision: 1`. Server sees `serverDirty = { "text" }` disjoint from `["ink"]`, cleanly merges Device B's ink onto rev 2 -> rev 3 (`status: "merged"`, `record` returned), zero conflict copy, zero data loss.
    4. **True conflict -> non-destructive conflict copy**: Entry at rev 1; Device A edits `text` to "A" (rev 2); Device B edits `text` to "B" (`dirtyChannels: ["text"]`, `baseRevision: 1`). Server keeps rev 2 ("A") intact, creates a deterministic conflict copy (`uuidv5(mutationId, ALMANAC_CONFLICT_NS)`) with `conflictOfId = originalId`, `bodyMarkdown = "B"`, `title = "<title> (Conflict copy)"`, bumps `sync_seq`, and returns `{ status: "conflict_copy", record, conflictCopy }`.
    5. **Missing ink blob guard**: pushing an entry referencing an `inkFingerprint` not yet uploaded via `PUT /api/v3/ink/:fingerprint` returns `200 OK` batch with per-item `{ status: "rejected", error: { code: "missing_ink_blob", message: ... } }`.
- [ ] **Step 2: Run `npm run test:db` -> FAIL.**
- [ ] **Step 3: Implement `src/lib/core/sync.server.ts`**
  - Runs each mutation in deterministic order inside a transaction (`SELECT ... FOR UPDATE` on target row). Checks `almanac_sync_mutations` first for idempotency. Implements Plan 1 Section 4.5 exact 4-channel revision matrix (`text_rev`, `ink_rev`, `transcript_rev`, `meta_rev` with `text={title,bodyMarkdown}`, `ink={inkFingerprint,inkStrokeCount}`, `transcript={transcript}`, `meta={entryDate,tags,mood,energy,starred,aiVisible}`); merges disjoint channels automatically and creates server-side conflict copies on same-channel overlap or delete-vs-edit. Prunes `almanac_sync_mutations` older than 30 days.
- [ ] **Step 4: Run `npm run test:db` -> PASS.**

---

### Task 7: Operation Registry (`ops.ts`), HTTP Router, Streamable HTTP MCP & Stdio Relay

**Files:**
- Create: `src/lib/core/ops.ts`, `src/lib/core/http.server.ts`, `src/lib/core/mcp.server.ts`, `src/routes/api.v3.$.ts`, `src/routes/api.mcp.ts`, `scripts/almanac-mcp.ts`
- Create: `src/lib/core/__tests__/db/mcp-ai-proposals.test.ts`

**Interfaces:**
- Consumes: all `*.server.ts` modules from Tasks 2-6, `@modelcontextprotocol/server`, `@modelcontextprotocol/client`.
- Produces:
  - `Op`, `ops`, `opList(filter?: { ai?: boolean; mcp?: boolean })`, `jsonSchemaFor(op)`, `runOp(name, rawArgs, { owner, actor, idempotencyKey? })` (`ops.ts`)
  - `handleApi(request, env?): Promise<Response>` (`http.server.ts`)
  - `mcpHandler(principal): McpHttpHandler` (`mcp.server.ts`)

- [ ] **Step 1: Register the complete operation surface in `src/lib/core/ops.ts`**
  - **Exact 28 MCP-exposed ops (`mcp: true`, prefixed `almanac_*` in `mcp.server.ts`) matching Plan 1 Section 5**:
    - Overview & Entries (10): `get_overview` (R,ai), `get_status` (R,ai), `list_entries` (R,ai), `get_entry` (R,ai), `search_entries` (R,ai), `get_on_this_day` (R,ai), `create_entry` (W,ai), `append_to_entry` (W,ai), `update_entry` (W,ai), `archive_entry` (W,destructive,ai)
    - Tags, Entities & Analysis (7): `list_tags` (R,ai), `tag_entries` (W,ai), `list_entities` (R,ai), `upsert_entity` (W,ai), `update_entity` (W,ai), `get_writing_stats` (R,ai), `get_theme_trends` (R,ai)
    - Open Loops & Prompts (4): `list_open_loops` (R,ai), `create_open_loop` (W,ai), `update_open_loop` (W,ai), `get_reflection_prompts` (R,ai)
    - Review Rituals (4): `get_review_brief` (R,ai), `list_reviews` (R,ai), `get_review` (R,ai), `upsert_review` (W,ai)
    - Proposals & Export (3): `list_proposals` (R,ai), `create_proposal` (W,ai), `export_markdown` (R,ai)
  - **Owner/UI-only ops (`mcp: false, ai: false`) — 5 ops**: `set_entry_privacy`, `restore_entry`, `get_settings`, `update_settings`, `list_audit`.
  - Write idempotency in `runOp`: SHA-256 fingerprint in `almanac_idempotency` (2-day TTL, 409 on conflict).
- [ ] **Step 2: Implement `http.server.ts`, `mcp.server.ts`, routes, and `scripts/almanac-mcp.ts`**
  - `http.server.ts` routes:
    - `GET /api/v3/health` (unauthenticated `{ ok: true, status: "ready", version: 3 }`)
    - `GET /api/v3/ops`, `GET|POST /api/v3/op/:name`
    - `GET /api/v3/sync/pull`, `POST /api/v3/sync/push`
    - `HEAD|GET|PUT /api/v3/ink/:fingerprint` (`HEAD` returns `204`/`404`; `PUT` enforces 5 MiB limit & returns `200 { ok, fingerprint, strokeCount, byteSize }`; `GET` sets `cache-control: private, max-age=31536000, immutable` + `ETag`)
    - `POST /api/v3/proposals/:id/apply`, `POST /api/v3/proposals/:id/reject`
    - `GET /api/v3/export.md`, `GET /api/v3/export.json`
    - `POST /api/v3/ai/chat`, `GET /api/v3/ai/conversations`, `GET|DELETE /api/v3/ai/conversations/:id`
    - `GET|POST|DELETE /api/mcp` -> `mcpHandler(principal).fetch(request)`
  - `mcp.server.ts`: `createMcpHandler(() => buildServer(principal), { legacy: "stateless", responseMode: "auto" })`, registers `opList({ mcp: true })` (exact count = 28) as `almanac_${o.name}` with exact annotations (`readOnlyHint`, `destructiveHint`, `idempotentHint: o.effect === "read"`, `openWorldHint: false`), `actor: "mcp:" + principal.actor`, 60k truncation + `structuredContent`.
  - `scripts/almanac-mcp.ts`: thin stdio relay mirroring `tally/scripts/tally-mcp.ts` reading `ALMANAC_URL` and optional `ALMANAC_ACCESS_TOKEN`.
- [ ] **Step 3: Write and run failing-then-passing tests in `mcp-ai-proposals.test.ts`**
  - Verify MCP tool list has exact length 28 and excludes `set_entry_privacy`, `restore_entry`, `update_settings`; verify `almanac_get_entry`, `almanac_archive_entry`, and `almanac_upsert_entity` (with private `entryIds`) over `handleApi("/api/mcp")` return `404 not_found`; verify that **with zero AI key and no `pgvector`**, all 28 MCP tools, FTS search, deterministic reflection prompts, review brief, and external MCP `almanac_create_proposal` -> UI `POST /api/v3/proposals/:id/apply` succeed end-to-end.
  Run: `npm run test:db && npm run typecheck` -> Expected: PASS.

---

### Task 8: Optional Built-In AI Assistant Engine (`src/lib/core/ai.server.ts`)

**Files:**
- Create: `src/lib/core/ai.server.ts`
- Modify: `src/lib/core/__tests__/db/mcp-ai-proposals.test.ts` (add assistant loop test with mocked `fetch`)

**Interfaces:**
- Consumes: `db.server.ts`, `ops.ts`, `settings.server.ts`, `proposals.server.ts`, `dates.ts`.
- Produces:
  - `chat(owner, { conversationId?, message, mode?: "assist"|"autopilot" }, env?, fetchImpl?)`
  - `listConversations(owner)`, `getConversation(owner, id)`, `deleteConversation(owner, id)`

- [ ] **Step 1: Write failing test in `mcp-ai-proposals.test.ts`**
  - Stubs `fetchImpl` to return a `tool_calls` response calling `search_entries` then `create_proposal` (creating an open loop), then a final grounded answer. Verifies: (a) with no AI key configured, `chat()` fails cleanly with `AppError("ai_not_configured", ..., 400)` without affecting any other route; (b) when configured, assistant runs with `actor: "ai"` so private entries are never seen; (c) `create_proposal` persists a `pending` row in `almanac_proposals` linked to `conversationId`; (d) invalid proposed op (e.g. `set_entry_privacy`) is rejected back to the model with an error; (e) conversation messages persist across turns.
- [ ] **Step 2: Run `npm run test:db` -> FAIL.**
- [ ] **Step 3: Implement `src/lib/core/ai.server.ts`**
  - Strictly optional & off by default: if neither DB settings nor `ALMANAC_AI_API_KEY` has a key, throws `fail("ai_not_configured", "Built-in AI assistant is optional and not configured", 400)`.
  - Mirrors `tally/src/lib/core/ai.server.ts`: OpenAI-compatible `/chat/completions`, `MAX_STEPS = 10`, `STEP_TIMEOUT_MS = 60_000`, `temperature: 0.2`.
  - Exposes `opList({ ai: true, effect: "read" })` read ops plus `create_proposal` (and write ops directly only in explicit `autopilot` mode).
  - System prompt grounds the assistant: today's date, active tags & open loops count, explicit instructions to cite `entryDate` + `entryId`, never fabricate psychology, acknowledge untranscribed/stale ink pages honestly, and use `create_proposal` for any write (`create_open_loop`, `tag_entries`, `upsert_review`, `append_to_entry`, etc.).
- [ ] **Step 4: Run `npm run test:db` -> PASS.**

---

### Task 9: Web Frontend — Shell, Vector Ink v2 Viewer, Journal, Insights, Loops, Reviews, Assistant & Settings

**Files:**
- Create: `src/router.tsx`, `src/lib/api.ts`, `src/lib/prefs.ts`, `src/lib/error-component.tsx`, `src/components/ui/primitives.tsx`, `src/components/ink-viewer.tsx`, `src/components/entry-sheet.tsx`, `src/components/proposal-card.tsx`, `src/components/charts.tsx`, `src/components/charts-impl.tsx`
- Create: `src/routes/__root.tsx`, `src/routes/index.tsx`, `src/routes/journal.tsx`, `src/routes/journal_.$id.tsx`, `src/routes/insights.tsx`, `src/routes/loops.tsx`, `src/routes/reviews.tsx`, `src/routes/assistant.tsx`, `src/routes/settings.tsx`

**Interfaces:**
- Consumes: `/api/v3/op/:name`, `/api/v3/ink/:fingerprint`, `/api/v3/proposals/:id/apply|reject`, `/api/v3/ai/*`, `/api/v3/export.md|json`.
- Produces: Complete responsive TanStack Start UI built for `/journal/` base path.

- [ ] **Step 1: Build core client plumbing & UI primitives**
  - `src/lib/api.ts`: `apiBase()` uses `import.meta.env.BASE_URL`, `call`, `useOp`, `useAction` (auto `crypto.randomUUID()` idempotency key), `fetchInkBlob(fingerprint)` (cached in React Query with `staleTime: Infinity` since content-addressed), `aiRequest`, `actProposal`.
  - `src/lib/prefs.ts`: `almanac.prefs.v1` (`theme: "system"|"light"|"dark"`, `privacyBlur: boolean`) via `useSyncExternalStore` + anti-FOUC inline `<head>` script in `__root.tsx`.
  - `src/components/ui/primitives.tsx`: lean Tally-grade primitives (`Button`, `Input`, `Textarea`, `Select`, `Field`, `PageHeader`, `Panel`, `Stat`, `Empty`, `Spinner`, `ErrorNote`, `Sheet`, `Pill`, `Segmented`, `Progress`, `Switch`).
- [ ] **Step 2: Build `src/components/ink-viewer.tsx` (Vector Ink v2 Renderer)**
  - Renders canonical `1000x1400` Ink v2 strokes on HTML5 `<canvas>` (DPR-scaled for Retina sharpness) with ruled notebook background (`--canvas` `#FCF9F2`/`#11181D` + `--canvas-rule` `#E4DEC8`/`#233039`), variable-width pressure ribbons (`baseWidth * (0.45 + 0.85 * pressure)` with midpoint quadratic smoothing), live re-theming of `ink | teal | amber | crimson` via `getComputedStyle(el).getPropertyValue("--ink-stroke-*")`, plus zoom (`50%..250%`), drag-pan, fit-to-width reset, and stroke/point metadata footer.
- [ ] **Step 3: Build App Shell (`src/routes/__root.tsx`) & 7 Product Views**
  - **Shell (`__root.tsx`)**: Collapsible left rail (`4.5rem` tablet / `15.5rem` desktop) + mobile 5-tab bottom bar with raised `+` FAB. Grouped nav: *Chronicle* (Home `/`, Journal `/journal`, Insights `/insights`), *Reflection* (Loops & Inbox `/loops`, Reviews `/reviews`, Assistant `/assistant`), *Workspace* (Settings `/settings`). Global shortcuts: `N` opens `EntrySheet`, `L` toggles instant Privacy Blur (`document.documentElement.classList.toggle("privacy-blur")`).
  - **Home (`index.tsx`)**: Writing rhythm stats, On This Day cards, Open Loops needing follow-up, Pending Proposals banner, Recent entries.
  - **Journal (`journal.tsx` + `journal_.$id.tsx`)**: Month calendar with entry dots + timeline list + tag/modality/private filters. Detail workspace (`journal_.$id.tsx`): side-by-side (desktop) / tabbed (mobile) Markdown editor + `InkViewer` + editable Transcript panel with honest staleness pill (`Transcript outdated — ink changed`), 7-token mood selector (`calm|focused|grateful|stretched|flat|anxious|energized`) + energy (1–5), tag chips, and **Private** toggle (`set_entry_privacy`) with clear lock badge ("Hidden from AI & MCP").
  - **Insights (`insights.tsx`)**: Instant FTS / optional Hybrid search bar with highlighted snippets & citations, writing cadence heatmap, mood & energy longitudinal chart, theme/tag trend bars, and full standalone Entity Directory (create/link/confirm/rename/merge/dismiss people, places, projects, topics — zero AI required).
  - **Loops & Inbox (`loops.tsx`)**: Standalone Open / Snoozed / Resolved loops (create manually or from entry excerpts, schedule revisit dates, 1-click Resolve/Snooze/Dismiss) + Pending Proposals inbox rendering `ProposalCard` (fed by external MCP agents via `almanac_create_proposal` or the optional Assistant).
  - **Reviews (`reviews.tsx`)**: Guided Weekly / Monthly / Quarterly / Annual review ritual (*Gather → Reflect → Triage Loops → Set Intentions → Finalize*) backed by deterministic `get_review_brief` + `get_reflection_prompts` (auto-populates period stats, top themes, starred entries, open loops) alongside Markdown editor (`Draft` -> `Finalized`), plus On This Day tab.
  - **Assistant (`assistant.tsx`)**: Optional chat UI. When `!settings.ai.hasKey`, displays a calm opt-in banner noting built-in AI is off by default and external MCP agents already work out of the box at `/journal/api/mcp`; when configured, renders thread sidebar, starter reflection prompts, collapsible tool-call trace, safe Markdown bubbles, and inline `ProposalCard`.
  - **Settings (`settings.tsx`)**: Separated into **MCP & Android Sync (Always Available)** (canonical `/journal/api/mcp` & `/journal/api/v3/sync` URLs, bearer token config status, Markdown/JSON export downloads, Audit log, Theme, default `ai_visible`) and **Optional Built-in AI & Semantic Search (Off by Default)** (OpenAI-compatible / DeepSeek key + `pgvector` toggle).
- [ ] **Step 4: Verify typecheck, lint & production hub build**
  Run: `npm run typecheck && npm run lint && npm run build:hub` -> Expected: PASS with `.output/server/index.mjs` emitted for `/journal/`.

---

### Task 10: Remote Hub Deployment Package, Backups, Release Script & CI (Config-Validated Locally)

**Note:** This Mac is strictly for local dev and testing. Do **not** deploy or leave persistent production containers running on this machine; author these files for the separate remote hub and validate them locally with `docker compose config --quiet` and `npm run build:hub`.

**Files:**
- Create: `deploy/hub/Dockerfile`, `deploy/hub/compose.yaml`, `deploy/hub/postgres.compose.yaml`, `deploy/hub/tailnet-access.compose.yaml`, `deploy/hub/Caddyfile.snippet`, `deploy/hub/backup-database.sh`, `deploy/hub/release.sh`, `deploy/hub/README.md`, `.github/workflows/ci.yml`

**Interfaces:**
- Consumes: `npm run build:hub` (`.output/`), `scripts/start-almanac.mjs`, `scripts/migrate.mjs`, hub gateway Caddy (`127.0.0.1:9080`).
- Produces: Hardened 2-container Compose stack (`journal` on `127.0.0.1:3002:3002`, `database` on internal `vault` network) sharing hub's existing Tailscale Serve + Caddy gateway.

- [ ] **Step 1: Write container & compose configs**
  - `deploy/hub/Dockerfile`: `node:22-bookworm-slim` multi-stage build (`ALMANAC_DEPLOY_TARGET=node ALMANAC_BASE_PATH=/journal/ npm run build`), non-root `USER node`, `EXPOSE 3002`, `CMD ["node", "scripts/start-almanac.mjs"]`.
  - `deploy/hub/compose.yaml`: project `almanac`, `journal` service bound to `127.0.0.1:3002:3002`, `read_only: true`, `cap_drop: [ALL]`, `no-new-privileges:true`, `mem_limit: 768m`, healthcheck `http://127.0.0.1:3002/journal/api/v3/health`.
  - `deploy/hub/postgres.compose.yaml`: `pgvector/pgvector:pg17` (drop-in Postgres 17 with `vector` preinstalled; fallback `postgres:17-bookworm` works seamlessly because `0004_embeddings_optional.sql` guards on `pg_available_extensions`), `fsync=on`, `synchronous_commit=on`, `full_page_writes=on`, `--data-checksums --auth-host=scram-sha-256`, `networks: [vault]` (`internal: true`, no host port), secrets from `${ALMANAC_DATABASE_ROOT}/secrets/{admin-password,runtime-url,access-tokens}`.
  - `deploy/hub/tailnet-access.compose.yaml`: `ALMANAC_ENABLED=true`, `ALMANAC_AUTH_MODE=tailnet`, `ALMANAC_WORKSPACE_ID=personal`, `ALMANAC_PUBLIC_ORIGIN`, `ALMANAC_TRUSTED_PROXY_IPS`, `ALMANAC_ACCESS_TOKENS_FILE=/run/secrets/almanac_access_tokens` (so Android works via both Tailscale AND Bearer token).
  - `deploy/hub/Caddyfile.snippet`: additive block for hub's existing Caddyfile:
    ```caddyfile
    @journalRoot path /journal
    redir @journalRoot /journal/ 308
    handle /journal/* {
      reverse_proxy 127.0.0.1:3002
    }
    ```
  - `deploy/hub/backup-database.sh` & `deploy/hub/release.sh`: exact parity with Tally (`pg_dump -Fc` + `pg_restore --list` verify + atomic `mv`/`sync`; `release.sh` archives `HEAD`, builds on hub, backs up, migrates via ephemeral container on `almanac_vault`, activates, verifies `/journal/` + `/journal/api/v3/health`, auto-rolls back on failure, atomically flips `~/almanac/current`).
  - `.github/workflows/ci.yml`: Node 22 + Postgres 17 service container running `npm ci`, `npm run typecheck`, `npm test`, `npm run test:db`, `npm run lint`, `npm run build:hub`.
- [ ] **Step 2: Validate Compose configs and CI build**
  Run: `docker compose -f deploy/hub/compose.yaml -f deploy/hub/postgres.compose.yaml -f deploy/hub/tailnet-access.compose.yaml config --quiet` (with dummy env vars) and `npm run typecheck && npm test && npm run lint && npm run build:hub` -> Expected: PASS.

---

## Pitfalls to Watch Out For
1. **Base path `/journal/` drift**: Always route client fetches through `apiBase()` (`import.meta.env.BASE_URL`) and preserve `/journal/*` in Caddy (never `handle_path`, which strips the prefix and breaks TanStack Start assets/router).
2. **`ai_visible` privacy leakage**: Every SQL query reachable by `ai` or `mcp:*` — including `list_entries`, `get_entry`, `update_entry`, `append_to_entry`, `archive_entry`, `tag_entries`, `search_entries`, `get_on_this_day`, `list_tags`, `list_entities`, `get_writing_stats`, `get_theme_trends`, `list_open_loops`, `create_open_loop`, `update_open_loop`, `get_reflection_prompts`, `get_review_brief`, `export_markdown`, and `almanac_entry_embeddings` — MUST filter via `visibilityClause(ctx)`. Direct ID ops on a private ID MUST return `404 not_found` (not `403`) to avoid existence leakage.
3. **Ink blob size & hash verification**: Enforce `<= 5 MiB` BEFORE JSON parsing (`readBody` streaming length check) and validate `canonicalInkFingerprint(doc) === :fingerprint` on `PUT /api/v3/ink/:fingerprint`. Keep `ink_blobs` strictly out of `almanac_entries` rows so full-text search and delta sync stay fast.
4. **Tailnet + Bearer proxy headers**: Ensure `scripts/start-almanac.mjs` loads `ALMANAC_ACCESS_TOKENS_FILE` cleanly, and check `Authorization: Bearer` BEFORE the 2-hop `X-Forwarded-For` proxy-chain check so Android/MCP clients with bearer tokens work regardless of hop count.
5. **Optional `pgvector` resilience**: Never let `0004_embeddings_optional.sql` or `searchEntries(mode: "hybrid")` crash on vanilla `postgres:17-bookworm`. Always check `pg_available_extensions` in SQL and `to_regclass('almanac_entry_embeddings')` at runtime before issuing vector queries.
6. **Soft-delete & sync tombstones**: Never hard-delete `almanac_entries`, `almanac_open_loops`, or `almanac_reviews` (runtime role has no `DELETE` grant on them). Always set `deleted_at = now()`, increment `revision` and `sync_seq = nextval('almanac_sync_seq')` so offline Android devices converge cleanly.
