---
title: Webportal
covers:
  screens: [SCR-038]
  stories: [US-186]
---

# Webportal

Du entscheidest, ob das [Portal](../usage/portal) das Repository zeigt. Dafür brauchst du die Berechtigung `settings:manage`.

1. Öffne die **Systemeinstellungen** (Route `/admin/settings`).
2. Stelle im Abschnitt **Webportal** die beiden Schalter ein.
3. Wähle **Speichern**.

| Schalter | Zu Beginn | Wirkung |
|---|---|---|
| **Repository für das Webportal freigeben** | ein | Das Portal zeigt die geteilten Kataloge, die Dashboards, den Navigationsbaum, die Entitäten und die Diagramme des Repositorys |
| **Notizen der Diagramme freigeben** | aus | Das Portal zeigt auch die [Haftnotizen](../usage/diagrams#notes) der Diagramme. Ohne Freigabe des Repositorys wirkt dieser Schalter nicht und ist deaktiviert; er behält seinen Wert |

## Ohne Freigabe

- Das Portal zeigt niemandem einen Katalog, ein Diagramm, ein Dashboard oder einen Ordner, und die Adresse eines Katalogs, eines Dashboards, einer Entität oder eines Diagramms im Portal meldet, dass nichts gefunden wurde. Das gilt auch für Leute, die in der Anwendung arbeiten können.
- Die Anwendung selbst ändert sich nicht: Wer `entity:read` hat, sieht dort alles wie bisher.

Eine Änderung wirkt sofort. Offene Seiten des Portals folgen ohne Neuladen.

Kommentare in Diagrammen und Dokumenten erscheinen nie im Portal. Die [Sichtbarkeit von Eigenschaften](./property-visibility) gilt im Portal unabhängig von der Freigabe.

Jede Änderung steht im [Audit-Log](./audit-log) als `settings.portal-release-changed` mit den alten und den neuen Werten.

## Über die API

`GET /admin/settings/portal-release` liefert `repositoryReleased` und `notesReleased` mit der Version im `ETag`; `PUT` ändert beide und braucht die Version in `If-Match`.
