# Implementation Plan: 002 GitHub Pages Documentation Site

## Execution Strategy

Execute all 6 vertical slices sequentially inside the isolated worktree `.worktrees/feat-github-pages-docs-site` on branch `feat/github-pages-docs-site`, tracked via `task_queue.py` and linked to GitHub Issues `#13`–`#18`.

## Technical Design

### 1. Governance & Architecture Foundation (Task 1 / `#13`)
- Replace the Spec Kit template in `.specify/memory/constitution.md` with ratified `v1.0.0` principles distilled from `AGENTS.md` and `HANDOFF.md`.
- Write `docs/blueprints/README.md` summarizing the Android/iOS parity architecture, Kotlin modules, `contracts/` + `scripts/`, tech-debt register, docstring priorities, and exclusions.
- Write `specs/002-github-pages-docs-site/{spec.md,plan.md,tasks.md}` and bootstrap `.task-runner/` queue state.

### 2. Maintenance Audit Before Docstrings (Task 2 / `#14`)
- Verify `/Users/avery/build/owly/owly-mobile/owly-mobile-android` contains only an empty untracked `scripts/` directory and remove it safely without touching `../owly-mobile-android`.
- Audit `android/app/src/main/java/com/owly/mobile/*.kt`, `android/app/build.gradle.kts` (deduplicate `androidTestImplementation(libs.mockwebserver)`), and `scripts/` for dead code or syntax defects.
- Check local JDK 17 / Android SDK / Gradle availability; run `./android/gradlew testDebugUnitTest` if supported locally, otherwise record the exact environment limitation honestly and avoid speculative Gradle version bumps.

### 3. Idiomatic KDoc & Script Docstrings (Task 3 / `#15`)
- Follow `/Users/avery/.config/spit-roast/languages/kotlin.md` for all six Kotlin files (`Gateway.kt`, `GatewaySettings.kt`, `MainActivity.kt`, `OwlyViewModel.kt`, `OwnerSettings.kt`, `SessionStore.kt`).
- Document top-level and app-layer `internal`/`public` classes, interfaces, data classes, functions, and `@Composable` entrypoints with concise summaries, `@param`, `@return`, `@throws`, and `@property` tags where useful.
- Ensure all `scripts/*.py` files have clean PEP 257 module/function docstrings, `scripts/*.sh` have `shdoc`-style file/usage headers, and `scripts/release-fixture-proxy.go` has a clear package godoc comment.

### 4. Astro Starlight Site & Deterministic Reference Generator (Task 4 / `#16`)
- Model `site/` on the proven `spec-bbq/site/` Astro `^7.5.5` + Starlight `^0.43.4` setup with `passthroughImageService()` and `pnpm`.
- Configure `site: 'https://averyfreeman.github.io'` and `base: process.env.DOCS_BASE ?? '/owly-mobile'`.
- Copy Owly mascot (`owlyowl.png` -> `site/src/assets/owly-mascot.png`) and favicon (`favicon.ico` -> `site/public/favicon.ico`) from sibling `owly-web/public/`.
- Apply custom Owly CSS theme (`#BCE7EC` cyan-mist accent, deep slate surfaces, warm amber highlights) in `site/src/styles/custom.css`.
- Implement `scripts/gen_docs_reference.py` using Python 3 stdlib only:
  - Parse `android/app/src/main/java/com/owly/mobile/*.kt` for KDoc blocks and their associated Kotlin declarations (`class`, `data class`, `interface`, `fun`, `val`, `const val`) and emit `site/src/content/docs/reference/kotlin-client.md`.
  - Parse `contracts/contract.lock.json`, `contracts/openapi.json`, `contracts/fixtures/v0.6.0/http/openapi-local.json`, and `contracts/fixtures/v0.6.0/http/openapi-shared.json` to emit `site/src/content/docs/reference/openapi.md` with milestone mapping (M1–M6) and local vs shared profile coverage.
- Author Starlight content pages: `index.mdx`, `guides/getting-started.md`, `guides/parity-roadmap.md`, `guides/security-and-auth.md`, `architecture/blueprint.md`.
- Add `site/dist/`, `site/.astro/`, and `site/node_modules/` to `.gitignore`.

### 5. GitHub Pages Workflow & `v0.6.0` Bump (Task 5 / `#17`)
- Add `.github/workflows/pages.yml` running on `push` to `main` and `workflow_dispatch`, using least-privilege permissions, pnpm `12.30.1`, Node `24`, `python3 scripts/gen_docs_reference.py`, `pnpm --dir site install --frozen-lockfile`, `pnpm --dir site build`, `actions/upload-pages-artifact@v3`, and `actions/deploy-pages@v4`.
- Update `VERSION` from `0.5.0` to `0.6.0`.

### 6. Merge, Tag, Pages Enablement, Metadata & Closure (Task 6 / `#18`)
- Fast-forward merge `feat/github-pages-docs-site` into `main` in `/Users/avery/build/owly/owly-mobile`, remove worktree and branch.
- Create annotated tag `v0.6.0` and push `origin main --tags`.
- Enable GitHub Pages (`build_type=workflow`), update repo description, homepage, and topics via `gh repo edit`.
- Inspect Pages workflow run status (and verify HTTP 200 if completed) and close issues `#13`–`#18`.
