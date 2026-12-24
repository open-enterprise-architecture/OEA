---
title: Spell checking
covers:
  screens: [SCR-038]
  stories: [US-082]
---

# Spell checking

The chapter editor of the [documentation of an entity](../usage/entity-documentation), the description and the free-text properties of an entity in the details panel of a diagram, and the dialogs *New entity* and *Modify entity* of a solution check spelling with **the browser**, without any setup. An administrator can add **LanguageTool**, a server that also finds grammar and style problems. It is optional and **not preconfigured**: until an administrator enters a URL, nothing leaves the instance, and only the browser checks.

You need the permission `settings:manage`, which the role `system-admin` has. The page **System settings** (link in the menu *Administration*, route `/admin/settings`) holds the section **Spell checking** below **Diagram rendering**.

::: warning The license of the service
LanguageTool is licensed under the LGPL-2.1-or-later. LanguageTool publishes no container image of its own, so `compose.yaml` references the community image `erikvl87/languagetool` (its Dockerfile is public; it runs as a non-root user and downloads nothing when it starts). OEA does not distribute it: you pull and run it, and you are responsible for complying with its license. [THIRD-PARTY-LICENSES.md](https://github.com/open-enterprise-architecture/OEA/blob/main/THIRD-PARTY-LICENSES.md) lists it for information.
:::

## Start the service

The service `languagetool` is part of `compose.yaml` under the Compose profile `spellcheck`, so `docker compose up -d` does **not** start it. Start it with the profile:

```bash
docker compose --profile spellcheck up -d
```

| Setting | Value |
|---|---|
| Image | `erikvl87/languagetool`, pinned by digest |
| Port in the container | `8010` |
| Published address (default) | `127.0.0.1:8083` (for diagnostics) |
| Reached by | the OEA backend, on the Compose network as `http://languagetool:8010` |
| Memory | LanguageTool needs about **1 to 2 GB**; `compose.yaml` gives the Java heap 512 MB to 1.5 GB (`OEA_LANGUAGETOOL_HEAP_MIN`, `OEA_LANGUAGETOOL_HEAP_MAX` in `.env`) |

Change the published address with `OEA_LANGUAGETOOL_BIND` and `OEA_LANGUAGETOOL_PORT` in `.env`. Update the image by raising the digest in `compose.yaml`; the backend needs no variable for it. The service works without internet access: it loads no model and no n-gram data when it starts, so it fits an air-gapped installation.

## Set the URL

1. Open **System settings**.
2. In **Spell checking**, enter the **LanguageTool server URL**: `http://languagetool:8010` for the service of `compose.yaml`. It is an absolute `https` URL, or `http` when its host is an allowed host; it has no user name, query or fragment and at most 2000 characters. Leave it empty to use only the check of the browser.
3. Under **Allowed internal hosts**, add `languagetool`. The address of the service is private, and OEA refuses a server in the internal network unless its host is allowed. At most 20 hosts, each a host name or IP address without scheme, port or path.
4. Choose **Test connection**. It checks a short fixed text at the URL in the field, also if you have not saved it, and never shows the answer of the server.
5. Choose **Save**.

Every change is recorded in the audit log as `settings.spell-checking-changed`, with the old and the new values. If another administrator saved first, you are asked to reload.

::: danger Chapter text is sent to the server
With a URL set, the text of the chapters people edit is sent to this server to be checked, in blocks, after a short pause in typing. The section shows this as a notice. Use the service of `compose.yaml` or another server you operate, and enter an external `https` server only if you trust it with your content. OEA sends no API key, so a public service with a key is not supported.
:::

## Test results

| Result | Meaning |
|---|---|
| The connection works | the server answered a check as a LanguageTool server does |
| The address of the server is not allowed | the host resolves to a private, loopback or metadata address and is not an allowed host |
| The server is not reachable | no connection |
| The server did not answer in time | no answer within 10 seconds (connecting: 5 seconds) |
| The server answered, but not as a LanguageTool server does | a status other than 200, a redirect, an answer that is not JSON with a list of matches, or one larger than 2 MB |
| The server could not be reached securely | the TLS handshake or the certificate of the host failed |

## Rules for the requests of OEA

The browser never talks to LanguageTool: the backend does, under the same outbound request controls as for PlantUML. The host name is resolved once, when the request is made, and the connection goes only to the addresses checked; a host that resolves to a loopback, link-local, private, unique-local, CGNAT (`100.64.0.0/10`) or cloud metadata address is refused unless it is an allowed host; redirects are not followed; the answer must be JSON of at most 2 MB within 10 seconds. **What is sent:** the text of the chapter, and the text of an entity description or a free-text property, once the person who edits it stops typing, and nothing else. The text and the answer are never logged and not audited. Without a URL, nothing is sent anywhere.

## Through the API

The settings are `GET` and `PUT /admin/spell-checking` (the `PUT` needs `If-Match` with the version of the `ETag`), the test is `POST /admin/spell-checking/test`. People who may write chapters (`entity:write` or `solution:write`) check a text with `POST /documentation/spell-check`; `GET /rendering/capabilities` reports `spellChecking`. See the [API reference](../api/).
