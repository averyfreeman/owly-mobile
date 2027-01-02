# Feature 002: GitHub Pages Documentation Site & Source Documentation Rollout

## Goal

Establish Spec Kit governance (`v1.5.1`), an architecture blueprint, idiomatic Kotlin KDoc and script docstrings, a deterministic Kotlin/OpenAPI reference generator, and an Astro Starlight documentation site deployed automatically to GitHub Pages (`https://averyfreeman.github.io/owly-mobile/`), culminating in release `v0.6.0`.

## Scope

### In Scope
1. **Spec Kit & Blueprint Bootstrap (`#13`):**
   - Ratify `.specify/memory/constitution.md` (`v1.0.0`) grounded in `AGENTS.md` and `HANDOFF.md`.
   - Publish `docs/blueprints/README.md` covering Android/iOS parity architecture, Kotlin modules, `contracts/` + `scripts/`, tech-debt inventory, top-5 docstring priorities, and exclusions.
   - Author `specs/002-github-pages-docs-site/{spec.md,plan.md,tasks.md}`.
2. **Pre-Docstring Maintenance Audit (`#14`):**
   - Remove the orphaned empty local directory `owly-mobile/owly-mobile-android` (preserving sibling worktrees).
   - Audit `android/app/src/main/java/com/owly/mobile/*.kt`, `android/app/build.gradle.kts`, and `scripts/` for dead helpers, duplicate entries, and syntax/tooling health.
   - Probe JDK 17 / Android SDK / Gradle availability and run unit tests where the local toolchain supports them; record honest status if unavailable.
3. **KDoc & Script Docstrings (`#15`):**
   - Add idiomatic KDoc (`/** ... */`) across all six main Android Kotlin source files following `/Users/avery/.config/spit-roast/languages/kotlin.md`.
   - Polish PEP 257 docstrings in `scripts/*.py`, `shdoc` headers in `scripts/*.sh`, and the package godoc comment in `scripts/release-fixture-proxy.go`.
4. **Astro Starlight Documentation Site & Reference Generator (`#16`):**
   - Create `scripts/gen_docs_reference.py` (Python 3 stdlib) to extract Kotlin KDoc declarations and OpenAPI parity milestones into `site/src/content/docs/reference/{kotlin-client,openapi}.md`.
   - Build `site/` using Astro (`^7.5.5`), Starlight (`^0.43.4`), `pnpm`, `passthroughImageService()`, Owly visual theming (`#BCE7EC` / slate / amber), Owly mascot logo and favicon, and cross-ecosystem links to all four Owly documentation sites (`owly-backend`, `owly-web`, `owly-desktop`, `owly-mobile`).
   - Author `index.mdx`, `guides/getting-started.md`, `guides/parity-roadmap.md`, `guides/security-and-auth.md`, and `architecture/blueprint.md`.
5. **CI GitHub Pages Workflow & Version Bump (`#17`):**
   - Add `.github/workflows/pages.yml` with least-privilege permissions (`contents: read`, `pages: write`, `id-token: write`), pnpm 12, Node 24, reference generation, frozen-lockfile install, build, and `deploy-pages@v4`.
   - Bump `VERSION` from `0.5.0` to `0.6.0`.
6. **Release & Live Site Verification (`#18`):**
   - Fast-forward merge `feat/github-pages-docs-site` into `main`, remove the temporary worktree and branch, tag annotated `v0.6.0`, and push `main --tags`.
   - Enable GitHub Pages (Actions workflow), update repository description, homepage, and topics, verify Pages workflow / live HTTP 200, and close issues `#13`–`#18`.

### Out of Scope
- CLI terminal demos (`.cast` recordings) and Unix man pages (`owly-mobile` is a native Android/iOS client, not a CLI tool).
- Bootstrapping the `ios/` Swift/SwiftUI source tree or altering the pinned `v0.6.0` backend OpenAPI contract.
- Modifying any sibling repositories or sibling worktrees.

## Acceptance Criteria

- `.specify/memory/constitution.md` (`v1.0.0`) and `docs/blueprints/README.md` accurately reflect the repository architecture and governance.
- All 6 main Kotlin files contain accurate KDoc without altering runtime behavior or breaking `@Composable` / `@Serializable` annotations.
- `python3 -m py_compile scripts/*.py`, `bash -n scripts/*.sh`, `gofmt -l scripts/release-fixture-proxy.go`, `python3 scripts/gen_docs_reference.py`, and `pnpm --dir site build` all succeed with zero errors.
- `VERSION` is `0.6.0`, annotated tag `v0.6.0` is pushed on `main`, GitHub Pages is configured via GitHub Actions, repository metadata is updated, and issues `#13`–`#18` are closed with commit and release references.
