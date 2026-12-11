---
title: Enterprise Continuum
covers:
  screens: [SCR-034]
  stories: [US-107, US-108, US-111]
---

# Enterprise Continuum

Das Enterprise Continuum ist die Bibliothek wiederverwendbarer Bausteine: **Architektur-Bausteine** (Architecture Building Blocks, ABB) beschreiben, was eine Fähigkeit braucht, **Lösungs-Bausteine** (Solution Building Blocks, SBB) sind die Produkte und Komponenten, die sie umsetzen. Bausteine sind gewöhnliche Entitäten mit eigenen Typen; Kataloge, Historie, Berechtigungen, Diagramme und Lösungen funktionieren für sie wie für jede andere Entität. Die Seite *Enterprise Continuum* ist die Bibliotheksansicht; diese Seite behandelt die Bibliothek, das Formular *Neuer Baustein*, die Verfeinerung und ihre Regeln, die Hinweise der Governance und importierte Bausteine.

Du brauchst `entity:read` (zum Beispiel die Rolle `viewer`), um die Bibliothek zu öffnen, und `entity:write` (Rolle `enterprise-architect`), um Bausteine anzulegen. Die Typen kommen mit dem [Continuum-Paket](../administration/metamodel-packages#continuum-package); welche Typen welche Rolle spielen, legt das [Continuum-Modell](../administration/metamodel-editing#continuum-model) fest.

## Die Bibliothek {#library}

Wähle *Enterprise Continuum* im Menü. Die Seite zeigt je Wert der Continuum-Ebene eine Spalte in deren Reihenfolge (mit dem Paket: *foundation*, *common-systems*, *industry*, *organization*) und die Spalte *Ohne Ebene* für Bausteine ohne lesbare Ebene. Jede Spalte zeigt ihre ersten 50 Bausteine als Karten; *Mehr laden* fügt die nächsten 50 an.

Eine Karte zeigt:

- den **Namen** mit *Details anzeigen*, das die [Details](./entity-details) der Entität öffnet, und die **Art** *ABB* oder *SBB*;
- bei einem ABB *Verfeinert* und die Namen der verfeinerten ABB (die ersten 20, danach *+N* für weitere);
- bei einem SBB *Implementiert* und die Namen der implementierten ABB (die ersten 20, danach *+N* für weitere) sowie den **Governance-Status** (*approved*, *acceptable*, *deprecated* oder *prohibited*);
- das Abzeichen *Importiert – Paketname* für einen [importierten Baustein](#imported), mit der Paketversion als Tooltip, und ein Warnsymbol für einen SBB ohne ABB-Bezug, siehe [Governance-Hinweise](#governance);
- *Eingeschränkt*, wo du einen Wert nicht lesen darfst: eine Ebene oder einen Status, den die [Sichtbarkeit von Eigenschaften](../administration/property-visibility) vor dir verbirgt. Ein Baustein mit eingeschränkter Ebene steht unter *Ohne Ebene*.

**Filter:** *Art* (*Alle*, *ABB*, *SBB*) und *Name*, ein Teil des Namens mit höchstens 100 Zeichen, ohne Beachtung der Groß- und Kleinschreibung. Beide stehen in der Adresse der Seite, sodass du sie kopieren oder mit „Zurück“ erreichen kannst. Namen sind nicht eindeutig: Zwei Bausteine mit demselben Namen auf verschiedenen Ebenen stehen nebeneinander.

Drei Hinweise ersetzen die Spalten: *Das Continuum-Modell ist unvollständig*, solange die Entitätstypen der Bausteine oder die Continuum-Ebene nicht gesetzt sind (mit `metamodel:write` führt die Schaltfläche *Continuum-Modell öffnen* zur Einstellung), *Noch keine Bausteine.* für eine leere Bibliothek und *Kein Baustein passt zu den Filtern.*

Die Seite bietet **keine Aktion zum Bearbeiten oder Löschen**. Ein Baustein ist eine Entität: Bearbeite und lösche ihn dort, wo du jede Entität bearbeitest, in einem Diagramm des Viewpoints *Enterprise Continuum* mit seinem Detailbereich, über den [Batch](./entities-batch) oder in einer [Lösung](./solutions). Seine Verfeinerungen und Implementierungen stehen im Reiter *Verbindungen* seiner Details unter *Refines* und *Implements*, in beide Richtungen.

## Einen Baustein anlegen {#create}

Mit `entity:write` öffnet *Neuer Baustein* ein Formular:

1. Wähle die **Art**: *ABB* oder *SBB*.
2. Gib den **Namen** ein (1 bis 255 Zeichen, nicht leer) und optional eine **Beschreibung** (bis zu 2000 Zeichen).
3. Fülle die Eigenschaften des Typs. Ein ABB hat *Continuum Level*, *Maturity Level* und *ABB Governance Status* (alle Pflicht) und optional *Industry* und *Specifications*; ein SBB hat *SBB Governance Status* (Pflicht) und optional *Continuum Level*, *Maturity Level*, *Vendor*, *Product Version* und *Evaluation Notes*. *Industry* ist als Pflicht markiert, solange die Ebene *industry* ist.
4. Suche bei einem ABB die **verfeinerten ABB** nach Namen (beliebig viele, bis zu 50; ein 51. wird mit einer Meldung abgelehnt). Suche bei einem SBB die **implementierten ABB** nach Namen (bis zu 50; ein 51. wird mit einer Meldung abgelehnt). Solange die Art *SBB* ist und kein ABB gewählt ist, zeigt das Formular die Warnung *SBB ohne ABB-Bezug ist nur ein Eintrag im Produktkatalog*; du kannst den SBB trotzdem anlegen.
5. Wähle *Anlegen*.

Der Baustein und seine Verbindungen werden in einem Schritt geschrieben: Entweder wird alles gespeichert oder nichts. Ein abgelehntes Formular bleibt mit deiner Eingabe offen, und jeder Fehler steht an seinem Feld. Danach erscheint die Karte in ihrer Spalte.

| Feld | Grenze | Fehler |
|---|---|---|
| Name | 1 bis 255 Zeichen | `422` am *Namen* |
| Beschreibung | bis zu 2000 Zeichen | `422` an der *Beschreibung* |
| Verfeinerte ABB | 0 bis 50, jedes einmal | `400` darüber oder bei einem Duplikat |
| Implementierte ABB | 0 bis 50, jedes einmal | `400` darüber oder bei einem Duplikat |
| Eigenschaftswerte | bis zu 50 in der Anfrage | `400` darüber |
| Industry | nötig auf der Ebene *industry* | `422 INDUSTRY_REQUIRED` an *Industry* |
| Verfeinertes oder implementiertes ABB | ein aktives ABB | `422` am Feld (`refinesIds[i]`, `implementsIds[i]`); ein gelöschtes, unbekanntes oder kein ABB wird abgelehnt; ein importiertes ABB wird angenommen |

## Verfeinerung und ihre Regeln {#refinement}

*Refines* verbindet ein ABB mit dem allgemeineren ABB, das es verfeinert; *Implements* verbindet einen SBB mit einem ABB, das er implementiert. Zwei Regeln gelten überall, wo eine Verbindung geschrieben wird: im Diagramm, über das Formular, den Batch, `POST /connections`, die Wiederherstellung einer gelöschten Entität und in einer Lösung.

- **Beliebig viele Verfeinerungen:** Ein ABB verfeinert beliebig viele ABB, und mehrere ABB dürfen dasselbe verfeinern. Die Verfeinerungen bilden einen Graphen ohne Zyklus.
- **Kein Zyklus:** Eine Verbindung *Refines*, die zu ihrer Quelle zurückführen würde, über eines der ABB, die sie erreicht, oder zum ABB selbst, wird mit `422 REFINEMENT_CYCLE` abgelehnt. Die Meldung nennt den kürzesten solchen Zyklus mit den Namen der Entitäten, höchstens 20: *Cycle detected: D → C → B → D*.
- **Industry:** Ein ABB auf der Ebene *industry* braucht nach jedem Schreiben einen Wert von *Industry*. Ihn zu entfernen wird mit `422 INDUSTRY_REQUIRED` abgelehnt, auch für ein neues ABB im Diagramm, eine Versionswiederherstellung und ein Delta einer [Lösung](./solutions). Ein SBB auf dieser Ebene braucht keinen.

Eine Verbindung, die beim **Wiederherstellen einer gelöschten Entität** eine Regel brechen würde, bleibt gelöscht; die Antwort nennt sie mit dem Grund `refinement-cycle`. Eine solche Verbindung allein wiederherzustellen wird mit `422` abgelehnt. Im Diagramm speichert ein abgelehntes Speichern nichts und nennt die neue Verbindung (`newConnections[i]`) mit ihrem Code.

Die Regeln gelten für die Teile, die das [Continuum-Modell](../administration/metamodel-editing#continuum-model) nennt; ein Teil, der nicht gesetzt ist, schaltet seine Regel aus.

## Governance-Hinweise {#governance}

Zwei Hinweise ergeben sich aus den Verbindungen einer Entität. Sie werden beim Lesen der Entität berechnet, folgen also einer Änderung sofort, und sie blockieren nie einen Schreibzugriff.

- **Eingesetztes Produkt ist verboten – Migration erforderlich.** Eine Entität, die per *Instance Of* mit einem SBB im Governance-Status *prohibited* verbunden ist, zeigt diesen Hinweis mit den Namen dieser Produkte (die ersten 20, danach *+N*) im Reiter *Übersicht* ihrer [Details](./entity-details) und ihrer Ansicht im [Portal](./portal#entity-view) sowie als Markierung in den Zeilen der [Kataloge](./catalogs). Diagrammformen tragen keinen Hinweis. Ein gelöschtes Produkt oder eine gelöschte Verbindung zählt nicht. Ein Produkt zählt nur, wenn du seinen Governance-Status ohne [Override-Rolle](../administration/property-visibility#override-roles) lesen darfst; der Hinweis verrät nie einen Wert, den du nicht lesen darfst, und wird nicht auditiert.
- **SBB ohne ABB-Bezug ist nur ein Eintrag im Produktkatalog.** Ein SBB, der kein aktives ABB implementiert, zeigt diese Warnung dauerhaft in seinen Details, auf seiner Karte in der Bibliothek und im Formular *Neuer Baustein*. Verbinde ihn per *Implements* mit einem ABB, um sie zu entfernen.

Beide Hinweise brauchen im [Continuum-Modell](../administration/metamodel-editing#continuum-model) die Teile *Instance Of*, *SBB-Governance-Status* und *Wert prohibited* beziehungsweise *SBB* und *Implements*; ein nicht gesetzter Teil schaltet seinen Hinweis ab.

## Importierte Bausteine {#imported}

Ein Baustein oder eine Verbindung, die ein Inhaltspaket mitgebracht hat, trägt das Abzeichen **Importiert – Paketname** in den Details, in der Portalansicht, im Detailbereich eines Diagramms und auf seiner Karte; die Version des Pakets ist der Tooltip. Der Inhalt des Pakets ist schreibgeschützt (`422 IMPORTED_READ_ONLY`, für alle, auch für Administratorinnen und Administratoren):

- der **Name**, die **Beschreibung** und die Werte der **Eigenschaften des Pakets**;
- der **Elternknoten**, das **Löschen** und das **Wiederherstellen** eines gelöschten, auch als Teil einer Kaskade (einen eigenen Elternknoten mit importiertem Kind zu löschen wird abgelehnt), und das **Ausmustern** in einer [Lösung](./solutions);
- eine **Versionswiederherstellung** überspringt diese Felder (Grund *Importiert – nur lesbar*); eine Teilwiederherstellung, die eines auswählt, wird abgelehnt.

Schreibbar mit `entity:write` bleiben: die Werte **deiner eigenen Eigenschaften**, die deine Organisation dem Typ hinzugefügt hat (eine Änderung der Pflichtigkeit einer Paketeigenschaft macht sie nicht zu deiner eigenen), die [Dokumentation](./entity-documentation) des Bausteins und **deine eigenen Verbindungen** von oder zu ihm. Du kannst ein importiertes ABB verfeinern oder implementieren, es als Elternknoten unter eine eigene Entität stellen und deinen eigenen SBB löschen, der es implementiert. Im Diagramm lässt sich seine Form verschieben und aus dem Diagramm entfernen; das Kontextmenü bietet kein *Aus dem Repository löschen*, und der Detailbereich zeigt Name, Beschreibung und Paketwerte schreibgeschützt. Der Client verbirgt, was der Server ablehnt; der Server lehnt es in jedem Fall ab. Der Import von Inhaltspaketen selbst folgt in einer späteren Version.

## Über die API

`GET /continuum/building-blocks` listet die Bausteine (`entity:read`): `kind` (`abb` oder `sbb`), `level` (die ID eines Werts der Continuum-Ebene oder `none`), `q` (0 bis 100 Zeichen), `pageSize` (1 bis 200, Standard 50) und `cursor`. `POST /continuum/building-blocks` legt einen an (`entity:write`) mit `kind`, `name`, `description`, `properties`, `refinesIds` (bis zu 50) oder `implementsIds`; die Antwort ist `201` mit `entityId`, `version` und `connectionIds`, und das Audit zeigt `entity.created` für die Entität und jede Verbindung mit einer Batch-ID. Ein Wert einer eingeschränkten Eigenschaft braucht eine ihrer Schreibrollen (sonst `403`). Ein Lesen über eine [Override-Rolle](../administration/property-visibility#override-roles) wird als `property-override-access` mit dem Kanal `continuum-library` auditiert.
