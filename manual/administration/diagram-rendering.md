---
title: Diagram rendering
covers:
  screens: [SCR-038]
  stories: [US-077]
---

# Diagram rendering

Chapters of the [documentation of an entity](../usage/entity-documentation) can hold **PlantUML** and **Draw.io** diagrams. Both are optional services that ship as containers of their own in `compose.yaml`: `plantuml` and `drawio`. **Nothing is preconfigured.** An administrator switches each service on in the system settings, and until then no content leaves the instance: PlantUML blocks show their code with a warning, and Draw.io blocks show only their preview, without an editor.

You need the permission `settings:manage`, which the role `system-admin` has. The page **System settings** (link in the menu *Administration*, route `/admin/settings`) holds the section **Diagram rendering**.

::: warning Licenses of the services
`compose.yaml` only references the images `plantuml/plantuml-server` (the PlantUML server, GPL-3.0) and `jgraph/drawio` (Draw.io, Apache-2.0). OEA does not distribute them: you pull and run them, and you are responsible for complying with their licenses. [THIRD-PARTY-LICENSES.md](https://github.com/open-enterprise-architecture/OEA/blob/main/THIRD-PARTY-LICENSES.md) lists them for information.
:::

## The two services

| Service | Image | Published address (default) | Reached by |
|---|---|---|---|
| `plantuml` | `plantuml/plantuml-server`, pinned by digest, runs with `PLANTUML_SECURITY_PROFILE=SANDBOX` | `127.0.0.1:8082` (for diagnostics) | the OEA backend, on the Compose network as `http://plantuml:8080` |
| `drawio` | `jgraph/drawio`, pinned by digest | `127.0.0.1:8081` | the browser of every person who edits a diagram |

Change the published addresses with `OEA_PLANTUML_BIND`, `OEA_PLANTUML_PORT`, `OEA_DRAWIO_BIND` and `OEA_DRAWIO_PORT` in `.env`. The images are updated by raising the digest in `compose.yaml`; the backend needs no variable for them.

`docker compose up -d` starts both services with the rest. If you do not want a service, remove it from your copy of `compose.yaml` and leave its URL empty.

### PlantUML

The backend sends the source of a `plantuml` block to the PlantUML server and returns the SVG. The shipped service runs with the security profile `SANDBOX`: it reads no files and loads no URLs. OEA also rejects every source that holds an `!include…` or `!import` directive.

In the settings, enter `http://plantuml:8080` as the server URL and `plantuml` as an allowed internal host (see below). The address is private, and plain `http` is accepted only for an allowed host.

::: danger An external PlantUML server
You can enter the URL of a PlantUML server you run elsewhere, over `https`. OEA cannot check how that server is configured: without the `SANDBOX` profile, a source could read files of the server or load URLs from it. Use an external server only if you run it with `PLANTUML_SECURITY_PROFILE=SANDBOX` yourself, and remember that every source is sent to it.
:::

### Draw.io

The Draw.io **editor** runs in a frame in the browser, on the origin you enter. It must have an origin of its own, apart from OEA: publish the `drawio` service behind your TLS reverse proxy under a host of its own, for example `drawio.example.org`, and not under a path of the OEA host. A minimal nginx configuration:

```nginx
server {
    listen 443 ssl;
    server_name drawio.example.org;
    # ssl_certificate and ssl_certificate_key of your certificate

    location / {
        proxy_pass http://127.0.0.1:8081;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto https;
    }
}
```

Enter `https://drawio.example.org` as the editor URL. Plain `http` is accepted only for `localhost`, `127.0.0.1` and `::1`, for a try-out on one machine.

The editor runs without external services (with the entity search on, held to its own origin by the policy described below). The **preview** of a diagram needs neither the service nor a URL: OEA draws it itself, in a frame that cannot reach the application. Shapes from the Draw.io libraries (AWS, Azure and so on) are drawn as plain rectangles in the preview; the editor shows them correctly.

### Entity search in Draw.io labels

With the switch **Entity search in Draw.io labels (shipped container only)** on, typing `[[` in a shape label of the editor lists the entities of the repository (see [Documenting entities](../usage/entity-documentation)). It is off by default and works **only with the `drawio` container shipped in `compose.yaml`**; with another Draw.io server, or an external URL, there is no search, and the editor URL stays as it was.

How it works, and what it changes:

- `compose.yaml` mounts OEA's own plugin `deploy/drawio/oea-entity-search.js` (AGPL-3.0) read-only into the container, over the file of the Draw.io demo plugin *random* (`/usr/local/tomcat/webapps/draw/plugins/random.js`). The image itself stays unmodified, pinned by digest and is not redistributed by OEA; the demo plugin *random* is not available in this container. Keep the mount in your copy of `compose.yaml` (and the file next to it).
- With the switch on, OEA loads the editor with `p=rnd` (the plugin) and **without `offline=1`**, because that parameter switches all plugins off. What `offline=1` guaranteed is replaced by a strict content security policy of the container, `DRAWIO_CSP_HEADER` in `compose.yaml` (`default-src 'self'`, `connect-src 'self'` and so on), together with `stealth=1`, which keeps the cloud connectors off: the editor page may request only its own origin, so an external image in a diagram stays empty in the editor (the preview in OEA is not affected). Keep `DRAWIO_CSP_HEADER` as shipped or stricter; without it, the editor may contact other hosts. If your TLS reverse proxy sits in front of the `drawio` host, also send the same policy there as a `Content-Security-Policy` header.
- The plugin only sends the typed search text to OEA and receives names, entity types and the mention of each entity (its name and ID, which end up in the diagram XML of the chapter), at most 10. It stores the mention of a chosen entity with the shape, in the attribute `oeaMentions`, so that the preview and the editor show the current name (see [Documenting entities](../usage/entity-documentation)). Origin and window of both sides are checked, no token and no property value crosses. The search runs with the permissions of the person (`entity:read`) and is not audited.

::: warning The plugin relies on Draw.io internals
The plugin uses the plugin entry of the editor, its label editor and one built-in plugin path. An update of the image may break it; OEA does not promise the search for every Draw.io version. The shipped digest is checked by a smoke test of the project in every pull request that changes it (Dependabot digest bumps included). **After you raise the digest yourself:** run **Test connection** for Draw.io (it also checks the plugin and reports *the OEA plugin … is not loaded* if it is missing), then open a diagram in a chapter, edit a label and type `[[`. If the search does not work, switch the setting off or go back to the earlier digest; editing diagrams works either way.
:::

## Set the URLs

1. Open **System settings**.
2. In **PlantUML**, enter the **PlantUML server URL**. It is an absolute `https` URL, or `http` when its host is an allowed host; it has no user name, query or fragment and at most 2000 characters. Leave it empty to switch rendering off.
3. Under **Allowed internal hosts**, add the host name of every PlantUML server that has a private address, for example `plantuml`. At most 20 hosts, each a host name or IP address without scheme, port or path. Without it, OEA refuses a server in the internal network.
4. In **Draw.io**, enter the **Draw.io editor URL**: an origin (scheme, host and optional port) without a path. Leave it empty to offer no editor. Switch on **Entity search in Draw.io labels** if you use the shipped container (see above); the switch needs a URL.
5. Choose **Save**. If you changed the Draw.io URL, the page reloads: the browser allows frames only from the editor origin that the page was loaded with, so every other open page picks the new URL up when it is loaded again.

Every change is recorded in the audit log as `settings.diagram-rendering-changed`, with the old and the new values. If another administrator saved first, you are asked to reload.

## Test the connection

**Test connection** checks a service without saving:

- The **PlantUML** test runs in the backend and renders a fixed diagram at the URL in the field, also if you have not saved it. It never shows the answer of the server.
- The **Draw.io** test runs in your browser, which is what loads the editor: it opens the saved URL in a hidden frame and waits up to 10 seconds for the editor to report itself; with the entity search on, it also waits for the plugin to announce itself. It is disabled with *Save first* while the field or the switch holds a change.

| Result | Meaning |
|---|---|
| The connection works | the service answered as expected |
| The address of the server is not allowed | the host resolves to a private, loopback or metadata address and is not an allowed host |
| The server is not reachable | no connection |
| The server did not answer in time | no answer within 10 seconds (connecting: 5 seconds) |
| The server answered, but not as a … server does | a status other than 200, a redirect, an answer that is not an SVG or is larger than 2 MB, or no `init` of the editor |
| The server could not be reached securely | the TLS handshake or the certificate of the host failed |
| The editor answered, but the OEA plugin … is not loaded | the entity search is on and the editor started without the plugin: the mount is missing, or the image changed |

## Rules for the requests of OEA

Every request of the backend to the PlantUML server follows the outbound request controls:

- The host name is resolved once, when the request is made, and the connection goes only to the addresses checked. A host that resolves to a loopback, link-local, private, unique-local, CGNAT (`100.64.0.0/10`) or cloud metadata address is refused, unless it is an allowed host; one address that is not allowed refuses the request.
- Redirects are not followed.
- The answer must be an SVG of at most 2 MB, within 10 seconds.
- The SVG is sanitized again in the browser: scripts, `foreignObject`, event handlers and external references are removed.

## Through the API

The settings are `GET` and `PUT /admin/diagram-rendering` (the `PUT` needs `If-Match` with the version of the `ETag`), the test is `POST /admin/diagram-rendering/plantuml-test`; the settings hold `drawioEntitySearch`, and the capabilities report it. Readers get `GET /rendering/capabilities` and `POST /rendering/plantuml`. See the [API reference](../api/).
