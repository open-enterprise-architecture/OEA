---
title: Kopfzeile, Startseite und Tastenkürzel
covers:
  screens: [SCR-001, SCR-055]
  stories: []
---

# Kopfzeile, Startseite und Tastenkürzel

Diese Seite beschreibt, was auf jeder Seite gleich ist: die Kopfzeile, die Startseite sowie die Tasten und Mausaktionen, die über mehrere Bildschirme hinweg gelten. Die Seiten der einzelnen Bildschirme beschreiben alles Weitere.

## Die Kopfzeile

Die Kopfzeile läuft oben über jede Seite. Welche Einträge sie zeigt, hängt von deinen Berechtigungen ab; einen Eintrag, den du nicht nutzen darfst, siehst du nicht.

| Eintrag | Öffnet | Sichtbar mit |
|---|---|---|
| *OEA* | die Startseite | allen |
| Menü-Schaltfläche (schmale Bildschirme) | die Seitenleiste, siehe [Navigationsbaum](./navigation#die-seitenleiste); ihre Beschriftung ist *Navigation öffnen* | `entity:read` |
| *Portal* | das [Portal](./portal) | `portal:read` |
| *Kataloge* | die [Kataloge](./catalogs) | `entity:read` |
| *Dashboards* | die [Dashboards](./dashboards) | `entity:read` |
| *Diagramme* | die [Diagramme](./diagrams) | `entity:read` |
| *Datenherkunft* | die [Datenherkunft](./data-lineage) | `entity:read` |
| *Enterprise Continuum* | das [Enterprise Continuum](./continuum), die Bibliothek der Bausteine | `entity:read` |
| *Gelöschte Entitäten* | die [gelöschten Entitäten](./deleted-entities) | `entity:restore` |
| *Lösungen* | die [Lösungen](./solutions) | `entity:read` |
| *Plateaus* | die [Plateaus](./plateaus) | `plateau:write`, `plateau:go-live` oder `solution:write` |
| *Metamodell* | das [Metamodell](../administration/metamodel-editing) | `entity:read` oder `metamodel:write` |
| *Sichtbarkeit von Eigenschaften* | die [Sichtbarkeit von Eigenschaften](../administration/property-visibility) | `visibility:configure` |
| *Override-Rollen* | die [Override-Rollen](../administration/property-visibility#override-roles) | `visibility:configure` |
| *Berechtigungsrollen* | [Rollen und Berechtigungen](../administration/roles-and-permissions) | `role:assign` |
| *Service-Accounts* | die [Service-Accounts](../administration/service-accounts) | `service-account:manage` |
| *Systemeinstellungen* | die [Systemeinstellungen](../administration/diagram-rendering) | `settings:manage` |
| dein Name | dein [Profil](./login#your-profile) | angemeldet |
| *Abmelden* | beendet deine Sitzung und öffnet die Anmeldeseite | angemeldet |
| *Anmelden* | die Anmeldeseite | nicht angemeldet |

Auf einem schmalen Bildschirm ist die Seitenleiste mit dem Browser und dem Navigationsbaum ausgeblendet; die Menü-Schaltfläche links in der Kopfzeile öffnet sie, und ein Klick auf einen Eintrag schließt sie wieder.

Die Kopfzeile hat **keine globale Suche, kein Sprachmenü und keinen Schalter für das Farbschema**. Du findest Dinge über die Listen, die [Seitenleiste](./navigation) und die Suchfelder der einzelnen Seiten. Die Sprache der Benutzeroberfläche änderst du in deinem [Profil](./login#your-profile).

## Die Startseite

Die Startseite (die Adresse `/`, erreichbar mit *OEA* in der Kopfzeile) zeigt:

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
| Menü eines Ordners oder Eintrags in der Seitenleiste öffnen | die Schaltfläche *…* daneben, siehe [Navigationsbaum](./navigation#ordner) |

### Tasten

| Wo | Taste | Wirkung |
|---|---|---|
| Diagramm-Zeichenfläche, Form gewählt | Pfeiltasten; mit Umschalt | verschieben die Form um 1 pt; um 10 pt. Siehe [Diagramme](./diagrams#the-canvas) |
| Diagramm-Zeichenfläche, Form oder Kante gewählt | Entf | *Aus Diagramm entfernen* |
| Diagramm-Zeichenfläche, Form oder Kante gewählt, mit `entity:delete` | Strg+Entf | *Aus Repository löschen* |
| Diagramm-Zeichenfläche | Escape | schließt das Kontextmenü und das Detailfeld |
| Diagramm-Zeichenfläche, Name einer neuen Form | Enter; Escape | bestätigt den Namen; verwirft die Form |
| Diagramm-Zeichenfläche, Kante oder der Kreis der n-Verbindungen | Enter oder Leertaste | wählt die Kante; öffnet das Feld der n-Verbindungen |
| Detailfeld und Verbindungsfeld eines Diagramms | Escape | schließt das Feld |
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
| Diagramm-Zeichenfläche | Doppelklick auf eine Kante fügt einen Knickpunkt hinzu, Doppelklick auf einen Knickpunkt entfernt ihn, Doppelklick auf den Kreis der n-Verbindungen öffnet sein Feld. Siehe [Diagramme](./diagrams#connections) |
| Navigationsbaum | einen Ordner oder Eintrag an eine andere Stelle ziehen. Siehe [Navigationsbaum](./navigation#reorganize-the-tree) |
| Browser, *Ist-Zustand > Komponenten* | eine Komponente auf eine andere ziehen oder auf *Komponenten*. Siehe [Navigationsbaum](./navigation#arrange-components) |
| Dashboard im Bearbeitungsmodus | den Griff eines Widgets ziehen verschiebt es, die Ecke unten rechts ändert die Größe. Siehe [Dashboards](./dashboards#die-widgets-anordnen) |
| Kapitelbaum eines Dokuments | ein Kapitel auf ein anderes ziehen (hinein, darüber oder darunter). Siehe [Entitäten dokumentieren](./entity-documentation#kapitel-und-verschachtelung) |
| Dialog *Spalten konfigurieren* und Dialog einer Dokumentensammlung | eine Zeile ziehen ändert die Reihenfolge; die Pfeil-Schaltflächen der Zeile tun dasselbe. Siehe [Kataloge](./catalogs#configure-columns) |
