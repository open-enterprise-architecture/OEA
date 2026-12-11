---
title: Enterprise Continuum
covers:
  screens: [SCR-034]
  stories: [US-107, US-108]
---

# Enterprise Continuum

Das Enterprise Continuum ist die Bibliothek wiederverwendbarer Bausteine: **Architektur-Bausteine** (Architecture Building Blocks, ABB) beschreiben, was eine Fähigkeit braucht, **Lösungs-Bausteine** (Solution Building Blocks, SBB) sind die Produkte und Komponenten, die sie umsetzen. Bausteine sind gewöhnliche Entitäten mit eigenen Typen; Kataloge, Historie, Berechtigungen, Diagramme und Lösungen funktionieren für sie wie für jede andere Entität. Die Seite *Enterprise Continuum* ist die Bibliotheksansicht; diese Seite behandelt die Bibliothek, das Formular *Neuer Baustein*, die Verfeinerung und ihre Regeln.

Du brauchst `entity:read` (zum Beispiel die Rolle `viewer`), um die Bibliothek zu öffnen, und `entity:write` (Rolle `enterprise-architect`), um Bausteine anzulegen. Die Typen kommen mit dem [Continuum-Paket](../administration/metamodel-packages#continuum-package); welche Typen welche Rolle spielen, legt das [Continuum-Modell](../administration/metamodel-editing#continuum-model) fest.

## Die Bibliothek {#library}

Wähle *Enterprise Continuum* im Menü. Die Seite zeigt je Wert der Continuum-Ebene eine Spalte in deren Reihenfolge (mit dem Paket: *foundation*, *common-systems*, *industry*, *organization*) und die Spalte *Ohne Ebene* für Bausteine ohne lesbare Ebene. Jede Spalte zeigt ihre ersten 50 Bausteine als Karten; *Mehr laden* fügt die nächsten 50 an.

Eine Karte zeigt:

- den **Namen** mit *Details anzeigen*, das die [Details](./entity-details) der Entität öffnet, und die **Art** *ABB* oder *SBB*;
- bei einem ABB *Verfeinert* und den Namen des verfeinerten ABB;
- bei einem SBB *Implementiert* und die Namen der implementierten ABB (die ersten 20, danach *+N* für weitere) sowie den **Governance-Status** (*approved*, *acceptable*, *deprecated* oder *prohibited*);
- *Eingeschränkt*, wo du einen Wert nicht lesen darfst: eine Ebene oder einen Status, den die [Sichtbarkeit von Eigenschaften](../administration/property-visibility) vor dir verbirgt. Ein Baustein mit eingeschränkter Ebene steht unter *Ohne Ebene*.

**Filter:** *Art* (*Alle*, *ABB*, *SBB*) und *Name*, ein Teil des Namens mit höchstens 100 Zeichen, ohne Beachtung der Groß- und Kleinschreibung. Beide stehen in der Adresse der Seite, sodass du sie kopieren oder mit „Zurück“ erreichen kannst. Namen sind nicht eindeutig: Zwei Bausteine mit demselben Namen auf verschiedenen Ebenen stehen nebeneinander.

Drei Hinweise ersetzen die Spalten: *Das Continuum-Modell ist unvollständig*, solange die Entitätstypen der Bausteine oder die Continuum-Ebene nicht gesetzt sind (mit `metamodel:write` führt die Schaltfläche *Continuum-Modell öffnen* zur Einstellung), *Noch keine Bausteine.* für eine leere Bibliothek und *Kein Baustein passt zu den Filtern.*

Die Seite bietet **keine Aktion zum Bearbeiten oder Löschen**. Ein Baustein ist eine Entität: Bearbeite und lösche ihn dort, wo du jede Entität bearbeitest, in einem Diagramm des Viewpoints *Enterprise Continuum* mit seinem Detailbereich, über den [Batch](./entities-batch) oder in einer [Lösung](./solutions). Seine Verfeinerungen und Implementierungen stehen im Reiter *Verbindungen* seiner Details unter *Refines* und *Implements*, in beide Richtungen.

## Einen Baustein anlegen {#create}

Mit `entity:write` öffnet *Neuer Baustein* ein Formular:

1. Wähle die **Art**: *ABB* oder *SBB*.
2. Gib den **Namen** ein (1 bis 255 Zeichen, nicht leer) und optional eine **Beschreibung** (bis zu 2000 Zeichen).
3. Fülle die Eigenschaften des Typs. Ein ABB hat *Continuum Level*, *Maturity Level* und *ABB Governance Status* (alle Pflicht) und optional *Industry* und *Specifications*; ein SBB hat *SBB Governance Status* (Pflicht) und optional *Continuum Level*, *Maturity Level*, *Vendor*, *Product Version* und *Evaluation Notes*. *Industry* ist als Pflicht markiert, solange die Ebene *industry* ist.
4. Suche bei einem ABB das **verfeinerte ABB** nach Namen (höchstens eines). Suche bei einem SBB die **implementierten ABB** nach Namen (bis zu 50; ein 51. wird mit einer Meldung abgelehnt).
5. Wähle *Anlegen*.

Der Baustein und seine Verbindungen werden in einem Schritt geschrieben: Entweder wird alles gespeichert oder nichts. Ein abgelehntes Formular bleibt mit deiner Eingabe offen, und jeder Fehler steht an seinem Feld. Danach erscheint die Karte in ihrer Spalte.

| Feld | Grenze | Fehler |
|---|---|---|
| Name | 1 bis 255 Zeichen | `422` am *Namen* |
| Beschreibung | bis zu 2000 Zeichen | `422` an der *Beschreibung* |
| Implementierte ABB | 0 bis 50, jedes einmal | `400` darüber oder bei einem Duplikat |
| Eigenschaftswerte | bis zu 50 in der Anfrage | `400` darüber |
| Industry | nötig auf der Ebene *industry* | `422 INDUSTRY_REQUIRED` an *Industry* |
| Verfeinertes oder implementiertes ABB | ein aktives ABB | `422` am Feld; ein gelöschtes, unbekanntes oder kein ABB wird abgelehnt |

## Verfeinerung und ihre Regeln {#refinement}

*Refines* verbindet ein ABB mit dem allgemeineren ABB, das es verfeinert; *Implements* verbindet einen SBB mit einem ABB, das er implementiert. Zwei Regeln gelten überall, wo eine Verbindung geschrieben wird: im Diagramm, über das Formular, den Batch, `POST /connections`, die Wiederherstellung einer gelöschten Entität und in einer Lösung.

- **Kein Zyklus:** Eine Verbindung *Refines*, die zu ihrer Quelle zurückführen würde, auch über mehrere ABB oder zum ABB selbst, wird mit `422 REFINEMENT_CYCLE` abgelehnt. Die Meldung nennt den Zyklus mit den Namen der Entitäten, höchstens 20: *Cycle detected: A → B → A*.
- **Ein verfeinertes ABB:** Ein ABB verfeinert höchstens ein ABB; ein zweites *Refines* von ihm wird mit `422 REFINEMENT_NOT_UNIQUE` abgelehnt, das das ABB nennt, das es schon verfeinert. Mehrere ABB dürfen dasselbe verfeinern.
- **Industry:** Ein ABB auf der Ebene *industry* braucht nach jedem Schreiben einen Wert von *Industry*. Ihn zu entfernen wird mit `422 INDUSTRY_REQUIRED` abgelehnt, auch für ein neues ABB im Diagramm, eine Versionswiederherstellung und ein Delta einer [Lösung](./solutions). Ein SBB auf dieser Ebene braucht keinen.

Eine Verbindung, die beim **Wiederherstellen einer gelöschten Entität** eine Regel brechen würde, bleibt gelöscht; die Antwort nennt sie mit dem Grund `refinement-cycle` oder `refinement-not-unique`. Eine solche Verbindung allein wiederherzustellen wird mit `422` abgelehnt. Im Diagramm speichert ein abgelehntes Speichern nichts und nennt die neue Verbindung (`newConnections[i]`) mit ihrem Code.

Die Regeln gelten für die Teile, die das [Continuum-Modell](../administration/metamodel-editing#continuum-model) nennt; ein Teil, der nicht gesetzt ist, schaltet seine Regel aus.

## Über die API

`GET /continuum/building-blocks` listet die Bausteine (`entity:read`): `kind` (`abb` oder `sbb`), `level` (die ID eines Werts der Continuum-Ebene oder `none`), `q` (0 bis 100 Zeichen), `pageSize` (1 bis 200, Standard 50) und `cursor`. `POST /continuum/building-blocks` legt einen an (`entity:write`) mit `kind`, `name`, `description`, `properties`, `refinesId` oder `implementsIds`; die Antwort ist `201` mit `entityId`, `version` und `connectionIds`, und das Audit zeigt `entity.created` für die Entität und jede Verbindung mit einer Batch-ID. Ein Wert einer eingeschränkten Eigenschaft braucht eine ihrer Schreibrollen (sonst `403`). Ein Lesen über eine [Override-Rolle](../administration/property-visibility#override-roles) wird als `property-override-access` mit dem Kanal `continuum-library` auditiert.
