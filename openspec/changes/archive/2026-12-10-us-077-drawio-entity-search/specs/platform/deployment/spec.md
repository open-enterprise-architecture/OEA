## ADDED Requirements

### Requirement: Draw.io entity search plugin

The `drawio` service SHALL keep its official digest-pinned image unmodified, mount OEA's plugin read-only and set a CSP that allows only the editor's own origin. The OEA repository SHALL hold the plugin under AGPL-3.0. A CI smoke test SHALL check plugin, search and the absence of foreign requests against the pinned image on every change of digest, plugin or bridge.

Trace: US-077, REQ-078 AC8, ADR-043, owner decisions 2026-12-07

#### Scenario: Compose service

- **WHEN** the operator Compose file is checked
- **THEN** `drawio` uses the digest-pinned official image, mounts `deploy/drawio/oea-entity-search.js` read-only and sets `DRAWIO_CSP_HEADER` with `connect-src 'self'`

#### Scenario: Digest bump

- **WHEN** a pull request changes the digest of the `drawio` image
- **THEN** the smoke test runs and fails the pull request if the plugin does not load, the search does not insert a name, or the editor requests another host

#### Scenario: Manual

- **WHEN** the administration page "Diagram rendering" is read in English or German
- **THEN** it names the setting, that it works only with the shipped container, the CSP, the accepted risk on image updates and the check after a digest change
