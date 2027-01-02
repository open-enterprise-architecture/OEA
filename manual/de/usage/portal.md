---
title: Portal
covers:
  screens: [SCR-050, SCR-051, SCR-052, SCR-053]
  stories: [US-060, US-061, US-065, US-071, US-072, US-098, US-127, US-128, US-167, US-168, US-175, US-176, US-181, US-187]
---

# Portal

Das Portal zeigt die geteilten Kataloge, die Diagramme und die Dashboards des Repositorys nur zum Lesen. Es ist für Leute gedacht, die die Architektur lesen, aber nicht daran arbeiten, zum Beispiel mit der Rolle `portal-reader`. Alle mit der Berechtigung `portal:read` können es öffnen; die Rollen `viewer`, `analyst` und `enterprise-architect` haben sie auch.

## Das Portal öffnen

- Mit nur `portal:read` (zum Beispiel der Rolle `portal-reader`) landest du nach der Anmeldung im Portal. Die Menüleiste zeigt *Portal* als einzigen Eintrag; auch die Startseite und die Kataloge führen ins Portal.
- Mit `entity:read` zeigt das Menü *Repository* *Portal* neben *Kataloge*.

Ist das Portal leer, ist das Repository vielleicht nicht [für das Portal freigegeben](../administration/web-portal); frag in der Administration nach.

Die Seite *Portal* hat drei Bereiche. *Geteilte Kataloge* listet die **geteilten Kataloge** nach Name, jeweils mit ihrem Entitätstyp; persönliche Kataloge erscheinen nie im Portal, auch deine eigenen nicht. *Diagramme* listet die **Diagramme** (siehe [Diagramme im Portal](#diagrams)). *Dashboards* listet die **Dashboards** (siehe [Dashboards im Portal](#dashboards)). Lässt sich eine Liste nicht laden, zeigt die Seite den Fehler in ihrem Bereich, und die anderen Bereiche bleiben benutzbar.

## Der Rahmen des Portals {#frame}

Das Portal steht im selben Rahmen wie der Rest der Anwendung (siehe [das Hauptfenster](./interface#the-main-window)): die Menüleiste oben, der Explorer links, die Seiten in den [Tabs](./interface#tabs) des Arbeitsbereichs und der Eigenschaftenbereich rechts.

- **Explorer:** Mit nur `portal:read` zeigt er den eigenen Explorer des Portals. Der Tab *Browser* listet die Kategorien *Kataloge*, *Diagramme* und *Dashboards* mit ihren Anzahlen; ein Katalog klappt zu seinen Entitäten auf, und Diagramme wie Entitäten laden jeweils 50 mit **Mehr laden**; deine eigenen persönlichen Dashboards tragen das Abzeichen *Persönlich*. Der Tab *Navigationsbaum* zeigt die Ordner des [Navigationsbaums](./navigation) mit den Katalogen, Diagrammen, Entitäten und Dashboards, die du sehen darfst: geteilte Dashboards und deine eigenen persönlichen, nie das persönliche Dashboard einer anderen Person. Ein Klick auf ein Diagramm oder ein Dashboard öffnet es und wählt es aus. Der Baum folgt den Änderungen anderer, ohne dass die Ordner zuklappen, die du offen hast. Eine Kategorie ohne Objekte ist ausgegraut. Der Explorer bietet keine Aktion, die Daten ändert.
- **Auswählen und öffnen:** Ein Klick auf eine Entität wählt sie aus, und der Eigenschaftenbereich zeigt sie; die Seite im Arbeitsbereich bleibt. Ein Doppelklick oder Enter auf dem fokussierten Namen öffnet ihre [Entitätsansicht](#entity-view) mit dem Tab *Übersicht* in einem neuen Tab neben der Seite. Ein Katalog, ein Diagramm und ein Dashboard öffnen sich mit einem Klick und werden ausgewählt. Dasselbe gilt für jeden Entitätsnamen im Portal: in einem Katalog, einem Dashboard, einer Verbindungsliste und in der Herkunft. Ein Rechtsklick öffnet im Portal kein Menü.
- **Eigenschaftenbereich:** Er zeigt die ausgewählte Entität mit Typ, Beschreibung und den Werten, die du lesen darfst, oder den ausgewählten Katalog, das ausgewählte Diagramm oder das ausgewählte Dashboard, nur lesend. Er hat kein Eingabefeld und keine Aktion ausser *Öffnen*. Ein Wert, den du nicht lesen darfst, ist markiert, wie in der Entitätsansicht. Eine ausgewählte Änderung einer Lösung ist im Portal nicht verfügbar.
- **Nicht gezeigt:** Das Meldungslog braucht `entity:read` und erscheint nicht. Mit `entity:read` behältst du auch auf den Portalseiten den Explorer und die Bereiche der Anwendung.

Was der Explorer auflistet, entscheidet der Server für deine Berechtigungen: nur Entitäten geteilter Kataloge, nie die eines persönlichen Katalogs oder einer Lösung. Eine Entität, die nur ein Diagramm zeigt, findest du im Diagramm. Ein Ordner erscheint nur, wenn du in ihm oder darunter etwas sehen darfst, mit dem Namen des Ordners und den Anzeigenamen seiner Einträge; ein Ordnername ist daher für jede Person sichtbar, die im Portal einen Eintrag in diesem Ordner sehen darf. Schreibe darum nichts Vertrauliches in einen Ordnernamen.

## Einen Katalog lesen

Wähle einen Katalog in der Liste. Er öffnet sich mit den Spalten, der Standardsortierung und dem Standard-Join-Modus, die seine Besitzerin oder sein Besitzer eingestellt hat.

- **Sortieren:** Wähle eine Spaltenüberschrift. Der erste Klick sortiert aufsteigend, der zweite absteigend, der dritte stellt die Standardreihenfolge wieder her.
- **Blättern:** Die Tabelle zeigt 50 Zeilen pro Seite; mit den Seitenzahlen unter der Tabelle wechselst du die Seite.
- **Exportieren:** *Als CSV exportieren* lädt den Katalog mit allen Zeilen in der gezeigten Sortierung herunter, höchstens 50.000; die Datei folgt den Regeln des [Exports im Client](./catalogs#export), und die Überschriften und Werte von Aufzählungen stehen in der Sprache der Oberfläche.
- **Zurück:** *Zurück zum Portal* führt zur Liste.

Sortierung und Seite stehen in der Adresse, du kannst eine sortierte Seite also als Lesezeichen speichern oder weitergeben. Das Portal bietet keine Aktion, die den Katalog ändert: keine Spalten, Joins, Filter, Ansichten und keinen Navigationsbaum. Ist ein Katalog nicht mehr geteilt oder gibt es ihn nicht, zeigt die Seite *Katalog nicht gefunden*.

Das Portal wendet wie jeder Katalog die [Sichtbarkeit von Eigenschaften](../administration/property-visibility) an: Eine Spalte zu einer Eigenschaft, die du nicht sehen darfst, bleibt leer, und eine Spalte zu einer verbindungsbasierten Eigenschaft zeigt den Wert nur in den Zeilen von Entitäten, die mit deinem Element verbunden sind. Mit einer [Override-Rolle](../administration/property-visibility#override-roles) siehst du alle Werte, und die Abfrage wird im Audit-Log festgehalten.

## Live-Aktualisierung {#live}

Die Seiten des Portals folgen den Änderungen anderer Personen ohne Neuladen, wie die entsprechenden Seiten der Anwendung: Ein geöffneter Katalog liest seine aktuelle Seite neu und färbt neue und geänderte Zeilen 3 Sekunden lang ein, ein geöffnetes Diagramm wird neu gezeichnet, wenn sich eine Entität oder Verbindung darin ändert, ein geöffnetes Dashboard aktualisiert seine Zahlen, und eine geöffnete Entitätsansicht aktualisiert ihre Felder, Verbindungen und Dokumente; der Reiter *Dokumentation* erscheint also, wenn jemand ein Dokument für die Entität beginnt. Ist die Verbindung für Live-Aktualisierungen länger als 10 Sekunden unterbrochen, zeigt die Seite *Live-Aktualisierungen sind unterbrochen*. Siehe [Kataloge](./catalogs#live), [Dashboards](./dashboards#live) und [Entitätsdetails](./entity-details#live).

Die Seiten einer Entität, eines geteilten Katalogs und eines geteilten Dashboards zeigen auch die Avatare der anderen Personen, die dasselbe Objekt geöffnet haben, in der Anwendung wie im Portal. Das Portal zeigt Namen; wer im Portal ist, sieht dieselben Namen wie in der Anwendung.

## Entitätsansicht {#entity-view}

In einem geteilten Katalog öffnen der Name einer Entität und der Name einer verknüpften Entität ihre **Entitätsansicht** mit einem Doppelklick oder Enter und wählen sie mit einem Klick aus (siehe [der Rahmen des Portals](#frame)); ebenso die Entitätsnamen in den Tabellen-Widgets eines Dashboards. *Zurück* führt dorthin zurück, woher du kamst, zum Beispiel zur Katalogseite mit ihrer Sortierung, oder ins Portal, wenn du die Adresse direkt geöffnet hast. Die Adresse ist `/portal/entities/{id}`.

Die Kopfzeile zeigt den Namen, den Entitätstyp, die Version und das Datum der letzten Änderung, bei einer importierten Entität das Abzeichen *Importiert – Paketname* (siehe [importierte Bausteine](./continuum#imported)). Bei einer Verbindung zeigt sie außerdem Quelle und Ziel als Namen, die sich wie die anderen auswählen und öffnen lassen. Die Ansicht hat die Reiter *Übersicht* und *Verbindungen*, *Dokumentation*, wenn die Entität eine Dokumentation hat, *Verlauf* und für ein Element *Herkunft*. Der gewählte Reiter steht in der Adresse:

- **Übersicht:** die Beschreibung und die Werte, die du lesen darfst. Ein Wert, den du nicht lesen darfst, wird gar nicht gezeigt; es gibt keine Markierung *Unvollständig*. Eine Entität, die ein verbotenes Produkt einsetzt, zeigt *Eingesetztes Produkt ist verboten – Migration erforderlich* mit Links auf die Entitätsansichten dieser Produkte; siehe [Governance-Hinweise](./continuum#governance).
- **Verbindungen:** eine Gruppe je Verbindungstyp und Richtung, zum Beispiel *Data Flow – ausgehend (3)*. Jede Gruppe zeigt die ersten 50 Verbindungen; **Mehr laden** fügt die nächsten hinzu. Der Name am anderen Ende wählt sich mit einem Klick aus und öffnet mit einem Doppelklick seine eigene Entitätsansicht.
- **Dokumentation:** die Dokumentation der Entität, siehe [Dokumentation im Portal](#documentation).
- **Verlauf:** wie sich die Entität geändert hat, siehe [Verlauf im Portal](#history).
- **Herkunft:** woher die Daten eines Elements kommen und wohin sie gehen, siehe [Herkunft im Portal](#lineage).

Die Ansicht zeigt nur den aktuellen Stand des Repositorys und bietet keine Aktion, die Daten ändert. Mit `entity:read` bietet die Kopfzeile zusätzlich **In der App öffnen**, was die Entitätsdetails des Arbeitsbereichs öffnet. Eine Entität, die gelöscht wurde oder nie existiert hat, zeigt *Diese Entität existiert (nicht mehr).* mit einem Link zurück ins Portal; das gilt auch für Personen, die gelöschte Entitäten wiederherstellen dürfen.

Es gelten dieselben Sichtbarkeitsregeln wie bei Katalogen: Ein Wert zu einer Eigenschaft, die du nicht sehen darfst, wird nicht gezeigt, und eine verbindungsbasierte Eigenschaft zeigt ihren Wert nur bei Entitäten, die mit deinem Element verbunden sind. Mit einer [Override-Rolle](../administration/property-visibility#override-roles) siehst du alle Werte, und das Lesen wird im Audit-Log festgehalten.

## Dokumentation im Portal {#documentation}

Der Reiter *Dokumentation* erscheint, wenn die Entität mindestens ein Dokument hat, zum Beispiel ihre Arc42-Dokumentation; eine Verbindung hat nie eines. Du liest die Dokumentation so, wie sie die Schreibenden im Arbeitsbereich sehen (siehe [Entitätsdokumentation](./entity-documentation)), aber ohne jede Aktion: Nichts lässt sich bearbeiten, verschieben, löschen oder wiederherstellen, kein Dokument lässt sich beginnen, und es gibt keine Versionsliste.

- **Dokumente:** hat die Entität mehrere Dokumente, wechselt je Dokument ein Knopf zwischen ihnen. Jedes zeigt links seine Kapitel als Baum und rechts das gewählte Kapitel.
- **Kapitel:** der Text wird mit Überschriften, Listen und Tabellen dargestellt. Mermaid- und PlantUML-Diagramme und die Vorschau eines Draw.io-Diagramms werden wie im Arbeitsbereich gezeichnet, ohne Editor und ohne *In Draw.io öffnen*; Entitätsnamen, die in den Beschriftungen eines Draw.io-Diagramms gewählt wurden, zeigen die aktuellen Namen. Hat die Administration keinen PlantUML-Server konfiguriert, zeigt ein PlantUML-Block seinen Quelltext mit dem Hinweis, dass das Rendern nicht konfiguriert ist.
- **OEA-Diagramme:** ein Diagramm des Repositorys, das ein Kapitel einbettet, wird schreibgeschützt in einem Rahmen gezeichnet. Du kannst es verschieben, zoomen und in den Rahmen einpassen; ein Klick wählt nichts aus und öffnet keine Details. Ein Diagramm, das gelöscht wurde, nicht existiert oder für dich nicht sichtbar ist, zeigt *Diagramm nicht verfügbar*. [Haftnotizen](./diagrams#notes) erscheinen, wenn die Administration sie [freigegeben hat](../administration/web-portal). **Diagramm öffnen** öffnet die [Seite des Diagramms](#diagrams) im Portal.
- **Verweise und Erwähnungen:** ein Verweis auf ein anderes Kapitel wählt dieses Kapitel aus. Die Erwähnung einer Entität zeigt ihren aktuellen Namen als Link auf die [Entitätsansicht](#entity-view) dieser Entität im Portal; die Erwähnung einer gelöschten Entität zeigt *[gelöscht]* ohne Link.
- **Adresse:** Reiter, Dokument und Kapitel stehen in der Adresse (`?tab=documentation&document=…&chapter=…`), du kannst ein Kapitel also als Lesezeichen speichern oder weitergeben. Hast du nur `portal:read` und öffnest die Adresse einer Dokumentationsseite des Arbeitsbereichs (`/entities/{id}/documentation/{collectionId}`), landest du auf diesem Reiter mit diesem Dokument.

Das Portal zeigt nur den aktuellen Stand des Repositorys. Dokumentation, die eine Lösung noch überarbeitet, wird nicht gezeigt, und das Portal nennt die Lösungen nicht, die ein Dokument überarbeiten. Die [Sichtbarkeit von Eigenschaften](../administration/property-visibility) gilt für die Werte an den Formen eines Diagramms: Ein Wert, den du nicht lesen darfst, wird nicht gezeichnet.

## Verlauf im Portal {#history}

Der Reiter *Verlauf* gibt es für jede Entität, auch für eine Verbindung. Er zeigt die Änderungshistorie wie der Arbeitsbereich (siehe [Änderungshistorie](./change-history)), aber nur lesend: die Versionen mit Zeit, Person und den geänderten Feldern, neueste zuerst, 50 je Seite mit **Mehr laden**.

- **Filter:** *Person* und die Tage *Von* und *Bis* grenzen die Liste ein. Ein Beginn nach dem Ende wird im Feld abgelehnt und nicht gesendet.
- **Details:** *Änderungen anzeigen* einer Version klappt ihre Änderungen mit altem und neuem Wert auf; *Vollständigen Stand vN anzeigen* listet alle Werte dieser Version.
- **Vergleichen:** mit *Vergleichen* wählst du zwei Versionen aus und siehst den Netto-Unterschied zwischen ihnen.
- **Wiederhergestellte Versionen:** eine Version, die eine frühere wiederhergestellt hat, zeigt *Wiederhergestellt aus vN* mit ihrer Begründung oder *Teilweise wiederhergestellt aus vN (Felder)* als Text.
- **Keine Wiederherstellung:** es gibt weder *Diese Version wiederherstellen* noch *Teilweise wiederherstellen*, und der Hinweis auf offene Probleme von Lösungen wird nicht gezeigt. Das Portal nennt keine Lösung.
- **Personen:** die Liste nennt die Personen, die die Entität geändert haben.

Ein Feld, das du nicht lesen darfst, steht als *Eingeschränkt* ohne Wert in der Liste oder fehlt, wenn die Rollen deines Kontos es ausblenden, wie im Arbeitsbereich. Ein Wert, der nur über eine [Override-Rolle](../administration/property-visibility#override-roles) gelesen wird, wird im Audit-Log festgehalten. Reiter, Filter und die aufgeklappte Version stehen in der Adresse (`?tab=history&actor=…&from=JJJJ-MM-TT&to=JJJJ-MM-TT&version=…`); ein ungültiger Wert wird ignoriert. Mit nur `portal:read` führt die Adresse der Verlaufsseite des Arbeitsbereichs (`/entities/{id}/history`) auf diesen Reiter, ohne ihren Zeitraumfilter.

## Herkunft im Portal {#lineage}

Der Reiter *Herkunft* gibt es für ein Element, nicht für eine Verbindung. Er zeichnet die Datenherkunft ab der Entität als Graph (siehe [Datenherkunft](./data-lineage)): die Systeme und Aufgaben, die über die Datenflüsse erreicht werden, die Flüsse benannt nach den Datenobjekten, die sie tragen, mit markierten Ursprüngen, Senken und Zyklen.

- **Richtung:** *Abwärts*, *Aufwärts*, *Beide* (Standard) oder *Auswirkung*.
- **Tiefe:** eine ganze Zahl von 1 bis 100 (Standard 50); ein anderer Wert wird im Feld abgelehnt und nicht gesendet.
- **Graph:** du kannst den Graphen verschieben, zoomen und mit *Ansicht einpassen* in den Rahmen einpassen. Ein Knoten ist kein Knopf: sein Name wählt die Entität mit einem Klick aus und öffnet ihre Entitätsansicht mit einem Doppelklick, ebenso der Name an einem Fluss. Hat die Herkunft mehr als 500 Knoten, steht der Rest in einer Tabelle darunter.
- **Hinweise:** *Keine Herkunft für diese Entität*, wenn dort kein Datenfluss beginnt oder endet, *Die Datenherkunft ist nicht konfiguriert*, solange die Administration das Lineage-Modell nicht gesetzt hat, und ein Hinweis, wenn die Herkunft bei 5.000 Knoten oder 10.000 Kanten abgeschnitten wird oder einen Zyklus enthält.
- **Nicht angeboten:** es gibt keine Startsuche, keinen Typfilter, keine Datenobjekt-Auswahl, kein *Details anzeigen* und kein *Herkunft ab hier anzeigen*.

Richtung und Tiefe stehen in der Adresse (`?tab=lineage&direction=…&depth=…`). Mit nur `portal:read` führt die Herkunftsseite des Arbeitsbereichs mit einem Start (`/lineage?start={id}`) auf diesen Reiter mit ihrer Richtung und Tiefe. Der „Transformation type“ einer Datenausgabe-Zuordnung folgt der Sichtbarkeit von Eigenschaften; ein Wert, der über eine Override-Rolle gelesen wird, wird im Audit-Log festgehalten.

## Diagramme {#diagrams}

Der Bereich *Diagramme* listet die Diagramme des Repositorys nach Name, jeweils mit Beschreibung und Sichtweise, immer 50 mit **Mehr laden**. Ohne Diagramme steht im Bereich *Noch keine Diagramme.*

Wähle ein Diagramm, um seine schreibgeschützte Ansicht zu öffnen:

- **Umsehen:** Ziehe die leere Zeichenfläche, um sie zu verschieben, und nutze die Knöpfe, um zu zoomen und das Diagramm einzupassen. Nichts lässt sich verschieben, ändern oder entfernen.
- **Auswählen:** Ein Klick auf eine Form oder eine Verbindung zeigt sie im Eigenschaftenbereich, zum Beispiel den *Transformation type* einer Datenausgabe. Ein Klick auf die leere Zeichenfläche zeigt das Diagramm selbst.
- **Öffnen:** Ein Doppelklick oder Enter auf der fokussierten Form oder Verbindung öffnet ihre [Entitätsansicht](#entity-view) in einem neuen Tab.
- **Personen und Rollen:** Lanes und Aufgaben zeigen ihre Organisationseinheit, ihre Rollen und die verantwortliche Person wie in der Anwendung; der volle Name erscheint als Tooltip.
- **Weitere Verbindungen:** Ein Kreis mit einer Zahl auf einer Verbindung sagt, dass sie selbst weitere Verbindungen hat. Ein Doppelklick auf den Kreis oder Enter listet sie neben dem Diagramm; die Typen wählst du mit den Knöpfen über der Liste.
- **Notizen:** Haftnotizen erscheinen nur, wenn die Administration sie [freigegeben hat](../administration/web-portal). Kommentare erscheinen nie im Portal.

Gibt es das Diagramm nicht, wurde es gelöscht oder ist das Repository nicht freigegeben, sagt die Seite *Diagramm nicht gefunden*.

Hast du nur `portal:read` und öffnest die Adresse eines Diagramms des Arbeitsbereichs (`/diagrams` oder `/diagrams/{id}`), wirst du ins Portal geleitet, oder zu demselben Diagramm im Portal.

## Dashboards

Der Bereich *Dashboards* listet nach Name die **geteilten Dashboards** und deine **eigenen persönlichen Dashboards**, jeweils mit der Anzahl ihrer Widgets; persönliche tragen das Kennzeichen *Persönlich*. Ein persönliches Dashboard einer anderen Person erscheint nie, auch nicht für Administratorinnen und Administratoren; sie lesen es im Arbeitsbereich (siehe [Dashboards](./dashboards)). Ohne Dashboards steht im Bereich *Noch keine Dashboards.*

Wähle ein Dashboard, um seine schreibgeschützte Ansicht zu öffnen:

- Die Widgets liegen dort, wo ihre Besitzerin oder ihr Besitzer sie im 12-Spalten-Raster platziert hat. Es gibt kein *Bearbeiten*, *Widget hinzufügen* oder *Löschen* und keinen Anfasser zum Verschieben oder Ändern der Größe; das Portal ändert nichts.
- Die Widgets zeigen dieselben Daten wie im Arbeitsbereich, berechnet mit deinen Berechtigungen und der [Sichtbarkeit von Eigenschaften](../administration/property-visibility): Ein KPI über eine Eigenschaft, die du nicht für alle Entitäten lesen darfst, sagt das, statt einen Wert zu zeigen, und ein Widget, das sich nicht berechnen lässt (zum Beispiel weil sein Katalog fehlt), zeigt seine Meldung, während die anderen normal erscheinen.
- Ein Tabellen-Widget blättert mit *Seite x von y*. Die Entitätsnamen in seiner Namensspalte wählen sich mit einem Klick aus und öffnen mit einem Doppelklick die [Entitätsansicht](#entity-view).
- Die Seite zeigt den Zeitpunkt der Daten (*Daten vom …*). **Aktualisieren** liest die Daten neu; die Seite aktualisiert sich nicht von selbst.
- *Zurück zum Portal* führt zur Liste. Gibt es das Dashboard nicht oder ist es für dich nicht sichtbar, sagt die Seite *Dashboard nicht gefunden*.

Hast du nur `portal:read` und öffnest die Adresse eines Dashboards des Arbeitsbereichs (`/dashboards` oder `/dashboards/{id}`), wirst du ins Portal geleitet, oder zu demselben Dashboard im Portal.

## Über die API

- `GET /portal/catalogs` listet die geteilten Kataloge nach Name.
- `GET /portal/catalogs/{id}/query` liefert eine Seite eines geteilten Katalogs mit `page`, `pageSize` (höchstens 200) und `sort` (`{column}:{asc|desc}`), dasselbe Ergebnis wie `GET /catalogs/{id}/query` ohne Filter, abweichende Join-Modi oder Ansichten.
- Die nächste Seite lässt sich mit `cursor` (dem `nextCursor` der vorherigen Seite) und `page` + 1 lesen, und eine Abfrage über der Zeitgrenze antwortet mit 503 `query-timeout`, wie bei der Katalogabfrage (siehe [Kataloge](./catalogs#browse)). Ein Cursor der Katalogabfrage gilt im Portal nicht. Spalten zu Eigenschaften, die du nicht sehen darfst, sind leer, wie bei der Katalogabfrage.

Beide brauchen `portal:read`. Ein persönlicher Katalog antwortet mit 404, ein ungültiger Parameter mit 400 und dem Parameter in `invalidFields`.

- `GET /portal/tree` liefert den Navigationsbaum, wie ihn das Portal zeigt: `root` ist der Wurzelordner mit seinen `folders` und den `items` jedes Ordners (`type` `catalog`, `entity`, `diagram` oder `dashboard`, mit `catalogId`, `entityId`, `diagramId` oder `dashboardId` und dem `name`, dem Anzeigenamen, falls es einen gibt), oder `null`, wenn du nichts sehen darfst. Es erscheinen nur geteilte Kataloge, Entitäten, die ein geteilter Katalog listet, nicht gelöschte Diagramme sowie geteilte Dashboards und die eigenen persönlichen der aufrufenden Person (das persönliche Dashboard einer anderen Person nie, auch nicht für die Administration); ein Ordner ohne sichtbaren Inhalt fehlt. Die Antwort hat kein `sortOrder`, keine `version` und keine Anzahlen.
- `GET /portal/catalogs/{id}/entities` liefert eine Seite der Entitäten eines geteilten Katalogs (`id` und `name`, nach Name ohne Beachtung der Gross-/Kleinschreibung, dann nach ID sortiert) mit `page` (ab 0) und `pageSize` (1 bis 200, Standard 50). Ein persönlicher oder unbekannter Katalog antwortet 404, eine ID, die keine UUID ist, oder eine ungültige Seite 400.

Beide brauchen `portal:read` und schreiben kein Audit-Ereignis.

Die Dashboards des Portals brauchen nur `portal:read`:

- `GET /portal/dashboards` listet die geteilten Dashboards und deine eigenen persönlichen nach Name, jeweils mit `canEdit: false`.
- `GET /portal/dashboards/{id}` liefert die Konfiguration (Widgets, Titel, Einstellungen und Rasterpositionen), `GET /portal/dashboards/{id}/data` die Daten aller Widgets und `GET /portal/dashboards/{id}/widgets/{widgetId}/data?page=` eine weitere Seite eines Tabellen-Widgets (ab 0; eine negative Seite antwortet mit 400). Die Antworten haben die Form der Lesezugriffe des Arbeitsbereichs (siehe [Dashboards](./dashboards#api)), die Konfiguration immer mit `canEdit: false` und ohne `ETag`. Überschreitet die Katalogabfrage eines Tabellen-Widgets ihre Zeitgrenze, antwortet die Abfrage mit 503 `query-timeout`.
- Das persönliche Dashboard einer anderen Person und ein unbekanntes Dashboard oder Widget antworten mit 404, auch für Administratorinnen und Administratoren. Servicekonten antworten mit 403.

Die Entitätsansicht liest diese Operationen, alle nur mit `portal:read`:

- `GET /portal/entities/{id}` liefert die Entität im aktuellen Stand: Name, Typ, Version, `changedAt` (den Zeitpunkt der aktuellen Version), Beschreibung, die Werte, die du lesen darfst (andere sind als `redacted` ohne Wert markiert), und die Anzahl der Verbindungen je Verbindungstyp und Richtung. Eine unbekannte oder gelöschte Entität antwortet mit 404, auch für Inhaberinnen und Inhaber von `entity:restore`; eine ID unter 1 antwortet mit 400.
- `GET /portal/entities/{id}/connections` liefert eine Seite der Verbindungen eines Verbindungstyps (`metatypeId`) und einer Richtung (`direction`: `outgoing` oder `incoming`), beide Pflicht, mit `page`, `pageSize` (1 bis 200, Standard 50) und `cursor`, wie `GET /entities/{id}/connections`. Ein Typ, der kein Verbindungstyp ist, antwortet mit 422, ein fehlender Parameter oder eine ungültige Seite mit 400.
- `GET /portal/entities/{id}/documentation` listet die Dokumente der Entität (`locale` ist `de`, `en`, `fr` oder `it`, sonst 400); `offered` ist immer leer. `GET /portal/entities/{id}/documentation/{collectionId}` liefert das Dokument mit seinen Kapiteln als flache Liste, `availableTemplates` und `revisedIn` immer leer, und `GET /portal/entities/{id}/documentation/{collectionId}/chapters/{chapterId}` ein Kapitel mit seinem Markdown. Keine Antwort hat einen `ETag`; eine unbekannte oder gelöschte Entität, ein unbekanntes Dokument und ein Kapitel eines anderen Dokuments antworten mit 404.
- `POST /portal/entity-names` löst die Namen erwähnter Entitäten im Repository auf (1 bis 200 Entitäts- und Delta-IDs zusammen, eine Entitäts-ID von 1 bis 2147483647, sonst 400), wie `POST /views/entities/names` ohne `solutionId`. Beantwortet werden nur aktive Entitäten und Deltas, die live gegangen sind.
- `GET /portal/diagrams` listet die Diagramme nach Name mit `id`, `name`, `description` und `viewpointName`, seitenweise (`page` ab 0, `pageSize` 1 bis 200, Standard 50; ein anderer Wert antwortet mit 400).
- `GET /portal/diagrams/{id}` liefert die Ansicht eines Diagramms des Repositorys, wie `GET /views/diagrams/{id}` mit deiner Sichtbarkeit von Eigenschaften (das `collection` der Form ist `false` für einen Wert, den du nicht lesen darfst) und ohne `ETag`; ein unbekanntes oder gelöschtes Diagramm antwortet mit 404, eine ID, die keine UUID ist, mit 400.
- `GET /rendering/capabilities` und `POST /rendering/plantuml` akzeptieren `portal:read` ebenso wie `entity:read`; ihre Grenzen (ein PlantUML-Quelltext von 1 bis 100.000 Zeichen) und die Kontrollen für ausgehende Anfragen sind dieselben.
- `GET /portal/entities/{id}/history` liefert die Versionen wie `GET /entities/{id}/history`, mit denselben Filtern (`from`, `to`, `actorId`), derselben Seitenaufteilung (`pageSize` 1 bis 200) und demselben Cursor, und mit immer leerem `openIssues`. `GET /portal/entities/{id}/versions/{version}` liefert den vollständigen Stand einer Version und `GET /portal/entities/{id}/diff?from=&to=` den Netto-Unterschied zweier Versionen (`from` ab 1 und vor `to`, sonst 400 mit `from`; eine Version, die es nicht gibt, antwortet mit 404). Ein Wert, den du nur über eine Override-Rolle lesen kannst, wird als `property-override-access` mit dem Kanal `portal-history` festgehalten.
- `GET /portal/entities/{id}/lineage` liefert die Herkunft ab einem Element mit `direction` (`upstream`, `downstream`, standardmäßig `both` oder `impact`) und `maxDepth` (1 bis 100, Standard 50), höchstens 5.000 Knoten und 10.000 Kanten. Eine Verbindung antwortet mit 422 und `id`, ein unvollständiges Lineage-Modell mit 422 und `lineageModel`, eine ungültige Richtung oder Tiefe mit 400. Ein über eine Override-Rolle gelesener Wert wird mit dem Kanal `portal-lineage` festgehalten.
- Alle antworten mit 404 für eine unbekannte oder gelöschte Entität, auch für Inhaberinnen und Inhaber von `entity:restore`, mit 400 für eine Entitäts-ID unter 1 und mit 403 ohne `portal:read`; `entity:read` allein öffnet sie nicht.
