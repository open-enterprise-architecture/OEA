## MODIFIED Requirements

### Requirement: Entity links in portal dashboards

In a dashboard opened in the portal, the entity name in the name column of a table widget SHALL select it by a click and open its portal view (SCR-051) by a double click or Enter. KPI, chart and text widgets show no entity and SHALL stay unchanged.

Trace: US-175, owner decisions 2026-12-10 and 2026-12-25, SCR-053, SCR-051

#### Scenario: Open an entity from a dashboard

- **GIVEN** Petra holds only the role `portal-reader`
- **WHEN** she double-clicks "CRM System" in a table widget of "IT Investment Planning"
- **THEN** the portal view of "CRM System" opens
