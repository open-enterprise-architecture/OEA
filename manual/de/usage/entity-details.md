---
title: Entitätsdetails
covers:
  screens: [SCR-012]
  stories: [, US-167, US-168]
---

# Entitätsdetails

Die Details einer Entität öffnen sich in einem großen Fenster über der Seite, auf der du bist: ihre Werte, ihre Verbindungen, die Diagramme, die sie zeigen, ihre Herkunft, ihre Dokumentation und ihre Historie. Du öffnest sie mit *Details anzeigen* auf dem Namen einer Entität oder im [Eigenschaftenbereich](./interface#select-and-open) des Hauptfensters, der neben der Seite den aktuellen Stand der gewählten Entität zeigt. Das Fenster liest nur (außer *Starten* im Reiter *Dokumentation*); Werte änderst du im Eigenschaftenbereich, siehe [Im Eigenschaftenbereich ändern](./interface#edit-in-panel), oder im Detailbereich eines Diagramms.

Du brauchst `entity:read` (zum Beispiel die Rolle `viewer`). Das Portal hat kein *Details anzeigen*.

## Die Details öffnen

Klicke mit der rechten Maustaste auf den Namen einer Entität, oder fokussiere ihn mit Tab und drücke Umschalt+F10 oder die Kontextmenütaste, und wähle *Details anzeigen*. Bei einem Element bietet das Menü auch *Herkunft anzeigen*, das die [Herkunftsseite](./data-lineage) mit der Entität als Start öffnet. Du findest die Namen an diesen Stellen:

- in den [Katalogen](./catalogs), auch die Namen verbundener Entitäten, und in den Dashboard-Tabellen;
- im [Navigationsbaum](./navigation) und im Browser des Explorers (auch im Menü *…* einer Komponente);
- auf der Zeichenfläche eines [Diagramms](./diagrams), an Formen und Kanten, und in seinem Detailbereich;
- in *Gelöschte Entitäten*, in der [Änderungshistorie](./change-history), in den Änderungen, der Ausgangslage und dem Vergleich einer [Lösung](./solutions);
- auf der Herkunftsseite, in den Dialogen *Vorhandene hinzufügen* und der Suche der Zuordnungen und im Verbindungsbereich einer Kante.

## Die Reiter

Über den Reitern zeigt eine importierte Entität das Abzeichen *Importiert – Paketname* (die Paketversion ist sein Tooltip). Im Reiter *Übersicht* zeigt eine Entität, die Instanz eines verbotenen Produkts ist, *Eingesetztes Produkt ist verboten – Migration erforderlich* mit den Namen dieser Produkte (die ersten 20, danach *+N*), ein SBB ohne implementiertes ABB zeigt *SBB ohne ABB-Bezug ist nur ein Eintrag im Produktkatalog*, und eine Referenzarchitektur ohne ABB und Muster zeigt *Referenzarchitektur ohne ABBs und Muster ist eine leere Vorlage*. Nichts davon blockiert eine Änderung; siehe [Governance-Hinweise](./continuum#governance) und [importierte Bausteine](./continuum#imported).

- **Übersicht:** der Typ, die Version, die Beschreibung und die Werte. Einen Wert, den du nicht lesen darfst, zeigt *Eingeschränkt*. *Unvollständig:* nennt die Pflichteigenschaften ohne Wert. Eine gelöschte Entität, die nur Inhaberinnen und Inhaber von `entity:restore` öffnen können, ist mit der Zeit als *Gelöscht* markiert. Eine Verbindung zeigt ihre Quelle und ihr Ziel.
- **Verbindungen:** eine Gruppe je Verbindungstyp und Richtung, zum Beispiel *Data Flow – ausgehend (3)*. Eine Gruppe lädt, wenn du sie öffnest, je 50 Einträge; *Mehr laden* holt die nächsten. Ein Eintrag nennt die Verbindung und die Entität an ihrem anderen Ende.
- **Diagramme:** die Diagramme, die die Entität zeigen, mit ihrem Viewpoint und der Zahl der Formen. Ein Klick schließt das Fenster und öffnet das Diagramm; hast du ungespeicherte Änderungen an einem Diagramm, wirst du vorher gefragt.
- **Herkunft:** die Herkunft der Entität in beide Richtungen mit der Standardtiefe, und *Auf der Herkunftsseite öffnen*. Eine Verbindung hat keine Herkunft.
- **Dokumentation:** die Dokumente der Entität mit ihrem Fortschritt und *Öffnen* sowie die dafür angebotenen Sammlungen mit *Starten*, wenn du `entity:write` hast; siehe [Entitäten dokumentieren](./entity-documentation). Der Reiter erscheint nur, wenn es ein Dokument oder eine angebotene Sammlung gibt, und nicht bei einer Verbindung, einer gelöschten oder vorgeschlagenen Entität oder im Stand einer Lösung. *Starten* ist die einzige Änderung, die dieses Fenster macht.
- **Verlauf:** ein Link zur Änderungshistorie.

Ein Name im Fenster, zum Beispiel das andere Ende einer Verbindung, öffnet seine Details im selben Fenster. *Zurück* führt zur Entität davor. Escape schließt das Fenster und setzt den Fokus wieder auf den Namen, von dem du ausgegangen bist.

## Live-Aktualisierung {#live}

Die geöffneten Details folgen den Änderungen anderer Personen. Ändert jemand die Entität, liest der geöffnete Reiter innerhalb von etwa 2 Sekunden neu, und die geänderten Felder, auch die Version, werden 3 Sekunden lang eingefärbt; du bleibst auf deinem Reiter. Der Reiter *Verbindungen* liest die geöffneten Gruppen neu, wenn sich eine Verbindung der Entität ändert. Der Reiter *Diagramme* zeigt ein Diagramm, das die Entität neu verwendet oder nicht mehr verwendet oder das umbenannt, gelöscht oder wiederhergestellt wird, aber keines, in dem jemand nur eine Form verschiebt oder in der Größe ändert. Der Reiter *Dokumentation* zeigt ein Dokument, das jemand beginnt, verwirft, neu zuordnet oder live nimmt, und den geänderten Fortschritt; der Text eines Dokuments ist nicht live. Nur der geöffnete Reiter liest; die anderen lesen, wenn du sie öffnest. Wird die Entität gelöscht, sagt der Reiter *Überblick* *Gelöscht*, und darfst du sie nicht mehr lesen, sagt das Fenster es. Die Details im Stand einer Lösung aktualisieren sich nicht live.

Die Avatare der anderen Personen, die dieselbe Entität geöffnet haben, erscheinen in der Kopfzeile des Fensters wie bei den [Katalogen](./catalogs#live); im Zustand einer Lösung zeigen sie, wer die Entität in dieser Lösung geöffnet hat. Die Details einer Entität, die nur als Vorschlag einer Lösung existiert, zeigen keine Avatare. Im Zustand einer Lösung folgen die Details jetzt den Änderungen an den Deltas der Lösung: Legt jemand ein Delta für die Entität an, ändert oder entfernt es, liest der geöffnete Tab innerhalb von etwa 2 Sekunden neu.

## Details im Stand einer Lösung {#solution-state}

Öffnest du *Details anzeigen* in der Ausgangslage, den Änderungen oder dem Vergleich einer [Lösung](./solutions), zeigt das Fenster die Entität **so, wie die Lösung sie sieht**: *Lösung: Name* und *Stand der Lösung* kennzeichnen es. Eine geänderte Entität zeigt den Namen, die Beschreibung und die Werte, die die Lösung ihr gibt; eine, die abgelöst wird, ist mit *Wird abgelöst* markiert, und eine Entität, die die Lösung vorschlägt (eine neue Entität), zeigt ihre vorgeschlagenen Werte und hat nur den Reiter *Übersicht*. Namen im Fenster öffnen sich in derselben Lösung. *Stand des Repositorys anzeigen* verlässt die Lösung.

Die Reiter *Diagramme*, *Herkunft* und *Verlauf* zeigen das Repository, mit einem Hinweis darauf: Diagramme und Herkunft enthalten die Änderungen einer Lösung nicht.

## Über die API

- `GET /entities/{id}/details` liefert die Werte, die Zahlen der Verbindungen je Typ und Richtung und die Zahl der Diagramme; `GET /entities/{id}/connections` und `GET /entities/{id}/diagram-usages` liefern die Listen in Seiten von 1 bis 200 Einträgen (standardmäßig 50). Eine gelöschte Entität antwortet mit `404`, außer du hast `entity:restore`.
- `GET /solutions/{id}/entity-details` liefert eine Entität, oder eine vorgeschlagene über `deltaId`, im Stand der Lösung; `GET /entities/{id}/connections` nimmt `solutionId` für die Namen und Lebenszyklen der anderen Enden in der Lösung.
- `GET /views/entities` sucht die aktiven Entitäten nach Namen (höchstens 255 Zeichen), ohne Verbindungen.

Die Felder stehen in der [API-Referenz](../api/).
