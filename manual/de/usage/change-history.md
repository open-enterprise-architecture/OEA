---
title: Änderungshistorie
covers:
  screens: [SCR-026, SCR-027, SCR-029]
  stories: [US-170, US-098, US-099, US-100, US-101, US-102, US-103, US-104, US-105, US-106]
---

# Änderungshistorie

Jede Änderung an einer Entität erzeugt eine neue Version. Die Seite *Änderungshistorie* zeigt, wer eine Entität wann geändert hat, welche Felder jede Version geändert hat, und die Werte davor und danach. Du brauchst die Berechtigung `entity:read`; die Rollen `viewer`, `analyst` und `enterprise-architect` haben sie.

## Die Änderungshistorie öffnen

Doppelklicke den Namen einer Entität, oder fokussiere ihn mit Tab und drücke Enter, in einem [Katalog](./catalogs), im Explorer, in der [Datenherkunft](./data-lineage) oder im [Eigenschaftenbereich](./interface#select-and-open). Der Bereich zeigt dann den aktuellen Stand der Entität, und die Änderungshistorie öffnet sich in einem neuen [Tab](./interface#tabs) neben der Seite, von der du kamst, die offen bleibt. In einem Katalog oder einem Katalog des [Portals](./portal) hat die Zeile einer Entität außerdem *Historie*, und *Historie* im Eigenschaftenbereich tut dasselbe. *Zurück zum Katalog* aktiviert den Tab des Katalogs, von dem du gekommen bist, mit Seite, Sortierung und Filter wie du sie verlassen hast, oder öffnet ihn wieder, wenn du ihn geschlossen hast; von einer anderen Seite heißt der Link *Zurück*.

Im Explorer öffnet im Stand einer Lösung ein Doppelklick auf eine Entität, die im Repository existiert, die Historie des Repositorys; der Eigenschaftenbereich zeigt weiter den Stand in der Lösung. Wer nur `portal:read` hat, landet auf dem Tab *Historie* der [Portal](./portal)-Seite der Entität.

Die Seite hat zwei Spalten. **Rechts** stehen die Versionen, die neueste zuerst. **Links** steht der vollständige Stand der gewählten Version, überschrieben mit *Version N vom &lt;Zeit&gt; von &lt;Person&gt;* und markiert als *Aktuelle Version* oder *Frühere Version*. Zunächst ist die neueste Version gewählt. Ein Klick auf eine Version wählt sie und zeigt ihre Änderungen; ein Klick auf die Zeile einer Sitzungsgruppe wählt ihre neueste Version. Die Adresse behält die gewählte Version (`?version=3`), ein Neuladen zeigt sie also wieder. Eine ungültige oder unbekannte Version zeigt die neueste. Blendet ein Filter die gewählte Version aus, wird die neueste sichtbare gewählt, und ein Filter ohne Versionen sagt *Keine Version in diesem Filter*. In einem schmalen Arbeitsbereich (unter 768 px) stehen die Spalten untereinander, die Versionen zuerst. Eine gewählte frühere Version ändert den Eigenschaftenbereich nie; er zeigt immer den aktuellen Stand.

### Eine Entität, die eine Lösung vorschlägt

Eine vorgeschlagene Entität (*Neu* in einer Lösung) existiert im Repository noch nicht. Ihre Historienseite hat genau einen Eintrag, *Vorgeschlagen am &lt;Datum&gt; von &lt;Person&gt;* (und, falls der Vorschlag bearbeitet wurde, *zuletzt geändert am &lt;Datum&gt; von &lt;Person&gt;*, der Person, die ihn zuletzt bearbeitet hat), und links ihren Inhalt in der Lösung, markiert als *Vorgeschlagen in &lt;Lösung&gt;*. Sie hat keine früheren Versionen, kein Wiederherstellen, keinen Vergleich und keine Filter. Nach dem Go-live führt die Adresse zur Historie der Entität.

Hat die Entität [offene Punkte](./solutions#open-issues) einer Lösung, nennt ein Hinweis über den Einträgen sie mit einem Link zur Lösung. Bis sie aufgelöst sind, kann die Entität nicht wiederhergestellt werden.

## Die Einträge lesen

Jeder Eintrag zeigt:

- die **Versionsnummer**, bei der ersten Version *Erstellt*;
- die **Zeit** der Änderung in deiner lokalen Zeitzone;
- die **Person**, die die Änderung gemacht hat;
- die **geänderten Felder**: Systemfelder wie *Name* oder *Beschreibung* und die Eigenschaften mit ihrer Beschriftung.

Die Einträge nennen die geänderten Felder. Ihre Werte erscheinen, wenn du eine Version öffnest.

Eine Entität, die nach ihrer Erstellung nie geändert wurde, hat eine Version, den Eintrag *Erstellt* mit Zeit und Person, und links ihren Stand. Es gibt noch nichts zu vergleichen; *Vergleichen* und *Änderungen anzeigen* gibt es deshalb ab der zweiten Version. Bleibt bei einem Filter keine Version übrig, sagt die Seite, dass keine Version zum Filter passt.

## Die Werte einer Version ansehen

Wähle in einem Eintrag *Änderungen anzeigen*. Er listet jedes geänderte Feld mit seinem alten Wert rot und durchgestrichen und seinem neuen Wert grün; ein Feld ohne Wert zeigt *—*. Nur Felder, deren Wert sich unterscheidet, erscheinen. *Erstellt* hat keine Änderungen zum Anzeigen und kein *Änderungen anzeigen*.

*Vollständigen Stand vN anzeigen* listet jedes Feld der Entität so, wie es in dieser Version war: die Systemfelder und die Eigenschaften ihres Entitätstyps, auch leere. Es sind die Eigenschaften, die dem Entitätstyp zum Zeitpunkt der Version zugeordnet waren. Hat ein Paketimport eine Zuordnung später entfernt, fehlt eine leere Eigenschaft dieser Zuordnung in älteren Ständen; eine Eigenschaft, die damals einen Wert hatte, erscheint immer.

Versionen lassen sich weder ändern noch löschen.

## Zwei Versionen vergleichen

Wähle *Vergleichen* und dann zwei Versionen. Ein Bereich in der linken Spalte zeigt die Felder, deren Wert sich zwischen der früheren und der späteren Version unterscheidet. Ein Feld, das geändert und später zurückgeändert wurde, erscheint nicht. Wählst du eine dritte Version, ersetzt sie die zuerst gewählte. *Vergleich beenden* schliesst den Bereich und zeigt wieder den Stand der gewählten Version.

## Eine frühere Version wiederherstellen

Mit den Berechtigungen `entity:write` und `entity:restore` bietet jeder Eintrag ausser der aktuellen Version *Diese Version wiederherstellen*; die Rolle `enterprise-architect` hat beide. Die Aktion öffnet einen Dialog, der zeigt, was die Wiederherstellung tun würde, bevor sich etwas ändert:

- jedes Feld, dessen aktueller Wert von der Version abweicht, mit dem aktuellen Wert durchgestrichen und dem Wert nach der Wiederherstellung;
- die Felder, die **nicht wiederhergestellt** werden, mit dem Grund:
  - *fehlende Berechtigung*: Du darfst die Eigenschaft nach der [Sichtbarkeit von Eigenschaften](../administration/property-visibility) nicht schreiben;
  - *Die Eigenschaft gehört nicht mehr zum Entitätstyp*: Ihre Zuordnung zum Entitätstyp wurde inzwischen entfernt;
  - *Der Wert ist nicht mehr gültig*: Die Eigenschaft akzeptiert den Wert nicht mehr, zum Beispiel einen entfernten Listenwert;
  - *in der Quellversion nicht vorhanden*: Die Eigenschaft kam erst nach dieser Version zum Entitätstyp, deshalb behält die Wiederherstellung ihren Wert;
  - *importiert, nur lesbar*: Name, Beschreibung und die Eigenschaften des Pakets einer [importierten Entität](./continuum#imported) werden nie wiederhergestellt; nur die Eigenschaften, die deine Organisation dem Typ hinzugefügt hat. Bleibt sonst nichts übrig, antwortet die Wiederherstellung *Nichts wiederherzustellen*, und eine Teilwiederherstellung, die ein solches Feld auswählt, wird mit `422 IMPORTED_READ_ONLY` abgelehnt;
- Warnungen für Pflicht- oder empfohlene Eigenschaften, die danach leer wären. Sie blockieren die Wiederherstellung nie; eine leere Pflichteigenschaft wird danach als fehlend markiert, wie nach einer Änderung des Entitätstyps.

Wiederhergestellt werden der Name, die Beschreibung, das Kennzeichen *logisch* und die Eigenschaften. Die ID, der Entitätstyp sowie Quelle und Ziel einer Verbindung ändern sich nie. Du kannst einen Grund mit bis zu 1000 Zeichen angeben. *Wiederherstellen* ist deaktiviert, wenn nichts wiederhergestellt werden kann; *Abbrechen* ändert nichts.

Die Wiederherstellung schreibt eine neue Version. Sie trägt das Kennzeichen *Wiederhergestellt aus vN* und den Grund. Die Version vor der Wiederherstellung bleibt unverändert in der Historie, sodass du auch zu diesem Stand zurückkehren kannst.

Hat jemand die Entität geändert, nachdem du den Dialog geöffnet hast, sagt der Dialog das und zeigt die Vorschau des aktuellen Stands. Prüfe sie und bestätige erneut.

## Nur einzelne Felder wiederherstellen

*Teilweise wiederherstellen* in einem Eintrag öffnet einen Assistenten, der nur die Felder wiederherstellt, die du auswählst; alle anderen Felder behalten ihren Wert. Er braucht dieselben Berechtigungen wie die vollständige Wiederherstellung. Oben kannst du eine andere Quellversion wählen; der Assistent lädt dann neu und verwirft deine Auswahl.

1. **Allgemein:** Name, Beschreibung und das Kennzeichen *logisch*.
2. **Eigenschaften:** die Eigenschaften der Entität.
3. **Verbindungen:** die Verbindungen der Entität, die sich seit der Quellversion geändert haben oder hinzugekommen sind. Dieser Schritt ändert nichts. *Historie öffnen* führt zur Historie einer geänderten Verbindung, wo du sie einzeln wiederherstellst.
4. **Zusammenfassung:** die ausgewählten Felder mit ihrem aktuellen Wert und dem Wert nach der Wiederherstellung, die Warnungen und ein optionaler Grund.

In den ersten beiden Schritten zeigt eine Tabelle jedes Feld mit seinem Wert in der Quellversion und seinem aktuellen Wert. Nur Felder, die sich unterscheiden, sind auswählbar. Ein identisches Feld ist ausgegraut; ein Feld, das nicht wiederhergestellt werden kann, zeigt den Grund wie bei der vollständigen Wiederherstellung, und *(in der Quellversion nicht vorhanden)* für eine später hinzugekommene Eigenschaft. Ein ausgewähltes Feld zeigt seinen Wert nach der Wiederherstellung. Ein Schritt ohne Unterschiede wird mit einem Hinweis übersprungen, und *Überspringen* geht weiter, ohne im Schritt etwas auszuwählen. *Teilweise wiederherstellen* ist deaktiviert, bis du ein Feld auswählst.

Die neue Version zeigt *Teilweise wiederhergestellt aus vN* mit den wiederhergestellten Feldern, zum Beispiel *Teilweise wiederhergestellt aus v4 (Beschreibung, Owner)*.

## Eingeschränkte Felder

Eine Eigenschaft, die du nach der [Sichtbarkeit von Eigenschaften](../administration/property-visibility) nicht lesen darfst, zeigt nie ihren Wert, weder in den Änderungen noch im vollständigen Stand. Je nach den Einstellungen deiner Rollen für den Entitätstyp erscheint das Feld mit dem Badge *Eingeschränkt*, oder es fehlt. Fehlen alle Felder einer Version, bleibt die Version ohne Felder in der Liste, damit die Nummerierung keine Lücken hat.

## Filtern und mehr laden

- **Person:** Wähle eine Person, um nur ihre Versionen zu sehen. Die Liste bietet alle an, die die Entität geändert haben.
- **Zeitraum:** Wähle ein Start- und ein Enddatum. Beide Tage zählen ganz: Eine Version am Start- oder am Enddatum wird angezeigt.

Die Seite zeigt zuerst 50 Versionen. *Mehr laden* fügt die nächsten 50 hinzu.

## Über die API

`GET /entities/{id}/history` liefert die Versionen, die neueste zuerst, mit `from` und `to` (Zeitpunkte, einschliesslich), `actorId`, `page`, `pageSize` (1 bis 200, Standard 50) und `cursor` (der `nextCursor` der vorigen Seite, gesendet mit `page` + 1). Die Antwort nennt die Erstellung in `created` und alle Personen, die eine Version gemacht haben, in `actors`, unabhängig von den Filtern. Ein Start nach dem Ende wird mit 400 und `from` beantwortet, eine unbekannte Entität mit 404.

`GET /entities/{id}/versions/{version}` liefert den vollständigen Stand einer Version in `fields`, jedes mit `field`, `label`, `dataType`, `value` und `restricted`. `GET /entities/{id}/diff?from=2&to=7` liefert die Felder, deren Wert sich zwischen zwei Versionen unterscheidet, in `changes`, jedes mit `oldValue`, `newValue` und `redacted`; die Änderungen der Version N sind `from=N-1&to=N`. `from` muss mindestens 1 sein und vor `to` liegen, sonst 400 mit `from`; eine unbekannte Version wird mit 404 beantwortet. `PUT` und `DELETE` auf eine Version werden mit 405 beantwortet.

`GET /entities/{id}/restore?targetVersion=3` liefert die Vorschau einer Wiederherstellung: `currentVersion` und in `fields` jedes abweichende Feld mit `currentValue`, `targetValue`, `redacted`, `restore` und `reason` (`write-protected`, `not-mapped`, `invalid-value`), dazu die `warnings`. `POST /entities/{id}/restore` mit `{"targetVersion": 3, "reason": "…"}` stellt die Entität wieder her und braucht den Header `If-Match: "5"` mit der aktuellen Version: Ohne ihn lautet die Antwort 428, mit einer anderen Version 412 `stale-version` mit `currentVersion`. Die Zielversion muss mindestens 1 sein und vor der aktuellen Version liegen (400 mit `targetVersion`); eine spätere Version wird mit 404 beantwortet. Eine Wiederherstellung ohne etwas wiederherzustellen wird mit 422 `nothing-to-restore` beantwortet. Die Historie nennt die aktuelle Version in `currentVersion` und kennzeichnet eine wiederhergestellte Version mit `restoredFromVersion` und `reason`.

Eine teilweise Wiederherstellung sendet `"fields"` mit den Schlüsseln der Vorschaufelder, die wiederhergestellt werden sollen: `name`, `description`, `isLogical` oder die ID einer Eigenschaft. Eine leere Liste oder ein Schlüssel, der kein abweichendes Feld ist, wird mit 422 und `fields` beantwortet. Ein ausgewähltes Feld, das nicht wiederhergestellt werden kann, bleibt erhalten und steht in `notRestored`. Die Vorschau listet in `connections` die seit der Zielversion geänderten oder hinzugekommenen Verbindungen mit `entityId`, `name`, `otherEndpoint`, `direction` und `change`. Die Historie listet die Felder einer teilweisen Wiederherstellung in `restoredFields`, jedes mit `field`, `label` und `restricted`. Das `field` einer Warnung ist die ID der Eigenschaft.
