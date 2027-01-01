# ADR-054: Installable Web App Instead of a Desktop Client

**Status**: accepted
**Date**: 2027-01-01
**Deciders**: [Lukas Mathis – Repository Owner](../MAINTAINERS.md)
**Consulted**: –
**Informed**: –
**Supersedes**: [ADR-009](./ADR-009-client-app-framework.md) and [ADR-035](./ADR-035-electron-security-baseline.md); partially [ADR-008](./ADR-008-gui-architecture-dual-track.md) (delivery as two vehicles)

## Context and Problem

[ADR-008](./ADR-008-gui-architecture-dual-track.md) planned a client app for modeling and a web portal for reading, and [ADR-009](./ADR-009-client-app-framework.md) chose Electron for the client app. Neither was based on a running product. No desktop client has been built; client and portal are one Vue application, which the backend serves from its own address ([REQ-075](../requirements/req/REQ-075-platform-independent-deployment.md) AC10).

The reasons given for a desktop client were editing of diagrams, offline work and access to the file system. Two of them are met in the browser today:

- **Editing**: diagrams, documents, solutions, catalogs, dashboards and the metamodel are edited in the browser.
- **Offline work**: when the connection drops, diagrams, solutions and chapters stay editable. The changes are kept encrypted in the IndexedDB of the browser and merged when the connection returns (US-164, US-169, US-179).

Two things are missing:

- **Starting without a connection**: the page itself comes from the server. The key of the kept changes also comes from the server and is held in memory only, so after a restart the kept changes cannot be read before the next login.
- **Writing into a local directory**, for example a Git working copy: exports are downloads.

How is the client delivered, so that these gaps can be closed with a reasonable effort?

## Decision Drivers

- Use what exists: one code base that already edits and works offline
- Effort of delivery and maintenance for a small open-source project: installers, signing, updates, security fixes of a runtime
- Attack surface on the computers of the architects
- Same rendering on Windows, macOS and Linux, above all of the canvas ([ADR-007](./ADR-007-canvas-library.md))
- Access without installation for readers (SH-05, SH-06)
- Starting without a connection, writing local files

## Considered Options

### Option 1: Installable web app (PWA)

The existing application gets a web app manifest and a service worker that keeps the files of the client. The browser installs it with its own window and icon.

- **Pro**:
  - One code base and one delivery; every user has the version of the server, so no update server, no minimum version and no compatibility check
  - No installers, no signing certificates, no runtime to keep secure: the sandbox is that of the browser, which its vendor updates
  - Starts without a connection
  - Readers need no installation and lose nothing
- **Con**:
  - Installation depends on the browser: Chromium browsers and Safari offer it, Firefox on the desktop only in part; without installation the application runs as a page
  - Writing into a chosen directory (File System Access API) exists in Chromium browsers only; elsewhere the download remains
  - The browser may delete the storage of a site when space runs short, unless it granted persistent storage
  - A mistake in the service worker can keep an old client alive; it needs tests of its own

### Option 2: Electron client (ADR-009)

- **Pro**:
  - Same Chromium on every system, full access to files and to the key store of the operating system
- **Con**:
  - Installer of about 80 to 120 MB per system (estimate of ADR-009), signing and update channel
  - The hardening of ADR-035 (process model, IPC rules, fuses, API proxy, release integrity) has to be built and kept up, with security fixes of Electron within 14 days
  - Adds only the file access, because editing and offline work exist in the browser

### Option 3: Tauri client

- **Pro**:
  - Small installer of about 5 to 15 MB (estimate), less memory than Electron
- **Con**:
  - Uses the web view of the system: on Linux WebKitGTK, for which the [Tauri documentation](https://v2.tauri.app/develop/debug/linux-graphics/) describes graphics problems up to an empty window; the canvas would have to be tested on three engines
  - Passkeys are missing in WebKitGTK ([open request](https://bugs.webkit.org/show_bug.cgi?id=205350)), while OEA supports them for the login
  - Rust as a further language; installers, signing and updates as with Electron

### Option 4: Browser only, without installation

- **Pro**:
  - Nothing to build
- **Con**:
  - No start without a connection, no window and icon of its own

## Decision

We choose **Option 1, the installable web app**, because editing and offline work already exist in the browser and a desktop client would add little more than file access, at the price of a second delivery with its own security maintenance.

1. **One application**: modeling client and web portal stay two areas of the same Vue application with their own navigation and permissions. ADR-008 remains valid for the separation of editing and read-only publication, not for two delivery vehicles.
2. **No desktop client**: neither Electron nor Tauri. If a need appears that the browser cannot meet, a new ADR decides it; the application stays free of anything that would prevent a shell around it.
3. **The service worker keeps the files of the client only.** Responses of the API are never stored by it (`Cache-Control: no-store`, [REQ-187](../requirements/req/REQ-187-http-security-baseline.md)).
4. **Local files** stay downloads. Writing into a chosen directory is an addition for browsers that offer it, never a condition for a function.

### Protection of Local Data

These rules replace ADR-035 section 8:

| Data | Rule |
|---|---|
| Session | `HttpOnly` cookie; no token in `localStorage`, `sessionStorage` or IndexedDB ([REQ-165](../requirements/req/REQ-165-session-timeouts-token-storage.md)) |
| Kept changes | In IndexedDB, encrypted with AES-GCM under a key of the person, which comes from the server and is never stored ([REQ-203](../requirements/req/REQ-203-collaboration-security.md)). Without a login they cannot be read |
| Preferences | `localStorage` is allowed, without content of the repository |
| Files of the client | Cache of the service worker; the same files for everyone, no content of the repository |

Kept changes are deleted on logout after a confirmation and when the access of the person ends. They outlive the end of a session, so that the same person can transfer them after the next login. The signal `OEA-Purge-Local-Data` and the events `session_ended` and `access_changed` stay ([REQ-164](../requirements/req/REQ-164-session-termination-revocation.md)).

## Consequences

### Positive Consequences

- One delivery: the container image; no installers, no signing certificates, no update channel
- REQ-181 (Electron hardening), REQ-182 (signed updates) and REQ-195 (client update control) are dropped, with their planned contract operation and settings
- The SBOM of REQ-191 covers one artifact

### Negative Consequences / Trade-offs

- No access to the key store of the operating system; kept changes need a login to be read
- No direct writing into a Git working copy in Firefox and Safari
- The offline functions depend on the storage rules of the browsers

### Follow-up Decisions

- **Requirement** [REQ-241](../requirements/req/REQ-241-installable-web-app.md), planned as S35
- **Business question before S35**: what a person sees and can edit after a start without a connection. Today nothing can be read then, because session and key come from the server. Showing content would mean keeping content and key on the device, which is a decision about security as well

## References

**Concept Chapters**:

- [§21.2.1 Visualization Strategy and §21.8 Security and Authorization](../concept/70-platform/21-api-architecture.md)

**Related ADRs**:

- [ADR-007](./ADR-007-canvas-library.md), [ADR-008](./ADR-008-gui-architecture-dual-track.md), [ADR-009](./ADR-009-client-app-framework.md), [ADR-011](./ADR-011-frontend-framework.md), [ADR-035](./ADR-035-electron-security-baseline.md), [ADR-047](./ADR-047-real-time-collaboration.md)

**Use Cases / Requirements**:

- [UC-24: Collaborate on the architecture in real time](../requirements/use-cases/UC-24-collaborate-in-real-time.md) (A2, work without a connection)
- [REQ-241: Installable web app](../requirements/req/REQ-241-installable-web-app.md)
- [REQ-075: Platform-independent deployment](../requirements/req/REQ-075-platform-independent-deployment.md)

## Notes

Older ADRs, archived changes and the security review of October 2026 still mention the Electron client. They describe the state of their time and are not rewritten.
