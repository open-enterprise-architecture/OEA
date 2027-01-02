---
title: Persons and their access
covers:
  screens: [SCR-075, SCR-076]
  stories: [US-185, US-191]
---

# Persons and their access

The page **Persons** (link in the menu *Administration*) lists the accounts of the people who work with OEA, with name, e-mail address and status. You need the permission `person:manage`. Choose a name to open the page of the person, in its own tab. Assigning roles works through the [API](./roles-and-permissions#assign-roles-to-a-single-person).

<Screenshot name="persons" alt="Page Persons with the list of accounts, the filter and the button New person" />

The field above the list filters by name or e-mail address. The list shows up to 100 accounts at once; narrow the filter to find the others.

| Status | Meaning |
|---|---|
| *Invited* | the person has not logged in yet |
| *Active* | the person can log in |
| *Inactive* | the login is blocked for the time being |
| *Offboarded* | the access was ended |

## Create a person {#create}

1. Choose **New person**, enter name and e-mail address and choose **Create**. An e-mail address belongs to one person only. Name and address cannot be changed afterwards.
2. The page of the person opens with the status *Invited*. Give the person a way to log in: [bind an identity](#identities) or [set an initial password](#password).
3. Assign the roles.

## The page of a person {#person}

<Screenshot name="person" alt="Page of a person with the sections Account, Identities, Password and second factors, and Element in the architecture" />

The page offers only what is possible for this person, and says why something is missing. Your own account is an exception you cannot get around: another administrator has to change its status, password, second factors and element.

If someone else changed the person while you had the page open, OEA says so and changes nothing. Choose **Reload** and decide again.

### Change the status or end the access {#status}

| Action | Effect |
|---|---|
| **Set inactive** | the person can no longer log in, and open sessions end at once; the roles are kept |
| **Activate** | the person can log in again, with the same roles |
| **Offboard** | open sessions and all assigned roles end at once; this cannot be undone |

Before you confirm, the dialog names how many sessions and roles end. You can enter a reason, which the [audit log](./audit-log) records. OEA refuses to take the access of the last person who can administer the instance.

### Identities {#identities}

An identity connects the person with an account of an [identity provider](./identity-providers). Choose **Bind identity**, the provider, and enter the *subject*: the unchangeable ID at the provider (`sub`, in Entra ID the object ID `oid`), not the e-mail address. **Remove identity** ends this way to log in; open sessions go on until you [change the status](#status).

The first identity of a new instance ends the [setup phase](../setup/first-administrator#the-setup-phase) and needs a second factor on your own account.

### Password and second factors {#password}

This section offers a password only while [password login of persons](./operations#password-login-of-persons) is switched on.

- **Set initial password**: OEA generates a password, or you enter one that meets the [password policy](./identity-providers#password-policy). The person logs in with the e-mail address and has to choose an own password first.
- **Reset password**: for a person who forgot it. The old password stops working, the open sessions end, and you get a new temporary one.
- **Reset second factors**: for a person who lost the device. The person logs in with the password alone and sets up a new second factor.

A generated password is shown only once. Copy it and hand it over through a separate channel. The dialog says until when it has to be used.

If a person holds an administrative role, only the local system admin account can reset password and second factors.

### Element in the architecture {#element}

The element stands for the person in the model; [property visibility through connections](./property-visibility#person-metatype) starts from it. Choose **Link element** and search by name. You find active elements of the entity type for persons that no account is linked to yet. A link that comes from the [account mapping](./property-visibility#account-mapping) is marked; a link you set yourself takes precedence.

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
