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

Trace: design D7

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

The header SHALL show persons a bell with the unread count, updated every 60 s while the window is visible, and a list of the latest notifications, localized, each linking to SCR-071, with "Mark all as read".

Trace: owner decision 2026-12-17, design D8

#### Scenario: Unread count

- **GIVEN** Paul has 2 unread notifications
- **WHEN** Paul opens the application
- **THEN** the bell shows 2, and after "Mark all as read" it shows none
