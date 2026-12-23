# Spec Delta

## ADDED Requirements

### Requirement: Background reads are no activity

A request the client marks as a background read, and the event stream, SHALL be authenticated and authorized like any other request but SHALL NOT count as activity for the idle timeout; an expired session SHALL be refused. The client SHALL mark every request it starts without user input, the polls of notifications and labels included.

Trace: US-167 AC9, REQ-165 AC1, design D5

#### Scenario: Unattended live view

- **GIVEN** an open catalog that keeps reading in the background, and the notification bell that polls
- **WHEN** the person does nothing until the idle timeout is reached
- **THEN** the session has ended, the stream closes, and the next background read is refused with 401

#### Scenario: Normal request

- **WHEN** the person opens another page just before the idle timeout
- **THEN** the session continues
