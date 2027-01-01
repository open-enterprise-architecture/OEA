---
title: Four-eyes approval
covers:
  screens: [SCR-038, SCR-039, SCR-071]
  stories: [US-150, US-183]
---

# Four-eyes approval

With four-eyes approval switched on, a **privileged change** takes effect only after a **second administrator** has approved it. It covers three kinds of change:

- **Role assignment**: assigning a privileged role to a person (a role with an administrative permission, for example `system-admin`).
- **IdP group mapping**: a new mapping to a privileged role, or a change that points an existing mapping to one.
- **Role permissions**: the administrative permissions of a new custom role, or those added to an existing one. Everything else of the role applies at once; only these permissions wait for approval.

Four-eyes approval is **off by default**. You need the permission `settings:manage` to switch it on or off.

## Switch it on

1. Open **System settings** (route `/admin/settings`).
2. In the section **Four-eyes approval**, switch on **Require approval by a second administrator**.
3. Set the **Approval timeout (days)**: 1 to 30, default 7.
4. Choose **Save**.

Switching on needs **at least two active administrators** (persons with an administrative role). Otherwise the page says "Four-eyes approval needs at least two administrators." and nothing changes. The timeout applies to new requests; a pending request keeps its own expiry.

**Switching off cancels every pending request.** The page asks first and names the number of pending requests. The cancelled changes do not take effect, and the requesters are notified. Every change of the setting is recorded as `settings.privileged-change-approval-changed`.

## Request a change

You change nothing differently: assign the role, save the mapping, create or change the role as before. While four-eyes approval is on, the answer is a **request** instead of the change. A new or changed custom role appears at once with the badge **Waiting for approval** on its administrative permissions and the notice that they wait for a second administrator. All other administrators with `role:assign` get a notification.

A role whose administrative permissions wait for approval **cannot be assigned, mapped, changed or deleted** (the API answers 409 `role-approval-pending`) until the request is decided. People who already hold the role keep what it granted before.

You can **withdraw** your own request at any time on the page *Approval requests*.

## Decide on requests

Administrators with `role:assign` open **Approval requests** in the menu *Administration* (route `/admin/approval-requests`). The page lists the pending requests; the filters show approved, rejected, expired and cancelled ones, by kind.

- **Approve** applies the change and takes an optional comment (at most 500 characters).
- **Reject** needs a reason (1 to 500 characters); the change does not take effect.

You **cannot decide** on a request that

- you made yourself (the button reads **Withdraw**),
- concerns you (you are the assignee, or a member of the mapped group, or hold the role).

The local **system admin account** can make and withdraw requests, but it never approves or rejects the request of someone else; a second administrator has to be a person. A request with a conflict of duties (SoD-3) shows a warning; the approver decides knowing it.

If the situation changed meanwhile (the role or the person no longer exists, the last administration path would be lost), the approval is refused with a message and the request stays pending until it expires or is rejected.

## Expiry

A request not decided before its expiry is set to **Expired** by a job that runs every minute; the change does not take effect and the requester is notified. A decision attempted after the expiry is refused with the message that the request has expired.

## Notifications

The bell in the menu bar shows the number of unread notifications for persons (not for the local system admin account). It opens the latest ones: a request waits for your decision, your request was approved, rejected, expired or cancelled, or a privileged change was applied. Each links to the page *Approval requests*. **Mark all as read** clears the count. Notifications are kept for 90 days. Comment threads of diagrams use the same bell (a mention, or a reply, resolution or reopening in a thread you wrote in); these notifications open the diagram with the thread, see [Comment threads](../usage/diagrams#comment-threads). There is no e-mail in this version.

## Audit

Requests and decisions are recorded as `approval.requested`, `approval.approved`, `approval.rejected`, `approval.expired` and `approval.cancelled`; the effect of an approval carries the request ID and the approver (`role.assigned`, `idp-mapping.created`, `idp-mapping.changed`, `role.permissions-approved`). A refused decision by the requester is recorded as `authz.denied` with the reason `self-approval`.
