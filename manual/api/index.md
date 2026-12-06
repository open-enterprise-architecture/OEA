---
title: Using the API
covers:
  screens: []
  stories: []
---

# Using the API

Every function of OEA is available through its REST API. The API is described by the contract `api/openapi.yaml` (OpenAPI 3.1); the pages of this chapter are generated from it and list only the operations implemented in this version.

## Base URL

All operations are under `/api/v1` of the instance, for example `https://oea.example.org/api/v1/health`.

## Authentication

There is no anonymous access, except for a few public operations (health, setup, login). The web interface uses a **session**:

1. Log in with `POST /auth/local/login` (local system admin account) or through an identity provider (`GET /auth/oidc/{providerId}/start`).
2. The session is the cookie `__Host-OEA_SESSION`. The login answer contains a `csrfToken`.
3. Send the token in the header `X-XSRF-TOKEN` with every changing request (`POST`, `PUT`, `PATCH`, `DELETE`).
4. End the session with `POST /auth/logout`.

[Log in for administration through the API](../administration/#log-in-for-administration-through-the-api) shows this with `curl`.

Scripts and integrations use an **access token** of a service account instead: see [API access without a browser](./access-without-browser).

## Permissions

Every operation states its required access:

- **public**: no authentication
- **any authenticated principal**: any session; checks on the object itself may apply
- **permission**: the listed permissions are required; *one of the permissions* means that one of them suffices; *additionally … when …* names permissions that a particular request needs in addition

Permissions come from roles, see [Roles and permissions](../administration/roles-and-permissions).

## Changing shared resources: the version round trip {#versions}

Several people change the shared resources of OEA at the same time: plateaus, the deltas of a solution, the configuration of a catalog, the folders of the navigation tree, the metamodel with its labels, persons, service accounts and the administration settings. So that the last save does not silently overwrite the others, every such resource has a **version**. The version starts at 1 and grows by one with every change.

1. Read the resource. The answer carries the version as `version` in the body and, when the answer is exactly that resource, as the header `ETag` (`"3"`). A few answers are lists: the property visibility and the labels of a language carry the version only in the `ETag`.
2. Send the changing request (`PUT`, `PATCH`, `DELETE`, or a `POST` that changes the resource, for example the go-live of a plateau) with the header `If-Match` and the version you read:

```bash
curl "${auth[@]}" -X PUT -H 'If-Match: "3"' -d '{"name": "Target 2027"}' "$OEA/plateaus/$PLATEAU"
```

3. The answer carries the new version. If someone else changed the resource since you read it, the answer is **412** (`urn:oea:problem:stale-version`) with the current version in `currentVersion`; nothing changes. Read the resource again, apply your change to what you find and send it with the new version. Without the header the answer is **428** (`urn:oea:problem:precondition-required`).

`If-Match` accepts exactly one strong `ETag` with a number from 1 to 2147483647 without a leading zero. Every other value answers 412: `*`, a weak value (`W/"3"`), a list (`"3", "4"`), a value without quotes, `"0"` and `"03"`. A permission is checked before the version, so a missing permission answers 403 even with a stale version.

Only your own resources under `/me/` (the preferences and your second factors) need no `If-Match`. Creating a resource, for example a plateau, a catalog or a folder, needs none either.

## Errors

Errors are answered as RFC 9457 problem details (`application/problem+json`). The field `type` names the problem as `urn:oea:problem:<name>`, for example `urn:oea:problem:validation-failed`; the reference lists the problem types per response.

- `401`: not authenticated, or the session has ended
- `403`: a required permission is missing; the answer does not reveal which one
- `404`: the object does not exist – or you may not see it
- `412`: the resource was changed since you read it; see [the version round trip](#versions)
- `428`: the header `If-Match` is missing
- `413`: the request body is too large (see [Request size limits](../administration/operations#request-size-limits))
- `422`: the request is well-formed but not valid

## Reference

The reference has one page per area of the API; open it in the sidebar.
