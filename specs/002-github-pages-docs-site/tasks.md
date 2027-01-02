# Tasks: 002 GitHub Pages Documentation Site

### Task 1: Bootstrap Spec Kit v1.5.1, constitution v1.0.0, blueprint, and docs site spec
- **Issue:** `#13`
- **Depends on:** None
- **Deliverables:**
  - `.specify/memory/constitution.md` (`v1.0.0`) grounded in `AGENTS.md` and `HANDOFF.md`
  - `docs/blueprints/README.md` with Android/iOS parity architecture, Kotlin module inventory, `contracts/` + `scripts/`, tech-debt inventory, top-5 docstring priorities, and exclusions
  - `specs/002-github-pages-docs-site/{spec.md,plan.md,tasks.md}`
  - Commit `.specify/`, `.agents/`, `docs/blueprints/README.md`, and `specs/002-github-pages-docs-site/` referencing `(Refs #13)`
- **Verification:** Confirm all Spec Kit files and docs exist and are committed cleanly.

### Task 2: Remove orphaned local dir and audit Kotlin, scripts, and Gradle maintenance
- **Issue:** `#14`
- **Depends on:** Task 1
- **Deliverables:**
  - Verify and remove orphaned empty untracked directory `/Users/avery/build/owly/owly-mobile/owly-mobile-android` (never touching sibling worktree `../owly-mobile-android`)
  - Audit `android/app/src/main/java/com/owly/mobile/*.kt`, `android/app/build.gradle.kts`, and `scripts/` for dead helpers or duplicate declarations and clean safely
  - Probe JDK / Android SDK / Gradle availability; run `python3 -m py_compile scripts/*.py && bash -n scripts/*.sh`, `python3 scripts/contracts.py --help`, and `./android/gradlew testDebugUnitTest` if local JDK/Android SDK supports it
  - Commit cleanup (or clean audit record) referencing `(Refs #14)`
- **Verification:** Script syntax checks pass; Gradle/JDK test result recorded honestly.

### Task 3: Add KDoc across Android Kotlin sources and docstrings to scripts
- **Issue:** `#15`
- **Depends on:** Task 2
- **Deliverables:**
  - Idiomatic KDoc (`/** ... */`) across `android/app/src/main/java/com/owly/mobile/{Gateway,GatewaySettings,MainActivity,OwlyViewModel,OwnerSettings,SessionStore}.kt` preserving all `@Composable`, `@Serializable`, and existing comments
  - Concise PEP 257 docstrings in `scripts/*.py`, `shdoc` headers in `scripts/*.sh`, and package godoc in `scripts/release-fixture-proxy.go`
  - Commit atomically referencing `(Refs #15)`
- **Verification:** `python3 -m py_compile scripts/*.py && bash -n scripts/*.sh`, `gofmt -l scripts/release-fixture-proxy.go`, and `./android/gradlew testDebugUnitTest` if local toolchain is available.

### Task 4: Build Astro Starlight docs site and Kotlin/OpenAPI reference generator
- **Issue:** `#16`
- **Depends on:** Task 3
- **Deliverables:**
  - `scripts/gen_docs_reference.py` (Python 3 stdlib) generating `site/src/content/docs/reference/{kotlin-client,openapi}.md`
  - Astro Starlight `site/` (`astro@^7.5.5`, `@astrojs/starlight@^0.43.4`, `pnpm`, `passthroughImageService()`, Owly theme `#BCE7EC`/slate/amber, mascot logo, favicon, cross-ecosystem links)
  - Authored docs pages: `index.mdx`, `guides/getting-started.md`, `guides/parity-roadmap.md`, `guides/security-and-auth.md`, `architecture/blueprint.md`
  - `.gitignore` updated with `site/dist/`, `site/.astro/`, `site/node_modules/`
  - Commit atomically referencing `(Refs #16)`
- **Verification:** `python3 scripts/gen_docs_reference.py && pnpm --dir site install && pnpm --dir site build` succeeds cleanly.

### Task 5: Add GitHub Pages workflow and bump owly-mobile to v0.6.0
- **Issue:** `#17`
- **Depends on:** Task 4
- **Deliverables:**
  - `.github/workflows/pages.yml` with least-privilege permissions, pnpm 12, Node 24, reference generation, frozen-lockfile install, build, `upload-pages-artifact@v3`, and `deploy-pages@v4`
  - `VERSION` bumped from `0.5.0` to `0.6.0`
  - Commit atomically referencing `(Refs #17)`
- **Verification:** `python3 scripts/gen_docs_reference.py && pnpm --dir site build && python3 -m py_compile scripts/*.py && bash -n scripts/*.sh`.

### Task 6: Merge v0.6.0, enable GitHub Pages, update repo metadata, and verify live site
- **Issue:** `#18`
- **Depends on:** Task 5
- **Deliverables:**
  - Fast-forward merge `feat/github-pages-docs-site` into `main` in `/Users/avery/build/owly/owly-mobile`, remove worktree `.worktrees/feat-github-pages-docs-site` and branch `feat/github-pages-docs-site`
  - Annotated tag `v0.6.0` pushed with `main`
  - GitHub Pages enabled (`build_type=workflow`) and repository metadata (description, homepage, topics) updated
  - GitHub Pages workflow status checked (and live HTTP 200 verified if deployed)
  - GitHub issues `#13`–`#18` closed referencing merged commit SHA, `v0.6.0`, and `https://averyfreeman.github.io/owly-mobile/`
- **Verification:** `git log -n 6 --oneline`, `git tag -l v0.6.0`, `gh run list`, and issue states confirmed closed.
