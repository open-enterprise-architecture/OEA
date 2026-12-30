# Local Development

Prerequisites, commands and known workarounds for working on OEA outside of CI. The CI workflows in `.github/workflows/` are the reference: a command that passes there and fails locally usually points to one of the workarounds below.

## Prerequisites

| Tool | Version | Used for |
|---|---|---|
| Docker with the Compose plugin, or rootless Podman with its Docker-compatible socket | current | development environment, Testcontainers in the backend tests |
| JDK | 25 (Temurin in CI) | backend build and tests (`./mvnw` downloads Maven itself) |
| Node.js | 24 | frontend build, tests and Storybook |
| Python | 3.12 | repository checks in `scripts/` (standard library only) |
| git | any current | – |

## Development Environment

```bash
scripts/dev.sh            # PostgreSQL, migration step, Keycloak, backend, Vite
scripts/dev.sh reset      # stop and delete the development volumes
python3 scripts/dev_seed.py   # after the setup at /setup: provider, persons and group mappings of the dev realm
```

Addresses, ports and the seed are described in the section "Development" of the [README](../README.md#development). All development credentials are public `*-dev-only` values that the application rejects outside the Spring profile `dev`.

## Builds and Tests

| Area | Command | Notes |
|---|---|---|
| Backend, all tests | `cd backend && ./mvnw verify` | unit and integration tests (surefire), then Cucumber (failsafe, `CucumberIT`); needs a container runtime |
| Backend without Cucumber | `./mvnw verify -DskipITs` | CI job "Backend unit and integration tests" |
| Backend, Cucumber only | `./mvnw verify -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false` | CI job "Backend Cucumber"; one feature with `-Dcucumber.features=classpath:features/<path>.feature` |
| Frontend | `cd frontend && npm ci && npm run type-check && npm test && npm run build` | `npm test` runs the unit tests (jsdom) |
| Story tests | `npm run test:stories` | every Storybook story with its play function and accessibility check in headless Chromium; install the browser once with `npx playwright install --with-deps chromium` |
| Storybook | `npm run storybook` | screen prototypes (ADR-031) at <http://localhost:6006>; published from `main` at <https://open-enterprise-architecture.github.io/OEA/storybook/> |
| Browser tests | `npm run test:browser` | the tabs of the work area with the real mouse and layout in Chromium and Firefox (`*.browser.test.ts`, project `browser`); install the browsers once with `npx playwright install --with-deps chromium firefox` |
| Response times of the main window (REQ-225) | `python3 scripts/perf_seed.py`, then `node frontend/scripts/measure-main-window.mjs seed.json` | a real local instance with 10,000 generated entities; not part of CI. Needs a fresh, empty instance, never one in use; the head of each script describes its call |
| Draw.io plugin smoke test | `docker compose up -d drawio && cd frontend && npm run test:drawio` | the entity search plugin (`deploy/drawio/oea-entity-search.js`) against the pinned `drawio` image in Chromium (`DRAWIO_URL`, default `http://localhost:8081`); CI workflow `drawio-plugin.yml` runs it on every change of `compose.yaml`, `deploy/drawio/` or the bridge |
| User manual | `cd manual && npm ci --ignore-scripts && npm test && npm run build` | ADR-045; `npm run dev` previews at <http://localhost:5173>; the build generates the API reference and fails on dead links; CI job "User manual"; coverage check `python3 scripts/check_manual.py` (see [`manual/README.md`](../manual/README.md)) |
| Manual screenshots | `scripts/walkthrough.sh` | Playwright walkthrough against a fresh development stack (own Compose project, stop `scripts/dev.sh` first); screenshots in `manual/screenshots/`, used by the next `npm run build`; install the browser once with `cd manual && npx playwright install --with-deps chromium` |
| Contract | `npx @redocly/cli@2.63.0 lint api/openapi.yaml` and `python3 scripts/check_openapi_authorization.py` | CI job "OpenAPI validation"; the backend test `ContractViolationStatusTests` checks that every operation documents the status it answers a contract violation with (400, or 422 where the handler declares `@ContractViolationResponse`) |

## Generated Files

Some files are generated and checked by CI; refresh them in the same pull request as the change that affects them.

| File | Refresh after | Command |
|---|---|---|
| `requirements/traceability.md` | changing use cases, requirements or user stories | `python3 scripts/generate_traceability.py` |
| `THIRD-PARTY-LICENSES.md` | adding or updating a distributed dependency | `./mvnw license:add-third-party` (in `backend/`), `npm run build` (in `frontend/`), `python3 scripts/generate_third_party_licenses.py`; on Dependabot pull requests the workflow `dependabot-licenses.yml` does it (see below) |
| `.claude/` and `CLAUDE.md` | changing `AGENTS.md`, `.opencode/commands/` or `.opencode/agents/` | `python3 scripts/sync_agent_config.py` |
| `frontend/src/shared/api/generated/` | changing `api/openapi.yaml` | `npm run generate:api` (runs before `dev`, `build`, `test` and `type-check`) |
| `manual/api/reference/`, `manual/de/api/reference/` | changing `api/openapi.yaml` | generated by `npm run build` and `npm run dev` in `manual/`, not committed |
| `manual/screenshots/` | changing a documented screen or flow | generated by `scripts/walkthrough.sh` (CI: every push to `main` and every version tag), not committed |
| `docs/screens/SCR-*.png` | – | rendered by the workflow `screens.yml` and committed to the branch of the pull request (see below), never by hand |

## Frontend Folder Structure

`frontend/src/` is organized by feature (change `fe-feature-folders`, [#261](https://github.com/open-enterprise-architecture/OEA/issues/261)); imports are relative, there is no path alias.

```text
src/
  main.ts  style.css     entry points
  app/                   the app shell: App.vue, AppHeader, AppSidebar, SidebarPanels
  features/<feature>/
    api/                 the API modules of the feature (use the typed client of shared/api)
    components/          .vue components and the specs that mount them
    pages/               routed pages, their specs and stories
    state/               stores, composables, models, helpers and other .ts modules
  shared/
    api/                 HTTP client, CSRF, problem handling, If-Match, cursors, the session and navigation APIs, generated/
    components/          components without a feature domain (EntityName, StaleVersionNotice, ...)
    state/               session-wide state (session, navigation tree, entity details) and the Markdown renderer
  router/  i18n/  design-tokens/  screens/  test/  drawio-viewer/
```

Rules:

1. A file belongs to the one feature whose domain it implements, also when other features import it. Features may import from each other's `api/`, `components/` and `state/`; cycles between features exist and are not forbidden.
2. `shared/` never imports from `features/` or `app/` (relative imports, including `import type`, `vi.mock` and dynamic `import()`). The unit test `src/test/featureBoundaries.spec.ts` fails on a violation.
3. `app/` is the composition root of the shell; only `main.ts`, screen stories and specs import it.
4. `components/` holds `.vue` files; every other `.ts` module of a feature is in `state/`. A spec sits next to the file it tests.
5. Where a new file goes: an API module of a resource into the feature that owns the resource; a component or page into the feature of its use case; code used by several features without a domain of its own, or state of the whole session, into `shared/`. A new feature gets the same four folders.
6. `drawio-viewer/` is a separate bundle (`vite.viewer.config.ts`) and imports no app code. Screen stories stay in `screens/` (ADR-031).
7. The contract types are generated to `src/shared/api/generated/schema.d.ts` by `npm run generate:api` and are not tracked.

## Icons

The frontend bundles its icons at build time (REQ-075): the Content Security Policy (`connect-src 'self'`, ADR-035) blocks the Iconify API that would otherwise load a missing icon, so a missing icon fails silently at runtime.

- Write icon names as literal strings `i-<collection>-<name>`, for example `icon="i-lucide-plus"` or `cond ? 'i-lucide-circle-check' : 'i-lucide-circle-alert'`. Names built at runtime from parts are neither bundled nor checked.
- Only installed collections can be used (`@iconify-json/<collection>` in `frontend/package.json`, currently `lucide`).
- `npm run build` fails with `Icons used but not bundled: <icon> (<file>)` if an icon used in `frontend/src` is not in the bundle (plugin `frontend/bundled-icons.ts`). Tests, stories and generated files are not checked.

## Screen Images in Pull Requests

On a pull request that changes `frontend/` or `api/openapi.yaml`, the workflow `screens.yml` renders the screen images (ADR-031) and, if they changed visibly, commits them to the branch of the pull request with `chore(screens): regenerate screenshots`, using the token of the GitHub App "OEA license bot" (see below); the push starts the regular checks for the new commit. Pull the branch before pushing further commits to it. Pull requests from forks get no images committed. An image that differs from the committed one only by rendering noise (a few pixels, limits in `frontend/scripts/screen-image.mjs`) keeps the committed file, so that pull requests do not conflict over it.

## Dependabot Pull Requests

Maven, npm, Docker and Compose updates get `THIRD-PARTY-LICENSES.md` regenerated by `dependabot-licenses.yml`, which commits the file to the Dependabot branch with the token of the GitHub App "OEA license bot"; the push starts the regular checks for the new commit. After that commit Dependabot no longer rebases the pull request by itself; if it conflicts with `main`, comment `@dependabot recreate`. A dependency with a license that ADR-043 does not allow fails the workflow, and nothing is committed.

One-time setup by the repository owner:

1. Create a GitHub App in the settings of the organization (Developer settings → GitHub Apps): name "OEA license bot", webhook disabled, repository permission "Contents: Read and write" and nothing else.
2. Install the app on the OEA repository only, and generate a private key.
3. In the repository settings under Secrets and variables, add `LICENSE_BOT_CLIENT_ID` (client ID of the app) and `LICENSE_BOT_PRIVATE_KEY` (content of the key file) both under Dependabot (for `dependabot-licenses.yml` and Dependabot pull requests in `screens.yml`) and under Actions (for `screens.yml` on all other pull requests).

If the key leaks, generate a new key in the app settings, replace both secrets and delete the old key.

## Known Workarounds

### Rootless Podman Instead of Docker

Testcontainers talks to the Docker-compatible socket of Podman:

```bash
systemctl --user enable --now podman.socket
export DOCKER_HOST=unix:///run/user/$(id -u)/podman/podman.sock
export TESTCONTAINERS_RYUK_DISABLED=true   # the Ryuk reaper does not run under rootless Podman
```

Without Ryuk, containers of an aborted test run are not removed automatically; `podman ps -a` shows leftovers. The backend tests share one PostgreSQL server per test JVM and clone a database per test class, so a run starts about 13 containers.

### SELinux Labels on Bind Mounts

On hosts with SELinux (Fedora, openSUSE, RHEL), a container sees a bind-mounted directory only with a label option. Use `:z` (shared label) for directories that several containers or the host keep using, for example `-v "$PWD:/work:z"`. `:Z` (private label) relabels the directory for one container and makes it unreadable for others, which breaks a running Vite or a second container on the same checkout. Relabeling fails on files owned by another user; mount a copy in that case.

### JDK 25 Without a System Package

If the distribution does not package JDK 25 yet, unpack a Temurin archive from <https://adoptium.net/temurin/releases/> and point `JAVA_HOME` to it for the Maven wrapper:

```bash
JAVA_HOME=/path/to/jdk-25 ./mvnw verify
```

### Story Tests Without System Libraries for Chromium

`npx playwright install --with-deps chromium` needs root for the system libraries. Without it, run the story tests in the Playwright image that matches the `playwright` version of `frontend/package-lock.json`:

```bash
podman run --rm -v "$PWD:/work:z" -w /work/frontend mcr.microsoft.com/playwright:v1.64.1-noble npm run test:stories
```

### git in Distrobox

In a Distrobox container without git, link the git binary of the host's Flatpak SDK as described in [AGENTS.md](../AGENTS.md#git-access-in-distrobox).
