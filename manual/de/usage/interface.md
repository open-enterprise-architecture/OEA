---
title: Hauptfenster, Startseite und Tastenkürzel
covers:
  screens: [SCR-001, SCR-010, SCR-055]
  stories: [US-170, US-172, US-173, US-174, US-169, US-175, US-176, US-179]
---

# Hauptfenster, Startseite und Tastenkürzel

Diese Seite beschreibt, was auf jeder Seite gleich ist: das Hauptfenster mit Menüleiste, Explorer, Arbeitsbereich und Eigenschaftenbereich, die Startseite sowie die Tasten und Mausaktionen, die über mehrere Bildschirme hinweg gelten. Die Seiten der einzelnen Bildschirme beschreiben alles Weitere.

## Das Hauptfenster {#the-main-window}

Nach der Anmeldung stehen alle Seiten der Anwendung im selben Rahmen: die **Menüleiste** oben, der **Explorer** links, die Seite, an der du arbeitest, im **Arbeitsbereich** in der Mitte und der **Eigenschaftenbereich** rechts. Jeder Bereich scrollt für sich, die Menüleiste bleibt also, wo sie ist.

- **Explorer:** der [Browser und der Navigationsbaum](./navigation#der-explorer).
- **Arbeitsbereich:** die Seiten, die du geöffnet hast, jede in einem [Tab](#tabs): ein Katalog, ein Diagramm oder die Änderungshistorie einer Entität. Die Seiten richten sich nach der Breite des Arbeitsbereichs und bleiben lesbar, wenn du einen Bereich öffnest oder verbreiterst.
- **Eigenschaftenbereich:** die Eigenschaften dessen, was du zuletzt angeklickt hast, siehe [Auswählen und öffnen](#select-and-open).

Auf der Anmeldeseite, der Einrichtungsseite und den Seiten zum Ändern des Passworts und zum Einrichten des zweiten Faktors fehlt der Rahmen. Das [Portal](./portal#frame) steht im selben Rahmen: Mit nur `portal:read` sind sein Explorer und sein Eigenschaftenbereich nur lesend.

### Auswählen und öffnen {#select-and-open}

Ein Klick auf einen Namen wählt ihn aus, ein Doppelklick öffnet ihn. Der Eigenschaftenbereich folgt deinem letzten Klick. Allein zu navigieren, zum Beispiel mit einem Menü, der Zurück-Schaltfläche des Browsers oder durch das Wechseln von Tabs, behält die Auswahl.

| Du | Eine Entität (in einem Katalog, im Explorer, in der Datenherkunft, in einem Diagramm) | Ein Katalog, ein Diagramm oder ein Dashboard in einer Liste oder im Explorer |
|---|---|---|
| klickst, oder Tab und Leertaste | wählt sie aus: Der Bereich zeigt ihren **aktuellen Stand** oder, falls du sie in einer Lösung gewählt hast, ihren Stand in der Lösung; der Arbeitsbereich bleibt | öffnet und wählt es aus |
| doppelklickst, oder Tab und Enter (in einem Katalog, den du bearbeiten darfst, [bearbeitet Enter die Zelle](./catalogs#edit-cells)) | öffnet ihre [Änderungshistorie](./change-history) in einem neuen [Tab](#tabs) neben der Seite, mit *Zurück* zur Seite, von der du kamst | |

Der Bereich zeigt Name, Typ, Version, Beschreibung und Werte der Entität, *Eingeschränkt* für einen Wert, den du nicht lesen darfst, und die fehlenden Pflichtwerte und Pflichtverbindungen. *Historie* öffnet die Änderungshistorie, *Details anzeigen* das Fenster [Entitätsdetails](./entity-details). Bei einem Diagramm, Katalog oder Dashboard zeigt er Name, Beschreibung, Viewpoint oder Geltungsbereich, Ersteller oder Eigentümer und letzte Änderung sowie *Öffnen*. Wo du es ändern darfst, bietet der Bereich Eingabefelder, siehe [Im Eigenschaftenbereich ändern](#edit-in-panel). Vor deinem ersten Klick steht dort *Nichts ausgewählt*. Ein Klick auf eine Form oder Verbindung in einem [Diagramm](./diagrams#the-canvas) zeigt hier ihr Detailfenster anstelle der Eigenschaften.

Ein Rechtsklick auf den Namen einer Entität wählt nicht aus; er öffnet das Kontextmenü, siehe [Kontextmenüs](#kontextmenus). Auch ein Klick auf eine Schaltfläche innerhalb eines Namens wählt nicht aus.

### Im Eigenschaftenbereich ändern {#edit-in-panel}

Wo du ändern darfst, was du ausgewählt hast, zeigt der Bereich Eingabefelder statt Text. Das gilt für eine Entität (im Repository und in einer Lösung), ein Diagramm, einen Katalog und ein Dashboard, in jeder Ansicht und nicht nur neben einem Diagramm. Du brauchst die Berechtigung, die die Seite des Objekts verlangt: `entity:write` für eine Entität und ein Diagramm (und eine Rolle mit Schreibrecht auf die Eigenschaft für einen Wert), `catalog:manage` für einen geteilten Katalog (ein persönlicher Katalog gehört dir) und das Recht zu bearbeiten für ein Dashboard.

<Screenshot name="properties-panel-edit" alt="Eigenschaftenbereich mit geänderter Beschreibung und den Schaltflächen Speichern und Verwerfen" />

- **Was du ändern kannst:** den Namen (1 bis 255 Zeichen), die Beschreibung (bis zu 2.000 Zeichen bei einer Entität, einem Diagramm und einem Dashboard, 1.000 bei einem Katalog) und die Werte der Eigenschaften, die deine Rolle schreiben darf. Einen Wert, den du nicht lesen darfst, zeigt der Bereich als *Eingeschränkt* ohne Eingabefeld. Wo nichts geändert werden darf, bleibt der Bereich Text; in einer Lösung nennt er auch den Grund, zum Beispiel *Diese Lösung ist abgeschlossen; ihr Inhalt lässt sich nicht mehr ändern.* Bei einer importierten Entität sagt er, dass das Paket Name und Beschreibung sperrt, während du deine eigenen Eigenschaften ändern kannst.
- **Speichern und verwerfen:** *Speichern* und *Verwerfen* erscheinen, sobald sich ein Feld von dem Gespeicherten unterscheidet. *Speichern* sichert nur, was du geändert hast; die Version der Entität steigt um eins. Ein abgelehnter Wert zeigt seine Meldung am Feld und behält, was du getippt hast; der Fokus springt auf das erste solche Feld. *Verwerfen* setzt alle Eingaben zurück.
- **Fehlende Verbindung hinzufügen:** Fehlt der Entität eine [Pflichtverbindung](../administration/metamodel-editing#mandatory-connections), bietet der Bereich ein Feld dafür an. Suche die Entität am anderen Ende und wähle *Verbindung hinzufügen*; die Verbindung wird sofort geschrieben, ohne *Speichern*. Das geht auch bei einer importierten Entität, aber nicht im Zustand einer Lösung.
- **In einer Lösung:** Hast du die Entität im Stand einer Lösung ausgewählt, heißt die Schaltfläche *In der Lösung speichern*. Eine geänderte Entität wird in der Lösung erfasst, die Änderung einer vorgeschlagenen Entität geht in ihre Änderung, das Repository bleibt, wie es ist. Eine auslaufende Entität, eine Entität einer abgeschlossenen Lösung und ein Vorschlag einer anderen Lösung sind schreibgeschützt, mit dem Grund daneben.
- **Änderungen anderer:** Speichert jemand ein Feld, das du bearbeitest, bleibt dein Wert, und ein Hinweis zeigt den anderen mit *Übernehmen* und *Meinen behalten*. Felder, die du nicht angefasst hast, aktualisieren sich sofort. Wird die Entität inzwischen gelöscht, bleiben deine Eingaben stehen, lassen sich aber nicht speichern.
- **Ohne Verbindung gehaltene Änderungen:** Konnte eine Änderung in einer Lösung nicht gesendet werden, sagt die Statuszeile unter der Menüleiste *Offline – N Änderungen auf diesem Gerät gehalten*, *Sitzung beendet – N Änderungen auf diesem Gerät gehalten* (mit *Erneut anmelden*), *Zusammenführen…* oder *N Änderungen gespeichert, M nicht angewendet*, mit einem Link zu jeder Lösung, die Änderungen hält. Sie wird höflich vorgelesen und nutzt Text, nicht nur Farbe. Das Abmelden mit gehaltenen Änderungen fragt vorher nach (*N offline vorgenommene Änderungen gehen verloren*); siehe [Änderungen ohne Verbindung](./solutions#offline). Im Eigenschaftenbereich einer Lösung gilt dasselbe.
- **Ohne Verbindung gesicherte Kapitel:** Ein Kapitel, das du in einem Dokument offline geschrieben hast, bleibt auf dem Gerät, und die Statuszeile ergänzt je eine Zeile in derselben höflichen Region: *Offline – N Kapitel auf diesem Gerät gesichert*, *Sitzung beendet* mit *Erneut anmelden*, *Gesicherte Kapitel werden zusammengeführt…*, *N Kapitel zusammengeführt*, *N Texte nicht übernommen* mit einem Link zur Seite **Nicht übernommene Texte** und einen Hinweis, wenn gesicherte Kapitel gelöscht wurden, weil du sie nicht mehr ändern darfst, oder nicht lesbar waren. Siehe [Ohne Verbindung geschrieben](./entity-documentation#ohne-verbindung-geschrieben).
- **Ungespeicherte Eingaben gehen nicht still verloren:** Bevor du ein anderes Objekt auswählst oder dich abmeldest, nennt eine Frage das Objekt und bietet *Speichern*, *Verwerfen* und *Bleiben*; auch beim Schließen oder Neuladen des Browser-Tabs wirst du gefragt. Wenn du den Bereich einklappst, den Tab wechselst oder eine andere Seite öffnest, bleiben deine Eingaben ohne Frage erhalten. Endet deine Sitzung, bleiben deine Eingaben in diesem Browser-Tab; meldest du dich wieder als dieselbe Person an, werden sie mit den aktuellen Werten zusammengeführt. Eine andere Person, die sich anmeldet, sieht sie nie. OEA legt sie nicht auf der Festplatte ab.
- **Umbenannte Objekte:** Ein umbenanntes Diagramm, ein umbenannter Katalog oder ein umbenanntes Dashboard zeigt den neuen Namen sofort im Explorer und in den Tabs. Eine Seite, die dasselbe Objekt geöffnet hat, übernimmt Name und Version, damit ihr nächstes Speichern nicht an deiner Änderung scheitert.

Mit nur `portal:read` zeigt der Eigenschaftenbereich im [Portal](./portal#frame), was du ausgewählt hast, nur lesend. Mit `entity:read` hast du auf den Portalseiten denselben Eigenschaftenbereich wie überall, samt Bearbeitung, wenn deine Berechtigungen es erlauben.

### Tabs und zwei Seiten {#tabs}

Jede Seite, die du öffnest, steht in einem **Tab** über dem Arbeitsbereich, und keine Seite ersetzt eine andere. Ein Katalog bleibt mit Filter und Position offen, wenn du die Historie einer seiner Entitäten öffnest; eine Seite, die schon offen ist, wird aktiviert statt ein zweites Mal geöffnet. OEA begrenzt die Zahl der Tabs nicht und schließt von sich aus keinen.

- **Öffnen:** Wähle einen Menüeintrag oder einen Eintrag im Explorer, folge einem Link oder doppelklicke eine Entität. Die Seite öffnet sich in einem neuen Tab neben dem, auf dem du bist.
- **Wechseln:** Klicke einen Tab, oder setze den Fokus mit Tab in die Tabs, bewege dich mit den Pfeiltasten links und rechts, *Pos1* und *Ende* und drücke Enter oder Leertaste. Ein Tab zeigt wieder, was du verlassen hast: Filter, Position, den geöffneten Abschnitt, die Auswahl in einem Diagramm und das, was du getippt und nicht gespeichert hast. Ein Tab mit einer nicht gespeicherten Eingabe trägt einen Punkt mit dem Text *nicht gespeicherte Eingaben*. Die Schaltfläche am Ende der Tabs, *Offene Seiten*, listet alle Tabs mit Namen (ab 10 Tabs mit Suchfeld).
- **Schließen:** das Kreuz am Tab, die mittlere Maustaste, die Taste Entf oder das Menü des Tabs (Rechtsklick, Umschalt+F10 oder die Menütaste), das auch *Andere schließen* enthält. Der zuletzt benutzte Tab wird aktiv. Schließt du den letzten Tab, öffnet sich die Startseite; die Startseite allein lässt sich nicht schließen.
- **Nicht gespeicherte Eingaben:** Beim Schließen eines Tabs, beim Abmelden und beim Folgen eines Links auf eine Seite ohne Rahmen (Anmeldung) fragt OEA zuerst, wenn etwas nicht gespeichert ist, und nennt was: *Speichern*, wo die Seite es speichern kann, *Verwerfen* oder *Bleiben*. Schlägt das Speichern fehl, bleibt der Tab mit deiner Eingabe offen. Das Wechseln der Tabs fragt nie. Schließt oder lädst du den Browser-Tab neu, fragt der Browser. Kapitel eines Dokuments und die Formulare der Einstellungen sind geschützt; ein Formular in einem Dialog deckt der Dialog ab.
- **Zwei Seiten:** Ziehe einen Tab auf das linke oder rechte Drittel des Arbeitsbereichs, oder wähle im Menü *Zur Seite verschieben*. Beide Seiten bleiben sichtbar; ein Klick oder der Fokus in einer macht sie aktiv, und neue Seiten öffnen sich dort. Die Grenze zwischen den Seiten bewegst du mit der Maus oder mit den Pfeiltasten (16 px), *Pos1*, *Ende* und einem Doppelklick; jede Seite bleibt mindestens 360 px breit. Der Eigenschaftenbereich folgt deinem letzten Klick in einer der Seiten. Ist der Arbeitsbereich schmaler als 720 px, erscheinen die Tabs beider Seiten als Tabs einer; nichts wird geschlossen oder neu geladen, und die Seiten kehren zurück, wenn wieder Platz ist.
- **Zurück und Neuladen:** Die Adresse nennt den aktiven Tab mit seinem Ansichtszustand. *Zurück* des Browsers führt zu dem Tab, auf dem du vorher warst, und öffnet ihn wieder, wenn du ihn geschlossen hast. Nach dem Neuladen sind die Tabs dieses Browser-Tabs wieder offen, auf ihren Seiten und mit demselben aktiven Tab; nicht gespeicherte Eingaben werden nicht wiederhergestellt. Abmelden oder die Anmeldung einer anderen Person vergisst die Tabs; endet deine Sitzung nur, findest du sie nach der Anmeldung wieder.
- **Tabs im Hintergrund:** Sie sind für die Tastatur und für Screenreader unerreichbar, reagieren auf keine Taste (zum Beispiel Strg+Z) und verlassen nach einer Minute die Anwesenheitsliste und die Live-Sitzung eines Diagramms, außer eine Änderung ist noch nicht gesendet oder der Eigenschaftenbereich zeigt dieses Diagramm. Zeigst du einen Tab wieder, zeigt er sofort, was er hatte, und liest im Hintergrund neu.

### Einklappen, Größe ändern und schmale Fenster {#panels}

- **Einklappen:** Die Schaltfläche oben in einem Bereich klappt ihn zu einem Streifen von 40 px ein; die Schaltfläche auf dem Streifen klappt ihn wieder aus. Der Fokus wechselt zur anderen Schaltfläche.
- **Größe ändern:** Ziehe den Rand zwischen einem Bereich und dem Arbeitsbereich, oder fokussiere den Rand mit Tab und nutze die Pfeiltasten (16 px je Taste, zum Arbeitsbereich hin wird der Bereich breiter), *Pos1* (am schmalsten), *Ende* (am breitesten) und einen Doppelklick (Standardbreite). Der Explorer ist zunächst 288 px breit, zwischen 200 und 480 px; der Eigenschaftenbereich 320 px, zwischen 260 und 560 px. Der Arbeitsbereich behält mindestens 480 px. OEA merkt sich Breiten und eingeklappte Bereiche in diesem Browser.
- **Schmales Fenster:** Unter 1.024 px liegen die Bereiche über dem Arbeitsbereich. Die Menü-Schaltflächen links (*Navigation öffnen*) und rechts in der Menüleiste öffnen sie, Escape oder ein Klick daneben schließt sie, und das Wählen eines Eintrags schließt den Explorer. Ein Klick, der nur auswählt, lässt ihn offen.

## Das Meldungslog {#message-log}

Das Log liegt unter dem Arbeitsbereich, zwischen dem Explorer und dem Eigenschaftenbereich. Es ist zunächst geschlossen; der Streifen *Meldungslog* öffnet es, dieselbe Schaltfläche schließt es. Du brauchst die Berechtigung `entity:read`; im Web-Portal gibt es das Log nicht.

- **Höhe:** Ziehe seinen oberen Rand, oder fokussiere ihn mit Tab und nutze die Pfeiltasten (16 px je Taste, nach oben wird es höher), *Pos1* (am niedrigsten, 120 px), *Ende* (am höchsten, 480 px) und einen Doppelklick (200 px). Der Arbeitsbereich darüber behält mindestens 240 px. OEA merkt sich die Höhe und ob das Log offen ist in diesem Browser.
- **Schmales Fenster:** Unter 1.024 px liegt das Log unten über dem Arbeitsbereich. Die Schaltfläche *Meldungslog* in der Menüleiste öffnet es, Escape schließt es und gibt den Fokus an die Schaltfläche zurück.

### Register Validierung {#log-validation}

Das Register listet auf, was im Repository offen ist, mit der Anzahl der Zeilen: ein **fehlender Pflichtwert** (Fehler), eine **fehlende Pflichtverbindung** (Fehler), ein **fehlender empfohlener Wert** (Warnung) und ein **offenes Problem einer Lösung** (Fehler), das den Go-live blockiert. Jede Zeile zeigt den Schweregrad, die Entität mit ihrem Typ, das Feld, die Meldung und die Lösung. Du siehst nur, was du lesen darfst: Ein Wert, den du nicht lesen darfst, wird weder aufgelistet noch gezählt.

- **Filter:** nach Schweregrad, nach Typ und mit *Nur diese Ansicht* nach dem, was die Seite im Arbeitsbereich zeigt, zum Beispiel die Entitäten eines Katalogs, die Formen eines Diagramms oder die Änderungen einer Lösung. *Nur diese Ansicht* ist auf einer Seite ohne einen solchen Bereich deaktiviert.
- **Mehr laden:** Das Log lädt 50 Zeilen und dann je 50 weitere, bis 1.000. Darüber fordert es dich auf, den Filter einzuengen.
- **Live-Aktualisierung:** Die Liste folgt den Änderungen anderer ohne Neuladen; ein gelöstes Problem verschwindet innerhalb von 2 Sekunden. Ein Screenreader liest die geänderte Anzahl vor.
- **Tasten:** Die Liste hat einen Tabstopp; Pfeil nach oben und unten, *Pos1* und *Ende* wechseln zwischen den Zeilen, Enter öffnet die Zeile.

Ein Klick auf eine Zeile wählt die Entität aus und zeigt sie im Eigenschaftenbereich. Ein **Doppelklick oder Enter** öffnet zusätzlich ihren Änderungsverlauf und setzt den Cursor in das betroffene Feld, im Eigenschaftenbereich oder im Detailbereich eines daneben geöffneten Diagramms, das die Entität zeigt (die Form oder die Verbindung wird ausgewählt und ins Bild gerückt). Hast du ungespeicherte Eingaben im Eigenschaftenbereich, fragt OEA zuerst, wie bei jeder anderen Auswahl. Die Zeile eines offenen Problems öffnet die Lösung mit dem Dialog ihrer offenen Probleme und dem Cursor bei diesem Problem; ohne die Berechtigung, es zu lösen, öffnet sich die Lösung mit dem in ihrer Liste markierten Problem. Eine vorgeschlagene Entität einer Lösung öffnet ihren Änderungsverlauf in der Lösung. Ist das Feld nicht mehr verfügbar, sagt der Bereich es.

### Register Letzte Änderungen {#log-recent}

Das Register listet die letzten Änderungen des Repositorys, neueste zuerst, mit Zeit, Entität, Typ, Version, Person und den geänderten Feldern. Werte werden nicht gezeigt; ein Feld, das du nicht lesen darfst, heißt *(eingeschränkt)*, ein für dich verborgenes Feld fehlt. Eine **Anlage** ist Version 1, eine wiederhergestellte Version sagt *Wiederhergestellt aus Version N*. Eine **Löschung** und die **Wiederherstellung einer gelöschten Entität** sind eigene Zeilen, zum Beispiel *Gelöscht, mit 7 abhängigen Objekten*: Die mitgenommenen Kinder und Verbindungen werden gezählt und haben keine eigene Zeile. Eine Entität, die jetzt gelöscht ist, trägt in allen ihren Zeilen den Hinweis *(gelöscht)*. Löschungen aus der Zeit, bevor das Log sie festhielt, sind aufgelistet; ihre Wiederherstellungen nicht.

Ein Doppelklick oder Enter öffnet den Änderungsverlauf der Entität, auch einer gelöschten. Das Register folgt den Änderungen anderer und lädt mit *Mehr laden* nach.

### Werte von Auswahllisten

Ein Wert einer Auswahlliste erscheint in jeder Ansicht in deiner Sprache: im Eigenschaftenbereich, im Detailbereich eines Diagramms, im Änderungsverlauf, in Vergleichen und in Tabellen von Dashboards. Ein Wert ohne Übersetzung erscheint, wie er gespeichert ist.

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
| | *Personen* | die [Personen und ihre Personendaten](../administration/persons) | `person:manage` |
| | *Service-Accounts* | die [Service-Accounts](../administration/service-accounts) | `service-account:manage` |
| | *Audit-Log* | das [Audit-Log](../administration/audit-log) | `audit:read` |
| | *Systemeinstellungen* | die [Systemeinstellungen](../administration/diagram-rendering) | `settings:manage` |

Rechts in der Menüleiste stehen die Glocke mit den ungelesenen [Benachrichtigungen](../administration/four-eyes-approval#benachrichtigungen), dein Name, der dein [Profil](./login#your-profile) öffnet, und *Abmelden*, das deine Sitzung beendet und die Anmeldeseite öffnet; ohne Sitzung steht dort *Anmelden*. Öffne ein Menü mit Enter, Leertaste oder Pfeil nach unten und bewege dich mit den Pfeiltasten durch das Menü; die Seite, auf der du bist, ist als aktuell markiert.

Die Menüleiste hat **keine globale Suche, kein Sprachmenü und keinen Schalter für das Farbschema**. Du findest Dinge über die Listen, der [Explorer](./navigation) und die Suchfelder der einzelnen Seiten. Die Sprache der Benutzeroberfläche änderst du in deinem [Profil](./login#your-profile).

## Die Startseite

Die Startseite (die Adresse `/`, erreichbar mit *OEA* in der Menüleiste) zeigt:

- einen kurzen Text zum Release;
- den Hinweis *Einrichtung erforderlich* mit der Schaltfläche *Instanz einrichten*, solange die Instanz noch kein Systemadmin-Konto hat; die Schaltfläche öffnet die Einrichtungsseite (siehe [Erster Administrator](../setup/first-administrator));
- die Karte *Startkonfiguration importieren* für eine Person mit `metamodel:write`, solange die Instanz keinen eigenen Entitätstyp hat (siehe [Metamodell-Pakete](../administration/metamodel-packages#starterkonfiguration-importieren));
- den Zustand des *Backends*: *UP*, wenn das Backend antwortet, *DOWN*, wenn nicht.

## Tastatur und Maus {#keyboard-and-mouse}

Jede Aktion, die du mit der Maus ausführst, geht auch mit der Tastatur. Bewege dich mit Tab und Umschalt+Tab, drücke Enter oder die Leertaste auf einer Schaltfläche und nutze die folgenden Tasten, wo die Bildschirme sie anbieten.

### Kontextmenüs {#kontextmenus}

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
| Zelle eines Katalogs, mit `entity:write` | F2 oder Enter; Pfeiltasten | bearbeitet sie; gehen zur nächsten Zelle. Siehe [In der Tabelle bearbeiten](./catalogs#edit-cells) |
| Rand zwischen einem Bereich und dem Arbeitsbereich | Pfeiltasten; Pos1, Ende | ändern die Breite um 16 px; auf die schmalste oder breiteste Breite. Siehe [Einklappen, Größe ändern und schmale Fenster](#panels) |
| Meldungslog, Liste | Pfeil nach oben und unten; Pos1, Ende; Enter | wechseln zwischen den Zeilen; öffnen die Zeile (Verlauf und Feld). Siehe [Das Meldungslog](#message-log) |
| Oberer Rand des Meldungslogs | Pfeiltasten; Pos1, Ende | ändern die Höhe um 16 px; auf die niedrigste oder höchste Höhe. Siehe [Das Meldungslog](#message-log) |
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
| Diagramm-Zeichenfläche | Hintergrund ziehen zum Verschieben der Ansicht; das Mausrad zoomt; eine Form ziehen verschiebt sie, die Griffe einer gewählten Form ändern ihre Größe; von einem Griff am Rand einer Form auf eine andere Form ziehen zeichnet eine Verbindung; einen Entitätstyp der Stencil-Liste auf die Zeichenfläche ziehen (ein Pop-up fragt nach dem Namen). Siehe [Diagramme](./diagrams#the-canvas) |
| Name einer Entität | ein Doppelklick öffnet ihre [Änderungshistorie](./change-history), ein Klick wählt sie aus. Siehe [Auswählen und öffnen](#select-and-open) |
| Rand zwischen einem Bereich und dem Arbeitsbereich | ziehen ändert die Breite, Doppelklick setzt die Standardbreite |
| Zeile des Meldungslogs | ein Klick wählt die Entität aus, ein Doppelklick öffnet ihren Verlauf und setzt den Cursor in das Feld. Siehe [Das Meldungslog](#message-log) |
| Oberer Rand des Meldungslogs | ziehen ändert die Höhe, Doppelklick setzt 200 px |
| Diagramm-Zeichenfläche | Doppelklick auf eine Kante fügt einen Knickpunkt hinzu, Doppelklick auf einen Knickpunkt entfernt ihn, Doppelklick auf den Kreis der n-Verbindungen öffnet sein Feld. Siehe [Diagramme](./diagrams#connections) |
| Navigationsbaum | einen Ordner oder Eintrag an eine andere Stelle ziehen. Siehe [Navigationsbaum](./navigation#reorganize-the-tree) |
| Browser, *Ist-Zustand > Komponenten* | eine Komponente auf eine andere ziehen oder auf *Komponenten*. Siehe [Navigationsbaum](./navigation#arrange-components) |
| Dashboard im Bearbeitungsmodus | den Griff eines Widgets ziehen verschiebt es, die Ecke unten rechts ändert die Größe. Siehe [Dashboards](./dashboards#die-widgets-anordnen) |
| Kapitelbaum eines Dokuments | ein Kapitel auf ein anderes ziehen (hinein, darüber oder darunter). Siehe [Entitäten dokumentieren](./entity-documentation#kapitel-und-verschachtelung) |
| Dialog *Spalten konfigurieren* und Dialog einer Dokumentensammlung | eine Zeile ziehen ändert die Reihenfolge; die Pfeil-Schaltflächen der Zeile tun dasselbe. Siehe [Kataloge](./catalogs#configure-columns) |
