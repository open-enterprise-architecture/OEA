---
title: Hauptfenster, Startseite und Tastenkürzel
covers:
  screens: [SCR-001, SCR-010, SCR-055]
  stories: [US-170]
---

# Hauptfenster, Startseite und Tastenkürzel

Diese Seite beschreibt, was auf jeder Seite gleich ist: das Hauptfenster mit Menüleiste, Explorer, Arbeitsbereich und Eigenschaftenbereich, die Startseite sowie die Tasten und Mausaktionen, die über mehrere Bildschirme hinweg gelten. Die Seiten der einzelnen Bildschirme beschreiben alles Weitere.

## Das Hauptfenster {#the-main-window}

Nach der Anmeldung stehen alle Seiten der Anwendung im selben Rahmen: die **Menüleiste** oben, der **Explorer** links, die Seite, an der du arbeitest, im **Arbeitsbereich** in der Mitte und der **Eigenschaftenbereich** rechts. Jeder Bereich scrollt für sich, die Menüleiste bleibt also, wo sie ist.

- **Explorer:** der [Browser und der Navigationsbaum](./navigation#der-explorer).
- **Arbeitsbereich:** die Seite des gewählten Menüeintrags, zum Beispiel ein Katalog, ein Diagramm oder die Änderungshistorie einer Entität. Die Seiten richten sich nach der Breite des Arbeitsbereichs und bleiben lesbar, wenn du einen Bereich öffnest oder verbreiterst.
- **Eigenschaftenbereich:** die Eigenschaften dessen, was du zuletzt angeklickt hast, siehe [Auswählen und öffnen](#select-and-open).

Auf der Anmeldeseite, der Einrichtungsseite und den Seiten zum Ändern des Passworts und zum Einrichten des zweiten Faktors fehlt der Rahmen. Das [Portal](./portal) zeigt den Explorer, aber keinen Eigenschaftenbereich.

### Auswählen und öffnen {#select-and-open}

Ein Klick auf einen Namen wählt ihn aus, ein Doppelklick öffnet ihn. Der Eigenschaftenbereich folgt deinem letzten Klick. Allein zu navigieren, zum Beispiel mit einem Menü oder der Zurück-Schaltfläche des Browsers, behält die Auswahl.

| Du | Eine Entität (in einem Katalog, im Explorer, in der Datenherkunft, in einem Diagramm) | Ein Katalog, ein Diagramm oder ein Dashboard in einer Liste oder im Explorer |
|---|---|---|
| klickst, oder Tab und Leertaste | wählt sie aus: Der Bereich zeigt ihren **aktuellen Stand** oder, falls du sie in einer Lösung gewählt hast, ihren Stand in der Lösung; der Arbeitsbereich bleibt | öffnet und wählt es aus |
| doppelklickst, oder Tab und Enter | öffnet ihre [Änderungshistorie](./change-history) im Arbeitsbereich, mit *Zurück* zur Seite, von der du kamst | |

Der Bereich zeigt Name, Typ, Version, Beschreibung und Werte der Entität, *Eingeschränkt* für einen Wert, den du nicht lesen darfst, und die fehlenden Pflichtwerte. *Historie* öffnet die Änderungshistorie, *Details anzeigen* das Fenster [Entitätsdetails](./entity-details). Bei einem Diagramm, Katalog oder Dashboard zeigt er Name, Beschreibung, Viewpoint oder Geltungsbereich, Ersteller oder Eigentümer und letzte Änderung sowie *Öffnen*. Vor deinem ersten Klick steht dort *Nichts ausgewählt*. Ein Klick auf eine Form oder Verbindung in einem [Diagramm](./diagrams#the-canvas) zeigt hier ihr Detailfenster anstelle der Eigenschaften.

Ein Rechtsklick auf den Namen einer Entität wählt nicht aus; er öffnet das Kontextmenü, siehe [Kontextmenüs](#kontextmenüs). Auch ein Klick auf eine Schaltfläche innerhalb eines Namens wählt nicht aus.

### Einklappen, Größe ändern und schmale Fenster {#panels}

- **Einklappen:** Die Schaltfläche oben in einem Bereich klappt ihn zu einem Streifen von 40 px ein; die Schaltfläche auf dem Streifen klappt ihn wieder aus. Der Fokus wechselt zur anderen Schaltfläche.
- **Größe ändern:** Ziehe den Rand zwischen einem Bereich und dem Arbeitsbereich, oder fokussiere den Rand mit Tab und nutze die Pfeiltasten (16 px je Taste, zum Arbeitsbereich hin wird der Bereich breiter), *Pos1* (am schmalsten), *Ende* (am breitesten) und einen Doppelklick (Standardbreite). Der Explorer ist zunächst 288 px breit, zwischen 200 und 480 px; der Eigenschaftenbereich 320 px, zwischen 260 und 560 px. Der Arbeitsbereich behält mindestens 480 px. OEA merkt sich Breiten und eingeklappte Bereiche in diesem Browser.
- **Schmales Fenster:** Unter 1.024 px liegen die Bereiche über dem Arbeitsbereich. Die Menü-Schaltflächen links (*Navigation öffnen*) und rechts in der Menüleiste öffnen sie, Escape oder ein Klick daneben schließt sie, und das Wählen eines Eintrags schließt den Explorer. Ein Klick, der nur auswählt, lässt ihn offen.

## Die Menüleiste {#the-header}

Die Menüleiste läuft oben über jede Seite. Ihre Links stehen in fünf Menüs; ein Menü zeigt nur die Links, die du nutzen darfst, und ein Menü ohne Link erscheint nicht. Unter 1.024 px enthält ein einziges Menü *Menü* alle Links unter den Namen der Gruppen.

| Menü | Eintrag | Öffnet | Sichtbar mit |
|---|---|---|---|
| *OEA* | | die Startseite | allen |
| *Repository* | *Kataloge* | die [Kataloge](./catalogs) | `entity:read` |
| | *Dashboards* | die [Dashboards](./dashboards) | `entity:read` |
| | *Diagramme* | die [Diagramme](./diagrams) | `entity:read` |
| | *Gelöschte Entitäten* | die [gelöschten Entitäten](./deleted-entities) | `entity:restore` |
| | *Portal* | das [Portal](./portal) | `portal:read` |
| *Lösungen* | *Lösungen* | die [Lösungen](./solutions) | `entity:read` |
| | *Plateaus* | die [Plateaus](./plateaus) | `plateau:write`, `plateau:go-live` oder `solution:write` |
| *Analyse* | *Datenherkunft* | die [Datenherkunft](./data-lineage) | `entity:read` |
| | *Enterprise Continuum* | das [Enterprise Continuum](./continuum), die Bibliothek der Bausteine | `entity:read` |
| *Metamodell* | *Metamodell* | das [Metamodell](../administration/metamodel-editing) | `entity:read` oder `metamodel:write` |
| | *Sichtbarkeit von Eigenschaften* | die [Sichtbarkeit von Eigenschaften](../administration/property-visibility) | `visibility:configure` |
| | *Override-Rollen* | die [Override-Rollen](../administration/property-visibility#override-roles) | `visibility:configure` |
| *Administration* | *Berechtigungsrollen* | [Rollen und Berechtigungen](../administration/roles-and-permissions) | `role:assign` |
| | *Genehmigungsanfragen* | die [Genehmigungsanfragen](../administration/four-eyes-approval) | `role:assign` |
| | *Service-Accounts* | die [Service-Accounts](../administration/service-accounts) | `service-account:manage` |
| | *Systemeinstellungen* | die [Systemeinstellungen](../administration/diagram-rendering) | `settings:manage` |

Rechts in der Menüleiste stehen die Glocke mit den ungelesenen [Benachrichtigungen](../administration/four-eyes-approval#notifications), dein Name, der dein [Profil](./login#your-profile) öffnet, und *Abmelden*, das deine Sitzung beendet und die Anmeldeseite öffnet; ohne Sitzung steht dort *Anmelden*. Öffne ein Menü mit Enter, Leertaste oder Pfeil nach unten und bewege dich mit den Pfeiltasten durch das Menü; die Seite, auf der du bist, ist als aktuell markiert.

Die Menüleiste hat **keine globale Suche, kein Sprachmenü und keinen Schalter für das Farbschema**. Du findest Dinge über die Listen, der [Explorer](./navigation) und die Suchfelder der einzelnen Seiten. Die Sprache der Benutzeroberfläche änderst du in deinem [Profil](./login#your-profile).

## Die Startseite

Die Startseite (die Adresse `/`, erreichbar mit *OEA* in der Menüleiste) zeigt:

- einen kurzen Text zum Release;
- den Hinweis *Einrichtung erforderlich* mit der Schaltfläche *Instanz einrichten*, solange die Instanz noch kein Systemadmin-Konto hat; die Schaltfläche öffnet die Einrichtungsseite (siehe [Erster Administrator](../setup/first-administrator));
- die Karte *Startkonfiguration importieren* für eine Person mit `metamodel:write`, solange die Instanz keinen eigenen Entitätstyp hat (siehe [Metamodell-Pakete](../administration/metamodel-packages#starterkonfiguration-importieren));
- den Zustand des *Backends*: *UP*, wenn das Backend antwortet, *DOWN*, wenn nicht.

## Tastatur und Maus {#keyboard-and-mouse}

Jede Aktion, die du mit der Maus ausführst, geht auch mit der Tastatur. Bewege dich mit Tab und Umschalt+Tab, drücke Enter oder die Leertaste auf einer Schaltfläche und nutze die folgenden Tasten, wo die Bildschirme sie anbieten.

### Kontextmenüs

| Aktion | Tasten und Maus |
|---|---|
| Kontextmenü eines Entitätsnamens öffnen (*Details anzeigen*, *Herkunft anzeigen*) | Rechtsklick, oder mit Tab zum Namen und Umschalt+F10 oder die Kontextmenütaste. Siehe [Entitätsdetails](./entity-details#die-details-offnen) |
| Menü einer gewählten Form oder Kante im Diagramm öffnen | Rechtsklick, oder Umschalt+F10 oder die Kontextmenütaste. Siehe [Diagramme](./diagrams#connections) |
| Menü eines Kastens im Herkunftsgraphen öffnen | Rechtsklick, Umschalt+F10 oder die Kontextmenütaste. Siehe [Datenherkunft](./data-lineage#page) |
| Menü eines Ordners oder Eintrags im Explorer öffnen | die Schaltfläche *…* daneben, siehe [Navigationsbaum](./navigation#ordner) |

### Tasten

| Wo | Taste | Wirkung |
|---|---|---|
| Diagramm-Zeichenfläche, Form gewählt | Pfeiltasten; mit Umschalt | verschieben die Form um 1 pt; um 10 pt. Siehe [Diagramme](./diagrams#the-canvas) |
| Diagramm-Zeichenfläche, Form oder Kante gewählt | Entf | *Aus Diagramm entfernen* |
| Diagramm-Zeichenfläche, Form oder Kante gewählt, mit `entity:delete` | Strg+Entf | *Aus Repository löschen* |
| Diagramm-Zeichenfläche | Escape | schließt das Kontextmenü; das Detailfeld im Eigenschaftenbereich bleibt |
| Diagramm-Zeichenfläche, Name einer neuen Form | Enter; Escape | bestätigt den Namen; verwirft die Form |
| Diagramm-Zeichenfläche, Kante oder der Kreis der n-Verbindungen | Enter oder Leertaste | wählt die Kante; öffnet das Feld der n-Verbindungen |
| Detailfeld und Verbindungsfeld eines Diagramms | Escape | im Eigenschaftenbereich: bringt den Fokus zurück zur Zeichenfläche; neben der Zeichenfläche eines eingebetteten Diagramms: schließt das Feld |
| Name einer Entität | Leertaste; Enter | wählt sie aus, siehe [Auswählen und öffnen](#select-and-open); öffnet ihre Änderungshistorie |
| Rand zwischen einem Bereich und dem Arbeitsbereich | Pfeiltasten; Pos1, Ende | ändern die Breite um 16 px; auf die schmalste oder breiteste Breite. Siehe [Einklappen, Größe ändern und schmale Fenster](#panels) |
| Bereich über dem Arbeitsbereich (schmales Fenster) | Escape | schließt den Bereich; der Fokus kehrt zu seiner Schaltfläche zurück |
| Herkunftsgraph | Enter oder Leertaste | wählt den fokussierten Kasten |
| Fenster *Entitätsdetails* | Escape | schließt das Fenster; der Fokus kehrt zum Namen zurück |
| Dashboard im Bearbeitungsmodus, Griff eines Widgets | Pfeiltasten; mit Umschalt | verschieben das Widget um eine Zelle; ändern seine Größe um eine Zelle. Siehe [Dashboards](./dashboards#die-widgets-anordnen) |
| Kapitelbaum eines Dokuments | Hoch und Runter | wählen das Kapitel darüber oder darunter |
| Kapitelbaum eines Dokuments | Alt+Hoch, Alt+Runter | verschieben das Kapitel unter seinen Geschwistern |
| Kapitelbaum eines Dokuments | Alt+Links, Alt+Rechts | verschieben das Kapitel eine Ebene höher oder in das Geschwister darüber. Siehe [Entitäten dokumentieren](./entity-documentation#kapitel-und-verschachtelung) |
| Dialog einer Dokumentensammlung, Kapitelzeile | Alt+Hoch, Alt+Runter | verschieben das Kapitel. Siehe [Metamodell bearbeiten](../administration/metamodel-editing#document-collections) |
| Dialog einer Eigenschaft, Feld für einen neuen Wert einer Auswahlliste | Enter | fügt den Wert hinzu |
| Link im Editor eines Dokuments | Enter im Adressfeld | übernimmt den Link |
| Zeilen mit *Historie* in einem Katalog | Strg, Umschalt oder Alt beim Klick, oder die mittlere Maustaste | öffnet die Historie so, wie dein Browser einen Link öffnet, zum Beispiel in einem neuen Tab |

### Ziehen und Doppelklick

| Wo | Aktion |
|---|---|
| Diagramm-Zeichenfläche | Hintergrund ziehen zum Verschieben der Ansicht; das Mausrad zoomt; eine Form ziehen verschiebt sie, die Griffe einer gewählten Form ändern ihre Größe; von einem Griff am Rand einer Form auf eine andere Form ziehen zeichnet eine Verbindung; einen Entitätstyp der Palette auf die Zeichenfläche ziehen. Siehe [Diagramme](./diagrams#the-canvas) |
| Name einer Entität | ein Doppelklick öffnet ihre [Änderungshistorie](./change-history), ein Klick wählt sie aus. Siehe [Auswählen und öffnen](#select-and-open) |
| Rand zwischen einem Bereich und dem Arbeitsbereich | ziehen ändert die Breite, Doppelklick setzt die Standardbreite |
| Diagramm-Zeichenfläche | Doppelklick auf eine Kante fügt einen Knickpunkt hinzu, Doppelklick auf einen Knickpunkt entfernt ihn, Doppelklick auf den Kreis der n-Verbindungen öffnet sein Feld. Siehe [Diagramme](./diagrams#connections) |
| Navigationsbaum | einen Ordner oder Eintrag an eine andere Stelle ziehen. Siehe [Navigationsbaum](./navigation#reorganize-the-tree) |
| Browser, *Ist-Zustand > Komponenten* | eine Komponente auf eine andere ziehen oder auf *Komponenten*. Siehe [Navigationsbaum](./navigation#arrange-components) |
| Dashboard im Bearbeitungsmodus | den Griff eines Widgets ziehen verschiebt es, die Ecke unten rechts ändert die Größe. Siehe [Dashboards](./dashboards#die-widgets-anordnen) |
| Kapitelbaum eines Dokuments | ein Kapitel auf ein anderes ziehen (hinein, darüber oder darunter). Siehe [Entitäten dokumentieren](./entity-documentation#kapitel-und-verschachtelung) |
| Dialog *Spalten konfigurieren* und Dialog einer Dokumentensammlung | eine Zeile ziehen ändert die Reihenfolge; die Pfeil-Schaltflächen der Zeile tun dasselbe. Siehe [Kataloge](./catalogs#configure-columns) |
