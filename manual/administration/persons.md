---
title: Persons and personal data
covers:
  screens: [SCR-075]
  stories: [US-185]
---

# Persons and personal data

The page **Persons** (link in the menu *Administration*) lists the accounts of the people who work with OEA, with name, e-mail address and status. You need the permission `person:manage`. Creating a person and changing the status or the roles work through the [API](./identity-providers).

The field above the list filters by name or e-mail address. The list shows up to 100 accounts at once; narrow the filter to find the others.

| Status | Meaning |
|---|---|
| *Invited* | the person has not logged in yet |
| *Active* | the person can log in |
| *Inactive* | the login is blocked for the time being |
| *Offboarded* | the access was ended |

## Answer a request for access

Someone may ask which data you store about them, for example under the GDPR or the Swiss data protection act. OEA gives you the answer as one file.

Besides `person:manage` you need the permission `audit:read`, because the file contains the audit events of the person. The roles `security-admin` and `auditor` together have both. Without `audit:read` the page tells you that it is missing.

1. Find the person in the list. The status does not matter: the data of an offboarded person is complete too.
2. Choose **Export data**. OEA builds the file and your browser downloads it as `personal-data-<id>-<date>.json`.
3. Read the file before you hand it over, in particular the free text (see [below](#others)).

### A person without an account {#without-account}

Some persons appear only in the architecture, for example as the owner of an application, and never log in. Search for them under **Persons without an account** with at least 2 characters of the name, and choose **Export data**. Deleted persons are found as well and are marked. At most 50 persons are shown; enter more of the name if yours is missing.

A new person who is only proposed in a solution is found as soon as the solution is live.

### Your own data

Every person exports the own data in the [profile](../usage/login#your-profile), without a permission and without asking you.

## Content of the file {#content}

The file is complete: nothing is cut, and all parts show the same moment.

| Part | Content |
|---|---|
| `account` | name, e-mail address, status, settings |
| `identities`, `credentials` | identity providers, and the kind and times of passwords, authenticator apps and passkeys |
| `roleAssignments`, `approvalRequests` | roles with period and reason, and requests about the person |
| `sessions` | times, IP address and browser |
| `notifications` | kind and times |
| `architecture` | the element that stands for the person, with values, history, connections, documentation and planned changes |
| `texts` | own notes and comments with their text; where others mentioned the person, without the text |
| `references` | everything else the person created, changed or decided: kind, name, what they did and when |
| `auditEvents`, `auditEventsAboutPerson` | the activity of the person, and what others did to the account |

For a person without an account the file contains only `architecture`.

### What the file leaves out {#others}

- **Passwords, secrets, keys and tokens** are not part of the file, not even in encrypted form.
- **Other persons** appear as `person-<id>` or `person-element-<id>`, the local system admin account as `system-admin`. In free text, such as comments and reasons, names stay as they were written. Check these texts before you hand the file over.
- **Values you may not read** are marked with `"restricted": true`. If the person should receive them, have someone export the file whose roles may read the property (see [Property visibility](./property-visibility)).

The file contains personal data. Store it only as long as you need it, and send it over a safe channel.

## Limits and audit log

Every export is recorded in the [audit log](./audit-log) with your name and the person, without the content. You can export 10 files per minute, and OEA builds 2 at the same time; if the page says that there are too many exports, try again after the stated time. The limit per minute is a [setting](./operations#rate-limits).

## Through the API

With a [session of the API](./index#log-in-for-administration-through-the-api):

```bash
# the data of an account
curl "${auth[@]}" -OJ "$OEA/admin/persons/$PERSON/personal-data"

# find a person without an account, then export
curl "${auth[@]}" "$OEA/admin/person-elements?q=muster" | jq '.items[] | {entityId, name}'
curl "${auth[@]}" -OJ "$OEA/admin/person-elements/$ENTITY/personal-data"
```
