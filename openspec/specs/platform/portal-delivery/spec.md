# platform/portal-delivery Specification

## Purpose

Defines how the operator setup delivers the web portal: the backend serves the built portal from the same origin as the API, including links into the portal, with the security headers of REQ-187 and a caching policy for its files.

## Requirements

### Requirement: Backend serves the web portal

The backend image SHALL contain the built web portal and SHALL serve it from the same origin as the API. Every `GET` on a path outside `/api` that matches no file SHALL be answered with the portal's `index.html`; every unknown path under `/api` SHALL keep its 404 problem response. The portal files SHALL be readable without a session. A backend without a configured portal directory SHALL serve no portal.

Trace: #76, WS-03, REQ-187, ADR-036 §3, owner decision 2026-11-07

#### Scenario: Portal in the operator setup

- **WHEN** the operator setup is started with `docker compose up` and `/` is requested from the backend
- **THEN** the response is the portal's `index.html` with status 200

#### Scenario: Link into the portal

- **WHEN** `/portal/catalogs/{id}` is requested directly, for example after a reload
- **THEN** the response is the portal's `index.html` with status 200

#### Scenario: Unknown API path

- **WHEN** `/api/v1/unknown` is requested
- **THEN** the response is a 404 problem and not the portal

#### Scenario: Without a portal directory

- **WHEN** the backend runs without a configured portal directory, as in the development environment
- **THEN** `/` answers 404 and the API works unchanged

### Requirement: Security headers of the web portal

Every response with a portal file SHALL carry the security headers of the API and a content security policy that allows only the portal's own origin, frames only from it and the configured Draw.io origin, and forbids being framed, inline scripts and `eval`. The policy SHALL follow the stored setting. The built portal SHALL run under this policy without a policy violation.

Trace: REQ-187 AC1, REQ-180 AC3 AC4, #76, WS-03, owner decision 2026-12-05

#### Scenario: Headers of index.html

- **WHEN** the portal's `index.html` is requested
- **THEN** the response carries `Strict-Transport-Security`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer` and `X-Frame-Options: DENY`
- **AND** its content security policy has `default-src 'self'`, `script-src 'self'`, `connect-src 'self'`, `object-src 'none'`, `base-uri 'none'`, `form-action 'self'` and `frame-ancestors 'none'`, and contains neither `'unsafe-eval'` nor `'unsafe-inline'` for scripts

#### Scenario: Frame sources without Draw.io

- **WHEN** no Draw.io editor URL is configured and `index.html` is requested
- **THEN** its content security policy has `frame-src 'self'`

#### Scenario: Frame sources with Draw.io

- **WHEN** an administrator saves the Draw.io editor URL `https://drawio.example.org` and `index.html` is requested afterwards
- **THEN** its content security policy has `frame-src 'self' https://drawio.example.org`, and after the URL is removed again `frame-src 'self'`

#### Scenario: Portal runs under the policy

- **WHEN** the built portal is loaded in a browser from the backend, and a reader logs in, opens a catalog and opens a documentation chapter with a Draw.io block
- **THEN** the browser reports no content security policy violation

#### Scenario: API headers unchanged

- **WHEN** an API response is inspected
- **THEN** its content security policy is still `default-src 'none'; frame-ancestors 'none'`

### Requirement: Caching of the portal files

The portal's `index.html` and every file it is served for SHALL carry `Cache-Control: no-cache`. The files under `/assets/`, whose names contain a content hash, SHALL carry `Cache-Control: public, max-age=31536000, immutable`. Authenticated API responses SHALL keep `Cache-Control: no-store`.

Trace: REQ-187 AC1, #76

#### Scenario: New version after an update

- **WHEN** the backend is updated and a reader reloads the portal
- **THEN** the browser revalidates `index.html` and loads the new hashed files

#### Scenario: Hashed asset

- **WHEN** a file under `/assets/` is requested
- **THEN** the response carries `Cache-Control: public, max-age=31536000, immutable`

### Requirement: Draw.io viewer page

The backend SHALL serve the Draw.io viewer page under `/drawio-viewer/` with a policy of its own: no default source, scripts, styles and images only from the instance's origin (images also as `data:`), and framing only by that origin, with `X-Frame-Options: SAMEORIGIN`. The client SHALL frame it sandboxed without `allow-same-origin`.

Trace: REQ-078 AC6 AC9, REQ-180 AC2 AC3, owner decision 2026-12-05

#### Scenario: Viewer policy

- **WHEN** `/drawio-viewer/index.html` is requested through the TLS proxy as `https://oea.example.org`
- **THEN** its policy has `default-src 'none'`, `script-src https://oea.example.org` and `frame-ancestors https://oea.example.org`, and it carries `X-Frame-Options: SAMEORIGIN`

#### Scenario: Other pages stay unframeable

- **WHEN** `index.html` or a file under `/assets/` is requested
- **THEN** it still carries `frame-ancestors 'none'` and `X-Frame-Options: DENY`
