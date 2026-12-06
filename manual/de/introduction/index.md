---
title: Was OEA ist
covers:
  screens: []
  stories: []
---

# Was OEA ist

OEA – Open Enterprise Architecture – ist ein Open-Source-Werkzeug für das Enterprise Architecture Management. Damit erfasst du die Bestandteile der Architektur deiner Organisation (Anwendungen, Daten, Technologie), beschreibst sie mit den Eigenschaften, die deine Organisation braucht, und betrachtest sie in Tabellen und später in Diagrammen und Dashboards.

## Editionen

- **Community Edition**: Open Source unter der GNU Affero General Public License 3.0 (AGPL-3.0)
- **Enterprise Edition**: derselbe Kern mit zusätzlichen Funktionen unter einer proprietären Lizenz

Dieses Handbuch beschreibt die Community Edition.

## Begriffe

OEA hält den aktuellen Stand deiner Architektur im **Repository**: **Entitäten** der Typen, die dein **Metamodell** festlegt, entweder Komponenten wie Anwendungen oder **Verbindungen** zwischen ihnen. **Kataloge**, **Diagramme**, **Dashboards** und das **Portal** zeigen das Repository. **Lösungen** planen Änderungen, allein oder auf ein **Plateau** hin, und übernehmen sie mit ihrem Go-live ins Repository. [Begriffe](./concepts) erklärt diese Begriffe und wie sie zusammenhängen.

## Was die aktuelle Version bietet

Dieses Handbuch beschreibt den Entwicklungsstand von OEA. Es enthält die Funktionen, die implementiert sind:

- eine Instanz installieren, ihren ersten Administrator einrichten, einen Identity-Provider anbinden und Rollen über seine Gruppen vergeben
- Metamodell-Pakete importieren und das Metamodell bearbeiten: Entitätstypen, Verbindungstypen, Eigenschaften, Schichten, Viewpoints und Dokumentensammlungen
- Kataloge, den Navigationsbaum, Dashboards und das schreibgeschützte Portal
- Diagramme in der Notation ihres Viewpoints, Details und Änderungshistorie von Entitäten, gelöschte Entitäten und Datenherkunft
- die Dokumentation von Entitäten in Kapiteln, mit Mermaid-, PlantUML-, Draw.io- und OEA-Diagrammen
- Lösungen und Plateaus: Änderungen planen, vergleichen, Konflikte auflösen und live nehmen
- Entitäten im Batch schreiben und jede andere Funktion über die API

::: info Weboberfläche
In diesem Entwicklungsstand läuft die Weboberfläche in der Entwicklungsumgebung des Repositorys (`scripts/dev.sh`, siehe den [Development Guide](https://github.com/open-enterprise-architecture/OEA/blob/main/docs/development.md)). Das Betreiber-Setup aus [Installation](../setup/installation) stellt die API bereit; alle Funktionen dieses Handbuchs stehen auch über die [API](../api/) zur Verfügung.

Die Screenshots dieses Handbuchs entstehen automatisch in dieser Umgebung mit ihren Beispieldaten (Instanz `acme`, Benutzer des Entwicklungs-Realms).
:::
