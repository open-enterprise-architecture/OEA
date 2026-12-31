# identity/notifications Specification

## Purpose

In-app notifications of persons (US-150): the list of the own notifications with the unread count, marking them as read, the header bell and the retention of 90 days.

## Requirements

### Requirement: In-app notifications of privileged changes

The system SHALL notify, in the application: the administrators except the requester and the assignee of a new request; the requester of a decision by someone else, an expiry or a cancellation; and, while the setting is off, every administrator except the actor of a privileged change that takes effect.

Trace: US-150 AC1, AC2, REQ-194 AC1, AC2, AC6, owner decision 2026-12-17, design D7

#### Scenario: Setting off

- **GIVEN** the setting is off and Max and Paul hold `role:assign`
- **WHEN** Max assigns `security-admin` to Erika
- **THEN** the assignment is active at once, `role.assigned` with high severity exists, Paul has a notification naming Max, Erika and the role, and Max has none

#### Scenario: Request notified

- **GIVEN** the setting is on and Max, Paul and Sabine hold `role:assign`
- **WHEN** Max requests `system-admin` for Sabine
- **THEN** Paul has a notification, and Max and Sabine have none

### Requirement: Own notifications

A logged-in person SHALL list the own notifications newest first, at most 50 per page, with the unread count, and SHALL mark 1 to 100 of them or all as read. Notifications older than 90 days SHALL be deleted.

Trace: US-150, REQ-194, design D7

#### Scenario: Only own notifications

- **WHEN** Paul lists his notifications
- **THEN** only notifications for Paul are listed, with `unreadCount`

#### Scenario: Mark limits

- **WHEN** Paul marks 100 notifications as read
- **THEN** they are read
- **WHEN** Paul marks 101 or an empty list
- **THEN** the answer is 400 and nothing changes

#### Scenario: Retention

- **WHEN** the daily cleanup runs
- **THEN** a notification of exactly 90 days is deleted and one of 89 days is kept

### Requirement: Notification bell

The header SHALL show persons a bell with the unread count, updated every 60 s while the window is visible, and a list of the latest notifications, localized, with "Mark all as read". A notification of a comment thread SHALL link to the diagram with the thread, every other notification to SCR-071.

Trace: owner decision 2026-12-17, US-165 AC4, design D8 of us-150-four-eyes-approval, design D6

#### Scenario: Unread count

- **GIVEN** Paul has 2 unread notifications
- **WHEN** Paul opens the application
- **THEN** the bell shows 2, and after "Mark all as read" it shows none

#### Scenario: Thread notification linked

- **GIVEN** Kurt has a notification `comment-replied` and a notification `approval-approved`
- **WHEN** Kurt opens the bell
- **THEN** the first links to the diagram with the thread, and the second to SCR-071

### Requirement: Notifications of comment threads

The system SHALL notify, for a new comment, a resolution and an explicit reopening of a thread, the persons mentioned in the comment and every author of a comment of the thread, except the actor and persons who may no longer read the diagram, each person once per action, a mention first. The kinds SHALL be `comment-mentioned`, `comment-replied`, `thread-resolved` and `thread-reopened`; the payload SHALL hold no text.

Trace: US-165 AC4, AC5, AC8, REQ-201 AC1, owner decision 2026-12-18, design D6

#### Scenario: Mentioned

- **WHEN** Michael opens a thread with "@Kurt who owns this interface?" mentioning Kurt
- **THEN** Kurt has a notification `comment-mentioned` naming Michael and the diagram, and Michael has none

#### Scenario: Participants notified

- **GIVEN** Michael and Kurt wrote in a thread
- **WHEN** Anna replies, and then resolves the thread
- **THEN** Michael and Kurt each have `comment-replied` and `thread-resolved`, and Anna has none

#### Scenario: Mentioned participant notified once

- **GIVEN** Kurt wrote in the thread
- **WHEN** Michael replies mentioning Kurt
- **THEN** Kurt has one notification `comment-mentioned` for the reply

#### Scenario: Access withdrawn

- **GIVEN** Kurt wrote in the thread and has since lost `entity:read`
- **WHEN** Michael replies
- **THEN** Kurt receives no notification

#### Scenario: Reopened

- **GIVEN** Michael and Kurt wrote in a resolved thread
- **WHEN** Anna reopens it
- **THEN** Michael and Kurt each have `thread-reopened`, and Anna has none

#### Scenario: Reply reopens

- **GIVEN** Kurt wrote in a resolved thread
- **WHEN** Michael replies to it
- **THEN** Kurt has one notification `comment-replied` and no `thread-reopened`

#### Scenario: Edit adds a mention

- **WHEN** Michael edits his comment and adds a mention of Kurt
- **THEN** no one receives a notification

#### Scenario: Rejected action

- **WHEN** Michael's reply is rejected because it mentions Franz, who may not read the diagram
- **THEN** no one receives a notification

#### Scenario: Shown and linked

- **WHEN** Kurt opens the notification bell
- **THEN** the notification reads "Michael Meier mentioned you in CRM migration – target state" and links to the diagram with the thread
