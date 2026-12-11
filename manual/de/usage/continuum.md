---
title: Enterprise Continuum
covers:
  screens: [SCR-034, SCR-036]
  stories: [US-107, US-108, US-109, US-110, US-111, US-118, US-119]
---

# Enterprise Continuum

Das Enterprise Continuum ist die Bibliothek wiederverwendbarer Bausteine: **Architektur-Bausteine** (Architecture Building Blocks, ABB) beschreiben, was eine Fähigkeit braucht, **Lösungs-Bausteine** (Solution Building Blocks, SBB) sind die Produkte und Komponenten, die sie umsetzen. **Architekturmuster** halten eine bewährte Lösung für ein wiederkehrendes Problem fest, und **Referenzarchitekturen** setzen ABB und Muster zu einer Vorlage zusammen, die ein [Plateau](./plateaus#blueprint) nutzen kann. Bausteine sind gewöhnliche Entitäten mit eigenen Typen; Kataloge, Historie, Berechtigungen, Diagramme und Lösungen funktionieren für sie wie für jede andere Entität. Die Seite *Enterprise Continuum* ist die Bibliotheksansicht; diese Seite behandelt die Bibliothek, das Formular *Neuer Baustein*, Muster und Referenzarchitekturen, die Verfeinerung und ihre Regeln, die Hinweise der Governance, importierte Bausteine und die [Konformitätsanalyse](#conformance-analysis).

Du brauchst `entity:read` (zum Beispiel die Rolle `viewer`), um die Bibliothek zu öffnen, und `entity:write` (Rolle `enterprise-architect`), um Bausteine anzulegen. Die Typen kommen mit dem [Continuum-Paket](../administration/metamodel-packages#continuum-package); welche Typen welche Rolle spielen, legt das [Continuum-Modell](../administration/metamodel-editing#continuum-model) fest.

## Die Bibliothek {#library}

Wähle *Enterprise Continuum* im Menü. Die Seite zeigt je Wert der Continuum-Ebene eine Spalte in deren Reihenfolge (mit dem Paket: *foundation*, *common-systems*, *industry*, *organization*) und die Spalte *Ohne Ebene* für Bausteine ohne lesbare Ebene. Jede Spalte zeigt ihre ersten 50 Bausteine als Karten; *Mehr laden* fügt die nächsten 50 an.

Eine Karte zeigt:

- den **Namen** mit *Details anzeigen*, das die [Details](./entity-details) der Entität öffnet, und die **Art** *ABB*, *SBB*, *Muster* oder *Referenzarchitektur*;
- bei einem ABB *Verfeinert* und die Namen der verfeinerten ABB (die ersten 20, danach *+N* für weitere);
- bei einem SBB *Implementiert* und die Namen der implementierten ABB (die ersten 20, danach *+N* für weitere) sowie den **Governance-Status** (*approved*, *acceptable*, *deprecated* oder *prohibited*);
- bei einem Muster *Verwandt* und die Namen seiner verwandten Muster in beide Richtungen (die ersten 20, danach *+N*); ein Muster hat keinen Governance-Status;
- bei einer Referenzarchitektur ihren **Governance-Status** (*proposed*, *approved* oder *deprecated*, wie bei einem ABB), *Besteht aus ABB* und *Besteht aus Mustern* mit den Namen der ABB und Muster, aus denen sie besteht (je Liste die ersten 20, danach *+N*), und ein Warnsymbol, solange sie keine hat, siehe [Referenzarchitekturen](#reference-architectures);
- das Abzeichen *Importiert – Paketname* für einen [importierten Baustein](#imported), mit der Paketversion als Tooltip, und ein Warnsymbol für einen SBB ohne ABB-Bezug, siehe [Governance-Hinweise](#governance);
- *Eingeschränkt*, wo du einen Wert nicht lesen darfst: eine Ebene oder einen Status, den die [Sichtbarkeit von Eigenschaften](../administration/property-visibility) vor dir verbirgt. Ein Baustein mit eingeschränkter Ebene steht unter *Ohne Ebene*.

**Filter:** *Art* (*Alle*, *ABB*, *SBB*, *Muster*, *Referenzarchitektur*; nur die Arten, deren Typ im [Continuum-Modell](../administration/metamodel-editing#continuum-model) gesetzt ist) und *Name*, ein Teil des Namens mit höchstens 100 Zeichen, ohne Beachtung der Groß- und Kleinschreibung. Beide stehen in der Adresse der Seite, sodass du sie kopieren oder mit „Zurück“ erreichen kannst. Namen sind nicht eindeutig: Zwei Bausteine mit demselben Namen auf verschiedenen Ebenen stehen nebeneinander.

Drei Hinweise ersetzen die Spalten: *Das Continuum-Modell ist unvollständig*, solange die Entitätstypen der Bausteine oder die Continuum-Ebene nicht gesetzt sind (mit `metamodel:write` führt die Schaltfläche *Continuum-Modell öffnen* zur Einstellung), *Noch keine Bausteine.* für eine leere Bibliothek und *Kein Baustein passt zu den Filtern.*

Die Seite bietet **keine Aktion zum Bearbeiten oder Löschen**. Ein Baustein ist eine Entität: Bearbeite und lösche ihn dort, wo du jede Entität bearbeitest, in einem Diagramm des Viewpoints *Enterprise Continuum* mit seinem Detailbereich, über den [Batch](./entities-batch) oder in einer [Lösung](./solutions). Seine Verfeinerungen und Implementierungen stehen im Reiter *Verbindungen* seiner Details unter *Refines* und *Implements*, in beide Richtungen.

## Einen Baustein anlegen {#create}

Mit `entity:write` öffnet *Neuer Baustein* ein Formular:

1. Wähle die **Art**: *ABB*, *SBB*, *Muster* oder *Referenzarchitektur*.
2. Gib den **Namen** ein (1 bis 255 Zeichen, nicht leer) und optional eine **Beschreibung** (bis zu 2000 Zeichen).
3. Fülle die Eigenschaften des Typs. Ein ABB hat *Continuum Level*, *Maturity Level* und *ABB Governance Status* (alle Pflicht) und optional *Industry* und *Specifications*; ein SBB hat *SBB Governance Status* (Pflicht) und optional *Continuum Level*, *Maturity Level*, *Vendor*, *Product Version* und *Evaluation Notes*; ein Muster hat *Problem* (Pflicht) und optional *Solution*, *Context*, *Consequences*, *Continuum Level* und *Maturity Level*; eine Referenzarchitektur hat *Continuum Level*, *Maturity Level* und *Architecture Governance Status* (alle Pflicht) und optional *Industry*. *Industry* ist als Pflicht markiert, solange die Ebene *industry* ist, bei einem ABB und bei einer Referenzarchitektur.
4. Suche bei einem ABB die **verfeinerten ABB** nach Namen (beliebig viele, bis zu 50; ein 51. wird mit einer Meldung abgelehnt). Suche bei einem SBB die **implementierten ABB** nach Namen (bis zu 50; ein 51. wird mit einer Meldung abgelehnt). Solange die Art *SBB* ist und kein ABB gewählt ist, zeigt das Formular die Warnung *SBB ohne ABB-Bezug ist nur ein Eintrag im Produktkatalog*; du kannst den SBB trotzdem anlegen. Suche bei einem Muster die **verwandten Muster** nach Namen (bis zu 50). Suche bei einer Referenzarchitektur die **enthaltenen ABB und Muster** nach Namen (bis zu 100, ABB und Muster nach Namen gemischt); solange keines gewählt ist, zeigt das Formular *Referenzarchitektur ohne ABBs und Muster ist eine leere Vorlage*, und du kannst sie trotzdem anlegen. Ein 51. verwandtes Muster oder ein 101. enthaltener Eintrag wird mit einer Meldung abgelehnt.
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
| Verwandte Muster | 0 bis 50, jedes einmal | `400` darüber oder bei einem Duplikat |
| Enthaltene ABB und Muster | 0 bis 100, jedes einmal | `400` darüber oder bei einem Duplikat |
| Problem eines Musters | nötig | `422 PROBLEM_REQUIRED` am *Problem*: „Pattern Problem is a mandatory field.“ |
| Problem, Lösung, Kontext, Konsequenzen | 3000, 5000, 2000 und 2000 Zeichen | `422` am Feld |
| Verwandtes Muster, enthaltener Baustein | ein aktives Muster, bzw. ein aktives ABB oder Muster | `422` am Feld (`relatedIds[i]`, `composedOfIds[i]`) |
| Verfeinertes oder implementiertes ABB | ein aktives ABB | `422` am Feld (`refinesIds[i]`, `implementsIds[i]`); ein gelöschtes, unbekanntes oder kein ABB wird abgelehnt; ein importiertes ABB wird angenommen |

## Muster {#patterns}

Ein Muster hält eine bewährte Lösung fest: Sein **Problem** (bis zu 3000 Zeichen) ist Pflicht; **Lösung** (5000), **Kontext** (2000) und **Konsequenzen** (2000) sind optional. Ein Muster ohne Problem wird auf jedem Weg, es zu schreiben, abgelehnt – im Formular, im Batch, im Diagramm, bei einer Wiederherstellung und in einer [Lösung](./solutions) – mit `422 PROBLEM_REQUIRED` am Problem; auch das Entfernen des Problems eines Musters wird abgelehnt. *Related To* verbindet ein Muster mit anderen Mustern; die Bibliothek und die [Details](./entity-details) zeigen die Beziehung in beide Richtungen, jedes verwandte Muster einmal und nur aktive. Die Regel braucht die Teile *Muster* und *Problem* des [Continuum-Modells](../administration/metamodel-editing#continuum-model).

## Referenzarchitekturen {#reference-architectures}

Eine Referenzarchitektur besteht aus ABB und Mustern, verbunden durch *Composed Of*. Continuum-Ebene, Reifegrad und Governance-Status funktionieren wie bei einem ABB; auf der Ebene *industry* braucht sie einen Wert für *Industry* (ihre Zielbranche), sonst `422 INDUSTRY_REQUIRED`. Eine Referenzarchitektur ohne aktives ABB oder Muster ist eine leere Vorlage: Sie zeigt **Referenzarchitektur ohne ABBs und Muster ist eine leere Vorlage** im Formular, dauerhaft in ihren Details und als Warnsymbol auf ihrer Karte. Die Warnung blockiert nie ein Speichern und erscheint nicht im Portal. Eine Referenzarchitektur mit dem Status *approved* kann die [Vorlage eines Plateaus](./plateaus#blueprint) sein.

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

## Konformitätsanalyse {#conformance-analysis}

Der Reiter *Konformitätsanalyse* neben *Bibliothek* zeigt, wie weit die freigegebenen Bausteine in der Landschaft angekommen sind. Du brauchst `entity:read`; die Seite ändert nichts und gehört nicht zum Webportal. Ihre Zahlen werden beim Lesen berechnet und folgen daher jeder Änderung sofort.

**Bereich.** Die Auswahl *Bereich* bietet *Gesamtes Repository* (Standard), die Gruppe *Plateaus* (die Baseline sowie die Ziel- und Übergangsplateaus; kein realisiertes Plateau, dessen Inhalt nicht mehr gespeichert ist) und die Gruppe *Lösungen* (die aktiven Lösungen). Die Wahl steht in der Adresse der Seite. Für ein Plateau oder eine Lösung liest die Analyse den Inhalt so, wie ihn das [Plateau](./plateaus) haben wird: Eine Entität oder Verbindung, die eine [Lösung](./solutions) des Bereichs stilllegt, zählt nicht, eine Entität, die eine Lösung nur vorschlägt, zählt nicht (sie hat noch keine Verbindungen), und die Governance-Status sind die geplanten: Die Änderung eines Status in einer Lösung des Bereichs gilt, sodass eine Lösung innerhalb eines Bereichs eigene ABB freigeben kann. Für eine Lösung gelten die Baseline der Lösung und ihre eigenen Änderungen, andere Lösungen desselben Plateaus nicht. Alle mit `entity:read` dürfen jedes Plateau wählen; die Analyse zeigt dessen Namen und die abgedeckten und abweichenden Entitäten des Plateaus, sonst nichts von einem Plateau. Ein Plateau oder eine Lösung, die nicht mehr verfügbar ist, wird mit der Meldung *Das gewählte Plateau oder die gewählte Lösung ist nicht mehr verfügbar* beantwortet, und das gesamte Repository wird gezeigt.

**ABB-Abdeckung.** Ein freigegebener ABB (sein Architektur-Governance-Status ist der freigegebene Wert des Continuum-Modells) ist **abgedeckt**, wenn eine aktive Entität ihm direkt entspricht (Verbindung *Conforms To*) oder Instanz (*Instance Of*) eines SBB ist, der ihn implementiert (*Implements*). Die Tabelle listet die freigegebenen ABB mit den **konformen Entitäten**, den **Entitäten über SBB** und den **implementierenden SBB** (die ersten 5 Namen, dann *+N*), der Ebene und dem Abzeichen *Abgedeckt* oder *Lücke*. Eine Entität zählt einmal je Zahl; der Governance-Status des SBB spielt für die Abdeckung keine Rolle; die Verfeinerung gibt die Abdeckung nicht weiter (eine Entität, die einem verfeinernden ABB entspricht, deckt den verfeinerten nicht ab). Verbindungstypen und ABB-Typen, die deine Organisation spezialisiert hat, zählen wie ihre Basistypen. Gelöschte Entitäten und Verbindungen zählen nie.

Die drei Zahlen *Freigegebene ABBs*, *Ohne Abdeckung* und *Lückenquote* gelten für alle freigegebenen ABB des Bereichs, was auch die Filter sagen: Die Lückenquote ist die ABB ohne Abdeckung geteilt durch die freigegebenen ABB in Prozent, kaufmännisch auf eine Nachkommastelle gerundet (*40%*, *26.9%*), und *–* ohne freigegebene ABB. Die Filter *ABB-Name* (bis zu 100 Zeichen), *Abdeckung* (*Alle*, *Abgedeckt*, *Lücken*) und *Sortierung* (*Name*, *Lücken zuerst*) stehen in der Adresse; *Mehr laden* fügt die nächsten 50 Zeilen hinzu. *Abdeckung anzeigen* öffnet ein Fenster mit den implementierenden SBB (mit Status und Zahl der Instanzen), den konformen Entitäten und den Entitäten über SBB (mit den SBB, deren Instanz sie sind), jeweils als Link zu den [Details](./entity-details) der Entität, höchstens 200 je Liste und darüber *+N weitere*.

Ohne ABB sagt die Seite *Noch keine Architektur-Bausteine. Lege sie zuerst in der Bibliothek des Enterprise Continuum an.* mit *Bibliothek öffnen*; mit ABB, aber keinem freigegebenen *Keine freigegebenen ABBs. Die Abdeckung zählt nur freigegebene Architektur-Bausteine.*; und *Kein ABB passt zu den Filtern.*, wenn die Filter nichts treffen.

**Abweichung von Standards.** Der Abschnitt listet die Entitäten, die **verbotene** oder **veraltete** Produkte nutzen: eine Entität, die per *Instance Of* mit einem SBB verbunden ist, dessen Governance-Status der verbotene oder der veraltete Wert des Continuum-Modells ist. Die beiden Zahlen *Entitäten mit verbotenen Produkten* und *Entitäten mit veralteten Produkten* sind Filter; wähle eine erneut, um beide zu zeigen. Die Tabelle zeigt die Entität (ein Link), ihren Entitätstyp und ihre Produkte mit den Abzeichen *Verboten* (rot) und *Veraltet* (gelb), verbotene zuerst und höchstens 20 je Entität, dann *+N*; Namensfilter und *Mehr laden* funktionieren wie oben. *Keine Entität nutzt ein verbotenes oder veraltetes Produkt.* heißt: keine Abweichung.

**Was du siehst, hängt davon ab, was du lesen darfst.** Ein Status oder eine Ebene zählt nur, wenn du sie ohne [Override-Rolle](../administration/property-visibility#override-roles) lesen darfst: Ein ABB, dessen Status du nicht lesen darfst, wird nicht gelistet und nicht als freigegeben gezählt (er zählt in der Zahl der ABB mit), ein Produkt, dessen Status du nicht lesen darfst, zählt nicht als Abweichung, und eine Ebene, die du nicht lesen darfst, zeigt *Eingeschränkt*. Nichts wird auditiert. Zwei Personen mit verschiedenen Eigenschaftsrollen können daher verschiedene Zahlen sehen; die Seite sagt es mit *Die Zahlen berücksichtigen nur Werte, die gelesen werden dürfen.*

Die Analyse braucht diese Teile des [Continuum-Modells](../administration/metamodel-editing#continuum-model): *ABB*, *Implementiert*, *Ist Instanz von*, *Entspricht*, den *Architektur-Governance-Status* und seinen *freigegebenen Wert* für die Abdeckung sowie *Ist Instanz von*, den *SBB-Governance-Status*, den *verbotenen Wert* und den *veralteten Wert* für die Abweichung. Solange ein Teil nicht gesetzt ist, zeigt die Seite *Das Continuum-Modell ist unvollständig* mit den Namen der fehlenden Teile (und mit `metamodel:write` einen Link zur Einstellung), und die Regel, die den Teil braucht, zählt nichts. Der *veraltete Wert* ist neu in Version 1.2.0 des [Continuum-Pakets](../administration/metamodel-packages#continuum-package). Technologiediversität, die Abweichung vom technischen Referenzmodell und der Export folgen in einer späteren Version.

## Über die API

`GET /continuum/building-blocks` listet die Bausteine (`entity:read`): `kind` (`abb`, `sbb`, `pattern` oder `referenceArchitecture`), `approved` (`true` behält die Bausteine, deren Architektur-Governance-Status der freigegebene Wert des Continuum-Modells und ohne Override-Rolle lesbar ist; `422` mit `approved`, solange ein Teil nicht gesetzt ist), `level` (die ID eines Werts der Continuum-Ebene oder `none`), `q` (0 bis 100 Zeichen), `pageSize` (1 bis 200, Standard 50) und `cursor`. `POST /continuum/building-blocks` legt einen an (`entity:write`) mit `kind`, `name`, `description`, `properties` und je nach Art `refinesIds` (bis zu 50), `implementsIds` (bis zu 50), `relatedIds` (bis zu 50) oder `composedOfIds` (bis zu 100); die Antwort ist `201` mit `entityId`, `version` und `connectionIds`, und das Audit zeigt `entity.created` für die Entität und jede Verbindung mit einer Batch-ID. Ein Wert einer eingeschränkten Eigenschaft braucht eine ihrer Schreibrollen (sonst `403`). Ein Lesen über eine [Override-Rolle](../administration/property-visibility#override-roles) wird als `property-override-access` mit dem Kanal `continuum-library` auditiert.

Die Analyse hat vier Operationen, alle mit `entity:read` und ohne Audit: `GET /continuum/coverage` (die Zusammenfassung und eine Seite freigegebener ABB; `plateauId` oder `solutionId`, nie beide (`400`), `422` mit dem Parameter für ein realisiertes oder unbekanntes Plateau und eine geschlossene oder unbekannte Lösung; `coverage` `all`, `covered` oder `uncovered`; `q` bis 100 Zeichen; `sort` `name` oder `gaps`; `pageSize` 1 bis 200, Standard 50; `cursor`), `GET /continuum/coverage/{id}` (die Details eines ABB; `404` für eine Entität, die kein aktiver ABB des Bereichs ist), `GET /continuum/drift` (`status` `prohibited` oder `deprecated`, `q`, `pageSize`, `cursor`) und `GET /continuum/analysis/plateaus` (die Plateaus, die nicht realisiert sind). Ein Cursor gehört zu seiner Abfrage: Der Cursor einer anderen Abfrage, ein gefälschter oder ein zu langer (über 2000 Zeichen) wird mit `400` beantwortet.
