---
title: Metamodell bearbeiten
covers:
  screens: [SCR-030, SCR-031]
  stories: [US-075, US-076, US-032, US-057, US-034, US-035, US-036, US-037, US-135, US-090, US-091, US-092, US-093, US-137, US-140, US-154, US-156, US-070, US-073, US-079, US-189]
---

# Metamodell bearbeiten

Neben dem Import von Paketen (siehe [Metamodell-Pakete](./metamodel-packages)) pflegst du die Entitätstypen und Eigenschaften deiner eigenen Organisation auf der Seite *Metamodell* des Webportals. Alle mit Lesezugriff (Berechtigung `entity:read`, zum Beispiel die Rolle `viewer`) sehen dort das Metamodell; Änderungen verlangen `metamodel:write` (Rolle `metamodel-admin`). Jede Änderung wird mit deinem Namen im Audit-Trail festgehalten.

## Die Seite Metamodell {#the-metamodel-page}

Wähle im Menü *Metamodell* *Metamodell*. Die Seite hat diese Bereiche:

| Bereich | Inhalt |
|---|---|
| Entitätstypen | die Liste aller Entitätstypen mit Kürzel und Herkunft und der gewählte Entitätstyp mit seinen Eigenschaften |
| Eigenschaften | alle Eigenschaften mit Datentyp, Kategorie, Werten und Grenzen |
| Kategorien | die Kategorien, die Eigenschaften gruppieren |
| Schichten | die [Architekturschichten](#layers), zu denen Entitätstypen gehören |
| Organisationsmodell | das [Organisationsmodell](#organization-model): welche Typen die Teile einer Zuordnung übernehmen |
| Lineage-Modell | das [Lineage-Modell](#lineage-model): welche Typen die Teile der Datenherkunft übernehmen |
| Continuum-Modell | das [Continuum-Modell](#continuum-model): welche Typen, Eigenschaften und Werte die Teile des Enterprise Continuum übernehmen, Muster und Referenzarchitekturen eingeschlossen |
| Dokumentensammlungen | die [Dokumentensammlungen](#document-collections) mit ihren Kapitelvorlagen |
| Viewpoints | die [Viewpoints](#viewpoints) mit ihrer Notation |
| Übersetzungen | die Namen aller Elemente pro Sprache |
| Starterpakete | die mit OEA gelieferten Pakete und ihr [Import](./metamodel-packages#starter-packages-section) (nur für die Administration) |
| Änderungen | wer das Metamodell wann geändert hat (nur für die Administration) |
| Einstellungen | der Sperrmodus und was beim erneuten Import eines Pakets mit deinen eigenen Eigenschaften geschieht (nur für die Administration) |

Die Herkunft sagt dir, was du ändern darfst: *Eigene* Inhalte gehören deiner Organisation. *Eingebaute* Inhalte sind Teil von OEA, und Inhalte eines Pakets (*Paket oea-starter-togaf-classic 1.1.0*) stammen aus einem Import. Eingebaute und importierte Inhalte sind schreibgeschützt; eigene Eigenschaften kannst du solchen Entitätstypen trotzdem hinzufügen. Auf einem schmalen Bildschirm zeigt die Seite die Liste und den gewählten Entitätstyp nacheinander.

<Screenshot name="metamodel-entity-type" alt="Seite Metamodell mit der Liste der Entitätstypen und dem gewählten Entitätstyp Security Zone mit seinen Eigenschaften" />

## Entitätstypen

Das Feld *Suchen …* über der Liste engt sie auf die Entitätstypen ein, deren Name, übersetzter Name oder Kürzel deinen Text enthält, unabhängig von Groß- und Kleinschreibung; *Nichts gefunden.* heißt, dass keiner ihn enthält. Wähle einen Entitätstyp in der Liste, um seine Eigenschaften zu sehen.

1. Wähle in *Entitätstypen* die Schaltfläche *Neu*.
2. Gib den Namen ein, ein optionales Kürzel mit bis zu 10 Zeichen, die Reihenfolge, einen optionalen Basistyp und eine optionale [Schicht](#layers).
3. Wähle *Speichern*. Der Entitätstyp erscheint in der Liste und ist sofort für Entitäten und Kataloge nutzbar.

<Screenshot name="metamodel-entity-type-new" alt="Dialog Neuer Entitätstyp mit Name, Kürzel, Reihenfolge, Basistyp und Schicht" />

- Namen sind über alle Entitätstypen eindeutig, unabhängig von Groß- und Kleinschreibung: *application component* wird abgelehnt, solange *Application Component* existiert.
- Du änderst (*Bearbeiten*) und löschst (*Löschen*) nur eigene Entitätstypen.
- Ein Entitätstyp mit Entitäten – auch gelöschten –, einer, den ein Katalog verwendet, oder einer, der Basistyp eines anderen Typs ist, lässt sich nicht löschen. Die Meldung nennt die Anzahl der Entitäten.

### Verbindungstypen {#connection-types}

Ein Verbindungstyp beschreibt gerichtete Beziehungen, die eigene Objekte sind: einen Datenfluss zwischen zwei Anwendungen mit seinem Protokoll, eine Netzwerkverbindung oder „eine Sicherheitszone enthält Technologiekomponenten“. Seine Entitäten – Verbindungen – haben immer genau eine Quelle und ein Ziel.

1. Wähle in *Entitätstypen* die Schaltfläche *Neu* und schalte *Verbindungstyp* ein. Das lässt sich später nicht ändern.
2. Wähle unter *Erlaubte Quellen* und *Erlaubte Ziele* die Entitätstypen, an denen eine Verbindung beginnen und enden darf. Lass eine Liste leer, um jeden Entitätstyp zu erlauben.
3. Wähle *Speichern*. Die Liste kennzeichnet den Typ mit *Verbindung*, und seine Detailansicht nennt die erlaubten Quellen und Ziele.

- Ein erlaubter Entitätstyp erlaubt auch seine Untertypen.
- Ein Verbindungstyp kann selbst erlaubte Quelle oder erlaubtes Ziel sein, sodass eine Verbindung an einer anderen beginnen oder enden kann (zum Beispiel ein Datenfluss, der von einem anderen abzweigt). Um den Typ selbst zu erlauben, bearbeite ihn nach dem Anlegen.
- Eine Beziehung zwischen Entitätstypen wie *enthält* ist ein Verbindungstyp. Kardinalitäten gibt es nicht.
- Der Basistyp eines Verbindungstyps ist ein Verbindungstyp, der Basistyp eines anderen Entitätstyps nicht.
- Ein Entitätstyp, der erlaubte Quelle oder erlaubtes Ziel eines Verbindungstyps ist, lässt sich nicht löschen; entferne ihn zuerst aus dem Verbindungstyp.
- Verbindungen werden über die API geschrieben, siehe [Entitäten im Batch schreiben](../usage/entities-batch#connections).

### Komposition {#composition}

Ein Verbindungstyp der Instanz kann als *Komposition* gekennzeichnet sein. Ordnet jemand im [Browser](../usage/navigation#arrange-components) eine Komponente unter eine andere ein, legt OEA dann eine Verbindung dieses Typs von den Eltern zum Kind an, wenn der Typ beide Entitätstypen erlaubt (siehe oben). Ohne gekennzeichneten Typ wird nur die Hierarchie gespeichert.

1. Öffne einen eigenen Verbindungstyp und schalte *Komposition* ein (auch beim Anlegen).
2. Wähle *Speichern*. Die Kennzeichnung zu ändern ist eine Änderung des Typs und erhöht seine Version.

Höchstens ein Verbindungstyp der Instanz ist die Komposition; einen zweiten, einen Entitätstyp oder einen Typ einer Lösungserweiterung zu kennzeichnen wird abgelehnt. Das Starterpaket bringt den Verbindungstyp *Komposition* mit, bereits gekennzeichnet und ohne Einschränkung seiner Endpunkte. Der eingebaute Entitätstyp *Ordnungshilfe* ist schreibgeschützt und hat keine Eigenschaften; er kann weder Basistyp noch erlaubte Quelle oder erlaubtes Ziel sein.

### Pflichtverbindungen {#mandatory-connections}

Manche Angaben sind eine Beziehung und kein Wert: Jede Anwendung soll zum Beispiel zu einer Domäne gehören. Domänen sind Entitäten eines eigenen Entitätstyps. Für eine solche Regel machst du die Verbindung zur Pflicht.

1. Öffne den Entitätstyp, der die Verbindung braucht, auch einen importierten, und wähle im Abschnitt *Pflichtverbindungen* die Schaltfläche *Pflichtverbindung hinzufügen*.
2. Wähle den *Verbindungstyp*. Die Liste bietet die Typen an, die diesen Entitätstyp erlauben, mit der Richtung: *ausgehend*, wenn die Entität die Quelle ist, *eingehend*, wenn sie das Ziel ist.
3. Wähle bei Bedarf den *Typ am anderen Ende*, zum Beispiel *Domäne*. *Beliebiger Typ* lässt jede Verbindung dieses Typs gelten.
4. Wähle *Speichern*.

- Die Regel gilt auch für die Untertypen und zeigt dort *Geerbt von*. Ein Untertyp des Verbindungstyps oder des Typs am anderen Ende erfüllt sie.
- Bestehende Entitäten bleiben. Eine ohne die Verbindung ist **unvollständig**: Ihre Details, ihre Form im Diagramm und das [Meldungsprotokoll](../usage/interface#message-log) nennen die fehlende Verbindung.
- Wer eine unvollständige Entität ändert, braucht die Verbindung, außer sie kommt im selben Schritt dazu. Ein Batch meldet `MANDATORY_CONNECTION_MISSING`, siehe [Entitäten im Batch schreiben](../usage/entities-batch#mandatory-connections). Füge die fehlende Verbindung im [Eigenschaftenbereich](../usage/interface#edit-in-panel) hinzu, oder zeichne sie in einem Diagramm.
- Die letzte Verbindung, die eine Regel erfüllt, lässt sich nicht löschen, und auch nicht die Entität an ihrem anderen Ende. Lege zuerst eine andere an.
- Der Verbindungstyp muss den Entitätstyp weiterhin erlauben. Ihn anders zu ändern oder einen Typ zu löschen, den eine Regel nennt, wird abgelehnt, bis du die Regel entfernst.
- Ein Entitätstyp hat höchstens 20 eigene Pflichtverbindungen.

### Basistypen

Ein Entitätstyp erbt alle Eigenschaften seines Basistyps und von dessen Basistypen. Die Detailansicht nennt den Basistyp, und geerbte Eigenschaften zeigen *Geerbt von* mit dem Basistyp. Eine Eigenschaft darf in einer Kette nur einmal vorkommen; Basistypen dürfen keinen Zyklus bilden. Pakete können einen Basistyp aus demselben Paket oder einen eingebauten Typ nennen.

Änderst du den Basistyp eines eigenen Entitätstyps, verliert er die Eigenschaften des alten Basistyps – mit ihren Werten, siehe unten – und erhält die des neuen.

## Eigenschaften

1. Wähle in *Eigenschaften* die Schaltfläche *Neu*.
2. Gib den Namen ein und wähle den Datentyp: *Text (kurz)*, *Text (lang)*, *Ganzzahl*, *Ja/Nein*, *Datum*, *URL* oder *Auswahlliste*. Je nach Typ legst du eine maximale Länge, ein Minimum und Maximum oder ein Muster (einen regulären Ausdruck) fest.
3. Bei einer Auswahlliste gibst du die Werte einzeln ein und wählst jeweils *Hinzufügen*.
4. Wähle *Speichern*.

<Screenshot name="metamodel-property-new" alt="Dialog Neue Eigenschaft vom Typ Auswahlliste mit den Werten low, medium und high" />

- OEA leitet aus dem Namen einen Speichernamen ab, zum Beispiel `trust_level`. Er wird in Berichten verwendet und ändert sich nie, auch wenn du die Eigenschaft umbenennst.
- Den Datentyp kannst du nicht mehr ändern, sobald Entitäten Werte für die Eigenschaft haben, auch in ihrer Historie.
- In einer bestehenden Auswahlliste fügst du Werte direkt im Dialog hinzu und löschst sie dort. Entitäten mit einem gelöschten Wert verlieren ihn.
- Eine Eigenschaft, die noch einem Entitätstyp zugeordnet ist, lässt sich nicht löschen. Eine Eigenschaft, die in der Historie von Entitäten vorkommt, wird stattdessen stillgelegt: Sie verschwindet aus den Listen, und ihr Name bleibt vergeben.
- *Kategorien* gruppieren Eigenschaften; eine Kategorie mit Eigenschaften lässt sich nicht löschen.
- Eine Eigenschaft, deren Werte nur manche Personen sehen dürfen, trägt das Badge *Eingeschränkt*; ihr Dialog zeigt die Sichtbarkeit nur lesend. Die Sicherheitsadministration ändert sie auf der Seite [Sichtbarkeit von Eigenschaften](./property-visibility).

## Eigenschaften Entitätstypen zuordnen

1. Wähle den Entitätstyp und dann *Eigenschaft hinzufügen*.
2. Wähle eine deiner eigenen Eigenschaften, die Notwendigkeit, das Datum, ab dem sie gilt, und einen optionalen Vorgabewert.
3. Wähle *Speichern*.

<Screenshot name="metamodel-mapping-new" alt="Dialog Eigenschaft hinzufügen mit der Eigenschaft, der Notwendigkeit Pflicht und dem Datum Gültig ab" />

- Du ordnest eigene Eigenschaften jedem Entitätstyp zu, auch importierten und eingebauten. Die Eigenschaften eines Pakets bleiben unverändert.
- Die Notwendigkeit ist *Pflicht*, *Warnung* oder *Optional*.

### Eine neue Pflicht-Eigenschaft

Eine Pflicht-Eigenschaft zuzuordnen gelingt immer, auch wenn Entitäten existieren. OEA markiert jede bestehende Entität des Typs und seiner Untertypen ohne Wert; die Bestätigung nennt ihre Anzahl. Eine markierte Entität funktioniert weiter, bis jemand sie ändert: Sie ohne den Wert zu speichern, wird abgelehnt. Setzt man den Wert, verschwindet die Markierung.

Pflicht-Eigenschaften werden nur dort geprüft, wo der Schreibende sie ändern kann. Eigenschaften mit eingeschränkter Sichtbarkeit lassen sich noch nicht schreiben und werden deshalb nie als fehlend gemeldet.

### Die Notwendigkeit ab einem Stichtag ändern

Ein Metamodell entwickelt sich: Eine Eigenschaft, die heute optional ist, kann ab einem bestimmten Datum Pflicht werden. Wähle in der Zeile der Eigenschaft *Eintrag mit Datum hinzufügen* und gib die neue Notwendigkeit und das Datum ein, ab dem sie gilt.

- Die früheren Einträge bleiben; es gilt der Eintrag mit dem spätesten Datum, das nicht nach heute liegt. Jeder Eintrag zeigt seinen Zustand: *gültig*, *künftig* oder *vergangen*. *Vergangene Einträge zeigen* listet die Einträge, die nicht mehr gelten. Ein zweiter Eintrag mit demselben Datum wird abgelehnt.
- Ein Datum in der Vergangenheit gilt sofort. Bei einem künftigen Datum markiert OEA die Entitäten ohne Wert, wenn das Datum erreicht ist – spätestens etwa zehn Minuten nach Mitternacht (UTC). Ist eine Eigenschaft nicht mehr Pflicht, verschwinden ihre Markierungen.
- Das geht auch für die Eigenschaften eines Pakets, zum Beispiel um *Status* zur Pflicht zu machen. Dein Eintrag gehört dir; das Paket bleibt unverändert. Bringt das Paket selbst einen Eintrag am selben Datum mit, gewinnt deiner.
- Einträge werden an dem Entitätstyp gemacht, der die Eigenschaft hat, nicht an seinen Untertypen.
- Um einen Eintrag zu korrigieren, entferne ihn und füge einen neuen hinzu. Einen von mehreren Einträgen einer Eigenschaft zu entfernen, löscht keine Werte.

### Eine Eigenschaft entfernen {#removing-a-property}

Deine eigenen Einträge einer Eigenschaft kannst du jederzeit entfernen (*Eintrag entfernen*).

::: warning Werte werden gelöscht
Hat der Entitätstyp die Eigenschaft danach nicht mehr und haben Entitäten des Typs oder seiner Untertypen Werte dafür, werden diese Werte gelöscht. Jede betroffene Entität erhält eine neue Version; der entfernte Wert bleibt in ihrer Historie sichtbar. Der Dialog warnt dich vorher. Einen Wert einer Auswahlliste zu löschen, wirkt genauso für die Entitäten, die diesen Wert haben.
:::

Nutzen aktive [Lösungen](../usage/solutions) die Werte, listet der Dialog sie nach deiner ersten Bestätigung, und du entscheidest für jede einzelne. Das gilt auch, wenn ein geänderter Basistyp Eigenschaften wegnimmt:

- **Auf diese Lösung anwenden:** Die Werte werden auch aus den Änderungen der Lösung entfernt. Eine Änderung, die sonst nichts ändert, wird entfernt.
- **Als Snapshot behalten:** Die Lösung behält die Eigenschaft oder den Wert der Auswahlliste bis zu ihrem Go-live. Ihre Änderungen behalten ihre Werte und können sie weiter setzen. Beim Go-live wird jeder solche Wert verworfen oder ein [offener Punkt](../usage/solutions#open-issues).

Lösungen, die auf dasselbe [Plateau](../usage/plateaus) hinarbeiten, werden gemeinsam entschieden: Der Dialog fragt einmal für das Plateau und nennt seine Lösungen. Eine Lösung ohne Plateau wird weiterhin einzeln gefragt.

Eine Eigenschaft, die eine Lösung als Snapshot behält, kann erst gelöscht werden, wenn diese Lösung live ist. Änderungen in der Erweiterung einer Lösung und Paketimporte fragen nicht nach.

## Schichten {#layers}

Architekturschichten ordnen Entitätstypen nach der Art ihres Inhalts, zum Beispiel *Geschäft*, *Daten*, *Anwendung* und *Technologie*, und Diagramme in Dashboards gruppieren danach. Der Bereich *Schichten* der Metamodell-Seite listet die Schichten der Instanz in ihrer Reihenfolge, mit Herkunft und der Anzahl der Entitätstypen, die sie haben; alle, die das Metamodell lesen dürfen, sehen sie. Ein Entitätstyp hat höchstens eine Schicht oder keine; du setzt sie im Dialog des Entitätstyps (*Schicht*), und die Liste und die Detailansicht des Entitätstyps zeigen sie.

1. Wähle in *Schichten* *Neu* und gib den Namen ein.
2. Wähle *Speichern*. Die Schicht erscheint am Ende der Liste.
3. Verschiebe eine Schicht mit den Pfeilen, benenne sie mit dem Stift um oder lösche sie mit dem Papierkorb.

- Der Name hat 1 bis 100 Zeichen und ist unabhängig von Gross- und Kleinschreibung eindeutig: *geschäft* wird abgelehnt, solange *Geschäft* existiert.
- Eine Instanz hat höchstens 20 Schichten. An der Grenze ist *Neu* abgeschaltet.
- Du änderst nur deine eigenen Schichten. Schichten eines [Pakets](./metamodel-packages#layers-in-packages) (zum Beispiel die des Starterpakets) sind schreibgeschützt, und die Entitätstypen eines Pakets ebenfalls: Um einem importierten Entitätstyp eine andere Schicht zu geben, importiere eine neue Version des Pakets.
- Eine Schicht, die ein Entitätstyp – der Instanz oder einer Lösungserweiterung – noch hat, lässt sich nicht löschen. Die Meldung nennt die Anzahl der Entitätstypen; nimm ihnen die Schicht zuerst weg.
- In einem [gesperrten](#lock-mode) Metamodell lassen sich auch Schichten nicht ändern; der Bereich bleibt lesbar.
- Schichten haben Übersetzungen wie andere Elemente: Öffne [Übersetzungen](#translating-labels) und gib den Namen pro Sprache ein.

## Viewpoints {#viewpoints}

Ein Viewpoint nennt die Entitätstypen und Verbindungstypen, die zu einer Sicht gehören, zum Beispiel „Application Landscape“ mit Anwendungen, Datenobjekten und ihren Datenflüssen, zusammen mit seiner Notation und dem Element, mit dem jeder Typ gezeichnet wird. Der Abschnitt *Viewpoints* der Metamodell-Seite listet sie in zwei Gruppen; alle, die das Metamodell lesen dürfen, sehen sie:

- **Systemdefiniert:** Viewpoints, die ein [Metamodell-Paket](./metamodel-packages#viewpoints-in-packages) installiert hat, markiert mit einem Schloss und ihrem Paket. Sie sind schreibgeschützt; nur eine neue Version ihres Pakets ändert sie.
- **Organisation:** die Viewpoints deiner Organisation.

Zum Ändern von Viewpoints brauchst du die Berechtigung `viewpoint:manage` (zum Beispiel die Rolle `enterprise-architect`); der [Sperrmodus](#lock-mode) des Metamodells gilt für sie nicht.

- *Neuer Viewpoint* fragt nach einem Namen (bis 255 Zeichen, eindeutig unabhängig von Gross- und Kleinschreibung), einer optionalen Beschreibung (bis 1000 Zeichen), mindestens einem Entitätstyp und beliebig vielen Verbindungstypen der Instanz.
- *Notation* ist *Generisch*, *ArchiMate 3*, *UML* oder *BPMN 2.0*. Viewpoints, die vor den Notationen angelegt wurden, haben *Generisch*.
- *Notationszuordnung* ist optional: Für jeden gewählten Typ wählst du ein *Element* der Notation, zum Beispiel *Application Component* von ArchiMate, und bei Bedarf eine *Farbe*. Die Liste bietet nur die Elemente der gewählten Notation, die zum Typ passen (Formen für Entitätstypen, Beziehungen für Verbindungstypen), und die generische Box oder den generischen Pfeil. Ein Typ ohne Element wird als generische Box gezeichnet, ein Verbindungstyp als generischer Pfeil. Wechselst du die Notation, werden die Elemente geleert, die nicht mehr passen.
- *„Neue Eltern?“ fragen* bestimmt, ob der [Diagrammeditor](../usage/diagrams#nested-shapes) fragt, wenn eine Form in einen Container oder aus ihm heraus verschoben wird: *Globale Einstellung* (Standard), *Fragen* oder *Nicht fragen*. Die globale Einstellung ist der Schalter *Beim Verschieben von Formen „Neue Eltern?“ fragen* im Abschnitt *Diagrammeinstellungen* über der Liste; er ist standardmäßig an. Ein Viewpoint überschreibt die globale Einstellung nur mit *Fragen* oder *Nicht fragen*. Alle, die das Metamodell lesen dürfen, sehen die globale Einstellung; sie zu ändern braucht `viewpoint:manage`, anderen wird der Schalter nicht gezeigt. Ein systemdefinierter Viewpoint übernimmt den Wert aus seinem Paket.
- *Verlauf neuer Verbindungen* bestimmt, wie eine neue Verbindung in einem [Diagramm](../usage/diagrams#connections) verläuft: *Rechtwinklig* (vorgewählt), *Direkt* oder *Gebogen*. Er legt nur den Verlauf neuer Kanten fest; bestehende Kanten behalten ihren. Ein systemdefinierter Viewpoint übernimmt den Wert aus seinem Paket, und die Liste zeigt ihn.
- *Standardgrössen* sind optional und unabhängig von der Notationszuordnung. Für jeden Entitätstyp kannst du eine *Breite* und eine *Höhe* in pt eingeben (1 bis 2000, beide oder keine), für jeden Verbindungstyp eine *Länge* in pt (1 bis 2000): der Abstand, in dem ein verbundenes neues Element von seiner Quelle platziert wird. Ein Typ ohne Grösse erhält 90 × 30 pt, ein Verbindungstyp 90 pt, egal welches Element er hat; die leeren Felder zeigen diese Werte. Wechselst du die Notation, bleiben die Grössen erhalten; entfernst du einen Typ aus dem Viewpoint, entfallen seine Grössen.
- *Bearbeiten* ändert sie. Hat jemand anderes den Viewpoint inzwischen geändert, zeigt der Dialog den [aktuellen Stand](#concurrent-changes).
- *Löschen* entfernt den Viewpoint nach einer Bestätigung. Nutzen [Diagramme](../usage/diagrams) den Viewpoint, nennt die Bestätigung, wie viele *Diagramme mit dem Viewpoint gelöscht werden*; sie werden endgültig gelöscht, auch die bereits gelöschten, und die Entitäten bleiben. Ein Viewpoint, den kein Diagramm nutzt, wird ohne diese Warnung gelöscht.
- Entfernst du einen Entitätstyp oder Verbindungstyp aus einem Viewpoint, den Diagramme nutzen, warnt der Dialog *N Diagramme betroffen – ihre Shapes entfernter Typen werden zu Konflikten*. N ist die Anzahl der Diagramme, die eine Form oder Kante eines entfernten Typs zeigen; ein Diagramm, das keine oder nur Formen gelöschter Entitäten zeigt, wird nicht gezählt, und ohne solche Diagramme gibt es keine Warnung. Die Warnung verhindert das Speichern nicht. Ihre Formen und Kanten werden zu *Konflikten*: Bis sie aus dem Diagramm entfernt werden oder der Typ wieder erlaubt wird, lässt sich das Diagramm nicht speichern (siehe [Viewpoint ändern](../usage/diagrams#change-the-viewpoint)). Über die API zählt `POST /admin/viewpoints/{id}/affected-diagrams/query` (`viewpoint:manage`) sie für die erlaubten Typen, die du in `metatypeIds` und `connectionTypeIds` vorschlägst (je höchstens 500, darüber 400); der Aufruf liest nur und antwortet `{"count": N}`.

Wird ein Entitätstyp gelöscht, verschwindet er mit seiner Zuordnung aus den Viewpoints, die ihn nannten.

Über die API liest `GET /admin/diagram-settings` die globale Einstellung `askNewParent` mit ihrer Version als `ETag` (`entity:read` oder `viewpoint:manage`), und `PUT /admin/diagram-settings` mit `If-Match` ändert sie (`viewpoint:manage`; 412 bei veralteter Version, 428 ohne). Eine Änderung steht als `diagram.settings-updated` mit altem und neuem Wert im Audit-Trail; das Schreiben des aktuellen Werts ändert nichts. Ein Viewpoint trägt `defaultRouting` (`orthogonal`, `straight` oder `curved`; ein Schreiben ohne Angabe speichert `orthogonal`, ein unbekannter Wert antwortet mit 400; eine Änderung steht unter den `fields` von `viewpoint.updated`) und `askNewParent`: `true`, `false` oder `null` für die globale Einstellung; ein Schreiben ersetzt ihn wie die anderen Felder, ein weggelassener Wert speichert also `null`. Ein Paket kann ihn je Viewpoint nennen. `GET /admin/viewpoints/notations` listet die Elemente aller Notationen mit Schlüssel (zum Beispiel `archimate:ApplicationComponent`), Notation, Bezeichnung und Art. Ein Viewpoint trägt `diagramCount` (die Zahl der Diagramme, die ihn nutzen und nicht gelöscht sind), `notation`, `mappings`, `sizes` (`metatypeId` mit `width` und `height` oder `length`, in pt) und pro erlaubtem Typ die `effectiveMappings` mit dem tatsächlich verwendeten Element und seiner wirksamen Grösse (`width`, `height` oder `length` sowie `sizeStored`, das beim Standard `false` ist). Eine Grösse der falschen Art, für einen Typ, den der Viewpoint nicht erlaubt, oder zwei Grössen für einen Typ werden mit 422 abgelehnt und nennen `sizes`; Werte ausserhalb von 1 bis 2000 ergeben 400. Eine Zuordnung, die noch `defaultWidth` oder `defaultHeight` trägt, wird angenommen, diese Felder werden ignoriert. Ein Element einer anderen Notation oder der falschen Art wird mit 422 abgelehnt und nennt `mappings`; das Ändern oder Löschen eines systemdefinierten Viewpoints wird mit 422 und dem Problemtyp `urn:oea:problem:read-only-viewpoint` abgelehnt.

### Viewpoint exportieren und importieren {#viewpoint-exchange}

Um einen Viewpoint an ein anderes Team oder eine andere OEA-Instanz weiterzugeben, exportierst du ihn als Datei und importierst die Datei dort. Für beides brauchst du die Berechtigung `viewpoint:manage`; der [Sperrmodus](#lock-mode) gilt nicht. Um viele Viewpoints auf einmal zu übertragen, nutze den [Export des ganzen Metamodells](./metamodel-export) mit den eigenen Inhalten.

**Export.** Jeder Viewpoint in der Liste, auch die aus Paketen, hat die Schaltfläche *Export* mit dem Menü *YAML* und *JSON*. Die Datei enthält genau diesen Viewpoint mit seinen Notationszuordnungen und Größen sowie Name, Art und Paket jedes Typs, den er nutzt, damit eine andere Instanz sie finden kann. Sie heißt `oea-viewpoint-<Name>-<Datum>.yaml` (oder `.json`). Der Export steht im Audit-Trail.

**Import.**

1. Wähle *Viewpoint importieren* neben *Neuer Viewpoint*, dann eine YAML- oder JSON-Datei, oder ziehe sie in den Dialog. Es wird noch nichts gespeichert.
2. Die Vorschau nennt den Viewpoint, seine Notation und die Anzahl seiner Typen und listet jeden Typ der Datei: *Gefunden*, *Über den Namen gefunden* (die Instanz hat keinen Typ mit dieser ID, aber einen mit gleichem Namen und gleicher Art) oder *Fehlt*. Stammt die Datei aus einem Metamodell-Export, verweist der Dialog auf den Reiter *Import* der Metamodell-Seite.
3. Fehlt ein Typ, nennt der Dialog alle fehlenden Typen mit ihren Paketen, und *Importieren* bleibt gesperrt. Importiere zuerst das [Metamodell-Paket](./metamodel-packages) oder die [Metamodell-Datei](./metamodel-import), die sie enthält. Ein Viewpoint wird nie teilweise importiert.
4. Gibt es keinen Viewpoint mit diesem Namen, drücke *Importieren*. Der Viewpoint erscheint in der Liste, und eine Meldung nennt ihn.
5. Gibt es einen Viewpoint mit gleicher ID oder gleichem Namen, wähle zwischen zwei Möglichkeiten; keine ist vorgewählt, und *Importieren* bleibt gesperrt, bis du wählst:
   - *Den vorhandenen Viewpoint überschreiben* übernimmt die Felder der Datei und nennt sie, zum Beispiel *Beschreibung, Entitätstypen*, sowie wie viele Diagramme bleiben. Was nur die Instanz hat, bleibt: Entitätstypen, Verbindungstypen, Zuordnungen und Größen, die die Datei nicht nennt, und alle Diagramme. Diese Möglichkeit wird nicht angeboten, wenn beide Viewpoints gleich sind oder der vorhandene aus einem Paket stammt.
   - *Unter einem anderen Namen importieren* legt einen zweiten Viewpoint an. Das Feld ist mit einem freien Namen wie *Cloud View (2)* gefüllt; der Name hat 1 bis 255 Zeichen.

Der Import legt immer einen **eigenen** Viewpoint an, den du bearbeiten und löschen kannst, auch wenn die Datei von einem Viewpoint eines Pakets stammt: Ein solcher Viewpoint braucht einen anderen Namen, weil der Name des Paket-Viewpoints vergeben ist. Der Viewpoint des Pakets bleibt unverändert. Ändert jemand anderes den Viewpoint zwischen Vorschau und *Importieren*, sagt der Dialog das und zeigt eine neue Vorschau; prüfe sie und wähle erneut. Eine Datei, die sich nicht lesen lässt, wird mit der Zeile jedes Fehlers aufgelistet (bis zu 100); eine Datei über der Größengrenze für Importe oder zu viele Anfragen ergeben eine Meldung.

Über die API lädt `GET /admin/viewpoints/{id}/export?format=yaml|json` die Datei herunter; `POST /admin/viewpoints/import/preview` (multipart, Teil `file`) liefert die Vorschau, und `POST /admin/viewpoints/import` importiert mit den Teilen `file`, `mode` (`create` oder `overwrite`), bei `create` einem optionalen `name` und bei `overwrite` `targetId` und `targetVersion` aus der Vorschau. Die Antwort ist 201 für einen neuen und 200 für einen überschriebenen Viewpoint; 422 nennt fehlende Typen (`UNKNOWN_TYPE`) oder ein ungültiges Ergebnis (`INVALID_VIEWPOINT`), 409 einen vergebenen Namen (`urn:oea:problem:viewpoint-name-taken` mit `suggestedName`) oder einen seit der Vorschau geänderten Viewpoint (`preview-outdated`). Im Audit-Trail stehen `viewpoint.exported`, `viewpoint.imported` und für einen abgelehnten Import `viewpoint.import-rejected`.

## Labels übersetzen {#translating-labels}

Benutzerinnen und Benutzer sehen die Namen von Entitätstypen, Kategorien und Eigenschaften und die Werte von Auswahllisten in der Sprache ihrer Benutzeroberfläche (siehe [Dein Profil](../usage/login#your-profile)).

1. Öffne *Übersetzungen* und wähle die Sprache: Deutsch, Englisch, Französisch oder Italienisch.
2. Gib die Übersetzungen ein. Der Platzhalter zeigt die Übersetzung des Pakets oder den Namen.
3. Wähle *Speichern*.

<Screenshot name="metamodel-translations" alt="Bereich Übersetzungen mit dem deutschen Namen Sicherheitszone für den Entitätstyp Security Zone" />

- Du kannst jedes Element übersetzen, auch die eines Pakets. Deine Übersetzung gewinnt über die des Pakets; ohne beide sehen die Benutzer den Namen in deiner Unternehmenssprache. Ein geleertes Feld entfernt deine Übersetzung.
- Die Übersetzungen einer Sprache haben eine gemeinsame Version. Hat jemand Übersetzungen derselben Sprache gespeichert, nachdem du den Bereich geöffnet hast, sagt er „Changed by someone else meanwhile“ und bietet *Reload* an; deine Eingabe bleibt stehen, bis du neu lädst. Auch der Import eines Pakets mit Labels in einer Sprache ändert ihre Version.
- Texte haben höchstens 200 Zeichen.
- Dein Portal zeigt die neuen Namen sofort; andere offene Portale übernehmen sie innerhalb von fünf Minuten, ohne neu zu laden.

## Organisationsmodell {#organization-model}

Der Abschnitt *Organisationsmodell* sagt, welche Entitätstypen in [Zuordnungen](../usage/diagrams#assignments) welche Rolle spielen: die Objektteile *Organisationseinheit*, *Rolle* und *Person* und die Verbindungsteile *gehört zu*, *übernimmt Rolle* und *verantwortlich*. Alle, die das Metamodell lesen, sehen sie; wer `metamodel:write` hat, wählt je Teil einen Typ (oder *Nicht gesetzt*) und wählt *Speichern*, das alle sechs Teile mit der gelesenen Version schreibt. Ein gesperrtes Metamodell bietet keine Änderung an.

- Ein Teil der ersten Art braucht einen Entitätstyp, ein Teil der zweiten Art einen Verbindungstyp; sonst nennt die Seite den Teil (`422`). Ein Verbindungsteil, dessen erlaubte Ziele seinen Objektteil und dessen Basistypen ausschließen, wird ebenfalls abgelehnt, außer seine Zielliste ist leer (sie erreicht dann jeden Typ). Die Prüfung gilt, sobald beide Teile gesetzt sind.
- Der Import des [Organisations-Pakets](./metamodel-packages#organization-package) füllt die Teile, die nicht gesetzt sind. Ohne Organisationseinheit, Rolle oder Person wird dafür keine Zuordnung angeboten, und ein fehlender Verbindungsteil blockiert die Zuordnungen dieses Teils.
- Die **Person** hier ist getrennt vom [Entitätstyp von Personen](./property-visibility#person-metatype) der Eigenschaftssichtbarkeit, der zur Sicherheitsverwaltung gehört; sind beide gesetzt und unterschiedlich, zeigt der Abschnitt einen Hinweis. Konto-Verknüpfungen nutzen den der Eigenschaftssichtbarkeit.
- Wird der Entitätstyp eines Teils gelöscht, ist der Teil nicht mehr gesetzt. Jede Änderung wird als `metamodel.organization-model-updated` mit den geänderten Teilen protokolliert; `GET` und `PUT /metamodel/organization-model` lesen und setzen die Einstellung (`If-Match` mit der Version; `412` und `428` wie bei anderen Einstellungen, `403` mit `urn:oea:problem:metamodel-locked` in einem gesperrten Metamodell).

## Lineage-Modell {#lineage-model}

Der Abschnitt *Lineage-Modell* neben dem Organisationsmodell sagt, welche Typen in der [Datenherkunft](../usage/data-lineage) welche Rolle spielen: der Entitätstyp des *Datenobjekts* und die Verbindungstypen von *Datenfluss*, *transportiert Daten*, *Dateneingabe* und *Datenausgabe*. Alle, die das Metamodell lesen, sehen sie; wer `metamodel:write` hat, wählt je Teil einen Typ (oder *Nicht gesetzt*) und wählt *Speichern*, das alle fünf Teile mit der gelesenen Version schreibt. Ein gesperrtes Metamodell bietet keine Änderung an.

- Das Datenobjekt braucht einen Entitätstyp, die anderen Teile einen Verbindungstyp; sonst nennt die Seite den Teil (`422`). *Transportiert Daten* muss den Datenfluss als Quelle und das Datenobjekt als Ziel erlauben, *Dateneingabe* das Datenobjekt als Quelle und *Datenausgabe* das Datenobjekt als Ziel, jeweils außer seine Liste ist leer (sie erreicht dann jeden Typ); Basistypen zählen. Die Prüfung gilt, sobald beide Teile gesetzt sind.
- Der Import des TOGAF-Pakets 1.5.0 füllt Datenobjekt, Datenfluss und transportiert Daten, der Import des BPMN-Pakets 1.2.0 Dateneingabe und Datenausgabe, jeweils nur Teile, die nicht gesetzt sind. Ein Teil, den du auf einen eigenen Typ gesetzt hast, bleibt. Die Lineage-Abfrage braucht Datenobjekt, Datenfluss und transportiert Daten (sonst `422 LINEAGE_MODEL_INCOMPLETE`); ohne Dateneingabe oder Datenausgabe liefert sie keine Leser oder keine Schreiber.
- Wird der Entitätstyp eines Teils gelöscht, ist der Teil nicht mehr gesetzt. Jede Änderung wird als `metamodel.lineage-model-updated` mit den geänderten Teilen protokolliert; `GET` und `PUT /metamodel/lineage-model` lesen und setzen die Einstellung (`If-Match` mit der Version; `412` und `428` wie bei anderen Einstellungen, `403` mit `urn:oea:problem:metamodel-locked` in einem gesperrten Metamodell).

## Continuum-Modell {#continuum-model}

Der Abschnitt *Continuum-Modell* sagt, welche Typen, Eigenschaften und Werte im [Enterprise Continuum](../usage/continuum) welche Rolle spielen: die Entitätstypen des *Architektur-Bausteins* (ABB), des *Lösungs-Bausteins* (SBB), des *Musters* und der *Referenzarchitektur*, die Verbindungstypen *verfeinert*, *implementiert*, *ist Instanz von*, *entspricht*, *besteht aus* und *verwandt mit*, die Aufzählungs-Eigenschaften *Continuum-Ebene*, *SBB-Governance-Status* und *Architektur-Governance-Status*, die Text-Eigenschaften *Branche* und *Problem* und die Werte, die die *Ebene „Branche“*, einen *verbotenen* SBB, einen *veralteten* SBB und eine *freigegebene* Architektur bedeuten. Die Seite gruppiert die sechsundzwanzig Teile als *Bausteine und Verbindungen*, *Muster und Referenzarchitekturen*, *Governance* und *Technical Reference Model* (der Typ *TRM-Kategorie*, die Verbindungen *klassifiziert in*, *bevorzugter Standard*, *akzeptierte Alternative* und *auslaufende Option*, die Texteigenschaft *Bewertungskriterien* und die Datumseigenschaft *zuletzt geprüft*). Alle, die das Metamodell lesen, sehen sie; wer `metamodel:write` hat, wählt je Teil einen Typ, eine Eigenschaft oder einen Wert (oder *Nicht festgelegt*) und wählt *Speichern*, das alle sechsundzwanzig Teile mit der gelesenen Version schreibt. Ein gesperrtes Metamodell bietet keine Änderung an.

- ABB, SBB, Muster und Referenzarchitektur brauchen vier verschiedene Entitätstypen (ein wiederholter wird mit dem späteren Teil abgelehnt), die sechs Verbindungen Verbindungstypen, Continuum-Ebene, SBB-Governance-Status und Architektur-Governance-Status Aufzählungs-Eigenschaften, Branche und Problem eine Text-Eigenschaft; sonst nennt die Seite den Teil (`422`). Ein Wertteil braucht seine Eigenschaft: Die Ebene „Branche“ ist ein Wert der Continuum-Ebene, der verbotene und der veraltete Wert zwei verschiedene Werte des SBB-Governance-Status (derselbe Wert für beide wird mit dem veralteten Wert abgelehnt) und der freigegebene Wert ein Wert des Architektur-Governance-Status. Der freigegebene Wert entscheidet, welche Referenzarchitekturen als [Vorlage eines Plateaus](../usage/plateaus#blueprint) gewählt werden können, und welche ABB die [Konformitätsanalyse](../usage/continuum#conformance-analysis) zählt; der verbotene und der veraltete Wert entscheiden, welche SBB als Abweichung von Standards zählen. Eine Wertauswahl bietet nur die Werte der darüber gewählten Eigenschaft an und wird geleert, wenn sich diese Eigenschaft ändert.
- Der Import des [Continuum-Pakets](./metamodel-packages#continuum-package) füllt die Teile, die nicht gesetzt sind. Ein Teil, den du auf einen eigenen Typ oder eine eigene Eigenschaft gesetzt hast, bleibt; ein Wert des Pakets wird nur gefüllt, wenn sein Eigenschaftsteil die Eigenschaft des Werts nennt. Die Bibliothek braucht die Typen der Bausteine und die Continuum-Ebene; die [Regeln](../usage/continuum#refinement) lesen *verfeinert*, die Continuum-Ebene, die Ebene „Branche“, die Branche, das Muster und das Problem, und ein Teil, der nicht gesetzt ist, schaltet seine Regel aus.
- Die TRM-Kategorie braucht einen Entitätstyp, der sich von den vier Baustein-Typen unterscheidet, *klassifiziert in* einen Verbindungstyp von jedem Element zu ihr, die drei Standard-Verbindungen Verbindungstypen von ihr zum SBB, *Bewertungskriterien* eine Texteigenschaft und *zuletzt geprüft* eine Datumseigenschaft. Das [Technical Reference Model](../usage/continuum#trm) braucht alle sieben; solange einer nicht gesetzt ist, melden seine Seite und seine Operationen `CONTINUUM_MODEL_INCOMPLETE`, und der Abweichungshinweis ist aus.
- Wird ein Typ, eine Eigenschaft oder ein Wert eines Teils gelöscht, ist der Teil nicht mehr gesetzt (ein Wert geht auch verloren, wenn seine Eigenschaft gelöscht wird). Jede Änderung wird als `metamodel.continuum-model-updated` mit den geänderten Teilen auditiert; `GET` und `PUT /metamodel/continuum-model` lesen und setzen die Einstellung (`If-Match` mit der Version; `412` und `428` wie bei anderen Einstellungen, `403` mit `urn:oea:problem:metamodel-locked` in einem gesperrten Metamodell).

## Dokumentensammlungen {#document-collections}

Eine Dokumentensammlung ist ein Dokumentationstyp: eine geordnete Liste von Kapitelvorlagen, die für die zugeordneten Entitätstypen angeboten wird, zum Beispiel die Kapitel von *Arc42* für Anwendungskomponenten. Der Abschnitt *Dokumentensammlungen* listet sie nach Name mit der Zahl der Kapitel und den Entitätstypen, für die sie angeboten werden; alle, die das Metamodell lesen dürfen, sehen sie. Die Dokumentation einer Entität selbst folgt mit einem späteren Release.

1. Wähle in *Dokumentensammlungen* *Neu*.
2. Gib einen Namen und eine optionale Beschreibung ein, wähle die Entitätstypen, für die die Sammlung angeboten wird, und füge die Kapitel hinzu. Jedes Kapitel hat einen Titel, eine *ID* (aus dem Titel abgeleitet, bis du sie änderst) und eine *Leitfrage*, die der Autorin oder dem Autor als Hinweis angezeigt wird.
3. Wähle *Speichern*.

- Name und Beschreibung: Der Name hat 1 bis 200 Zeichen und ist unabhängig von Groß- und Kleinschreibung eindeutig; die Beschreibung hat bis zu 2000.
- Entitätstypen: bis zu 200. Eine Sammlung wird auch für die Untertypen ihrer Entitätstypen angeboten. Ohne Auswahl wird sie für keinen Entitätstyp angeboten; Verbindungstypen lassen sich nicht wählen.
- Kapitel: bis zu 100. Die ID besteht aus Kleinbuchstaben und Ziffern, getrennt durch einzelne Bindestriche (zum Beispiel `building-blocks`), hat 1 bis 60 Zeichen und ist in der Sammlung eindeutig; der Titel hat 1 bis 200 Zeichen, die Leitfrage bis zu 2000. Ändere die Reihenfolge durch Ziehen eines Kapitels, mit den Pfeilen oder mit Alt+Pfeil hoch und Alt+Pfeil runter auf einem Kapitel. Ein Kapitel behält seine Identität, solange seine ID bleibt; wer die ID ändert, entfernt das Kapitel und fügt ein neues hinzu.
- Eine Instanz hat höchstens 50 Dokumentensammlungen, archivierte eingeschlossen.
- Änderungen folgen dem [Sperrmodus](#lock-mode) und brauchen die Berechtigung `metamodel:write`; in einem gesperrten Metamodell und für Lesende ist der Abschnitt schreibgeschützt. Hat jemand anderes die Sammlung inzwischen geändert, zeigt der Dialog den [aktuellen Stand](#concurrent-changes).

### Standard-Arc42 importieren {#arc42}

*Standard-Arc42 importieren* legt eine bearbeitbare Kopie namens *Arc42 Architektur* mit den zwölf Kapiteln der Struktur von [arc42](https://arc42.org) an, von *Einführung und Ziele* bis *Glossar*. Ein zweiter Import heißt *Arc42 Architektur (2)*, ein dritter *(3)*. Die Kopie ist keinem Entitätstyp zugeordnet, damit sie nicht für alle Typen auf einmal erscheint; ordne sie im Dialog zu. Die Kapitelnamen sind die von arc42; die Leitfragen hat OEA selbst geschrieben, es sind nicht die Hilfetexte von arc42. Die Struktur folgt arc42 (arc42.org), das in der Beschreibung der Kopie als Quelle genannt wird.

### Texte in mehreren Sprachen {#document-collection-languages}

Eine Sammlung behält ihre Texte in der Sprache der Oberfläche, in der sie angelegt oder importiert wurde. Bearbeitest du sie mit der Oberfläche in einer anderen Sprache, werden die Änderungen an Name, Beschreibung, Kapiteltiteln und Leitfragen als Übersetzungen für diese Sprache gespeichert, und die Texte der ersten Sprache bleiben, wie sie sind; der Dialog weist darauf hin. Ein Text, den du gleich dem Original eingibst, oder eine leere Beschreibung oder Leitfrage entfernt die Übersetzung. Eine importierte Arc42-Sammlung hat englische und deutsche Texte, sodass alle sie in ihrer Sprache lesen. Der Name ist nur unter den Originalnamen eindeutig.

### Archivieren und löschen {#archiving-collections}

Eine Sammlung ohne Dokumentation lässt sich mit *Löschen* entfernen; ihre Kapitel, Zuordnung und Übersetzungen gehen mit. Eine Sammlung, zu der Entitäten schon Dokumentation haben, lässt sich nicht löschen: *Löschen* ist abgeschaltet, und die Zeile nennt, wie viele Entitäten Dokumentation haben. Nutze stattdessen *Archivieren*. Eine archivierte Sammlung ist schreibgeschützt, wird für keinen Entitätstyp mehr angeboten und nur mit *Archivierte anzeigen* aufgelistet; ihre vorhandene Dokumentation bleibt lesbar. *Wiederherstellen* macht sie wieder aktiv. Eine archivierte Sammlung zählt zum Limit von 50 und behält ihren Namen.

Über die API listet `GET /metamodel/document-collections` die Sammlungen nach Name (`entity:read` oder `metamodel:write`); `locale` (`de`, `en`, `fr`, `it`) liefert die Texte dieser Sprache, `includeArchived=true` nimmt archivierte Sammlungen hinzu, und `metatypeId` behält die für diesen Entitätstyp oder einen seiner Basistypen angebotenen (nie archivierte). Jede Sammlung trägt ihre `chapters` in Reihenfolge, ihre `metatypes`, `baseLocale`, `documentedEntityCount`, `archived`, `archivedAt` und `version`, die auch der `ETag` ist. `POST` legt eine an; `PUT /metamodel/document-collections/{id}` schreibt die ganze Sammlung mit `If-Match` und der `locale` der Texte; `DELETE` braucht `If-Match`; `POST …/{id}/archive` und `…/{id}/unarchive` brauchen ebenfalls `If-Match`. `GET /metamodel/document-collection-templates` listet die mitgelieferten Vorlagen, und `POST /metamodel/document-collection-templates/arc42/import` mit `{"locale": "de"}` importiert eine (`metamodel:write`). Die Antworten sind `409` mit `name-taken`, `409` mit `conflict` für die Änderung einer archivierten Sammlung und für doppeltes Archivieren, `422` mit `metatypeIds`, `chapters/{index}/chapterId` oder `documentedEntityCount`, `428` und `412` für die Version, `403` mit `urn:oea:problem:metamodel-locked` in einem gesperrten Metamodell und `404` für eine unbekannte Vorlage. Die Audit-Ereignisse sind `metamodel.document-collection-created`, `-updated`, `-deleted`, `-archived` und `-unarchived`, aufgelistet von `GET /metamodel/changes?kind=document-collection`.

## Das Metamodell sperren {#lock-mode}

Pflegt deine Organisation ihr Metamodell in einem versionierten Repository und importiert es als Paket, sperrst du das Metamodell, damit niemand es von Hand ändert:

1. Schalte in *Einstellungen* *Metamodell sperren (Änderungen nur per Paketimport)* ein.
2. Solange das Metamodell gesperrt ist, zeigt jeder Bereich den Hinweis *Metamodell gesperrt*, und nichts kann angelegt, geändert oder gelöscht werden: Entitätstypen, Zuordnungen, Eigenschaften, Werte, Kategorien und Übersetzungen. Über die API wird eine solche Änderung mit `403` abgelehnt (`metamodel-locked`), unabhängig von deinen Berechtigungen.
3. Paketimporte funktionieren weiter (siehe [Metamodell-Pakete](./metamodel-packages)), ebenso die Einstellungen für den erneuten Import, die Einstellung der parallelen Änderungen und die Einstellung der Erwähnungen vor dem Go-live.

Zum Entsperren schaltest du die Einstellung wieder aus. Nur die Metamodell-Administration (`metamodel:write`) schaltet den Sperrmodus, und jedes Umschalten wird im Audit-Trail festgehalten (`metamodel.edit-mode-changed`).

## Eigene Eigenschaften beim erneuten Import eines Pakets

Wird ein Paket erneut importiert, ersetzt es seine eigenen Eigenschaften an seinen Entitätstypen. Ob deine eigenen Eigenschaften und Einträge an diesen Typen bleiben, hängt von deiner Arbeitsweise ab, deshalb stellst du es ein:

- **Global** in *Einstellungen*: *Eigene Eigenschaften behalten* (Vorgabe) oder *Eigene Eigenschaften entfernen*.
- **Pro Entitätstyp** in der Detailansicht unter *Erneuter Import von Paketen*: *Wie der Basistyp* (Vorgabe), *Eigene Eigenschaften behalten* oder *Eigene Eigenschaften entfernen*. *Wie der Basistyp* übernimmt die Einstellung des Basistyps; am Anfang der Kette gilt die globale Einstellung. *Gilt* zeigt die wirksame Einstellung.

Entfernen beim erneuten Import löscht die Werte wie oben beschrieben.

## Parallele Änderungen in der Ausgangslage {#parallel-changes}

Ändern mehrere Lösungen dieselbe Entität, warnen die Lösungen ihre Architektinnen und Architekten (siehe [Lösungen](../usage/solutions#parallel-changes)). Zusätzlich kann die Ausgangslage einer Lösung Entitäten markieren, die eine andere aktive Lösung ändert, noch bevor etwas erfasst ist. Diese Markierung schaltest du pro Entitätstyp ein: in seiner Detailansicht unter *Parallele Änderungen* mit *Parallele Änderungen in der Ausgangslage zeigen*.

- Sie ist für jeden Entitätstyp aus, bis du sie einschaltest, auch für neue und importierte.
- Sie funktioniert auch für eingebaute und importierte Entitätstypen und bei gesperrtem Metamodell. Ein erneuter Import des Pakets behält sie.
- Ein Subtyp hat seine eigene Einstellung; er folgt nicht seinem Basistyp.
- Sie wirkt nur auf die Markierung in der Ausgangslage; die Warnungen an den Änderungen selbst erscheinen immer.

## Erwähnungen vor dem Go-live {#mention-before-go-live}

In der Dokumentation einer Entität erwähnt `[[` andere Entitäten (siehe [Entitäten dokumentieren](../usage/entity-documentation#eine-andere-entitat-erwahnen)). In der Dokumentation einer Lösung bietet die Liste auch die Entitäten an, die die Lösung vorschlägt, wenn ihr Entitätstyp es erlaubt. Das schaltest du pro Elementtyp ein: in seiner Detailansicht unter *Erwähnungen* mit *Vor dem Go-live erwähnbar*.

- Sie ist für jeden Entitätstyp aus, bis du sie einschaltest, auch für neue und importierte. Schalte sie zum Beispiel für einen Planungstyp wie *Logische Anwendung* ein und lass sie für *Anwendung* aus; eine Entität eines anderen Typs kann erwähnt werden, sobald die Lösung in Betrieb ist.
- Sie gibt es nur für Elementtypen; ein Verbindungstyp hat diese Einstellung nicht (`422` über die API).
- Sie funktioniert auch für eingebaute und importierte Entitätstypen und bei gesperrtem Metamodell.
- Ein Paket kann die Einstellung an einem Elementtyp mitbringen (`mentionableBeforeGoLive`): Der erste Import setzt sie, ein erneuter Import behält deine Wahl.
- Ein Subtyp hat seine eigene Einstellung; er folgt nicht seinem Basistyp.
- Schaltest du sie aus, verschwinden die vorgeschlagenen Entitäten des Typs aus der Liste; bereits geschriebene Erwähnungen funktionieren weiter.
- Jede Änderung erhöht die Version des Entitätstyps und wird im Audit festgehalten (`metamodel.metatype-mention-before-go-live-changed`).

## Änderungen nachvollziehen {#tracing-changes}

Jede Änderung des Metamodells wird zusammen mit der Änderung selbst im Audit-Trail festgehalten: Lässt sich der Eintrag nicht schreiben, wird auch die Änderung nicht gemacht. Die Metamodell-Administration liest diese Einträge im Bereich *Änderungen*:

- Jede Zeile zeigt die Zeit, die Person, die Art der Änderung (zum Beispiel *Entitätstyp gelöscht*), das Element und Details wie die geänderten Felder oder das importierte Paket. *System* kennzeichnet Änderungen, die OEA selbst gemacht hat, zum Beispiel eine Zuordnung, die an ihrem Datum wirksam wird.
- Filtere nach Art, nach Person und mit *Von* und *Bis* nach Zeitraum.
- Die Änderungen eines Paketimports gehören zu einem Import-Batch. Wähle in einer Zeile *Import-Batch*, um den ganzen Import aufzulisten; der Chip *Import-Batch …* über der Liste nennt den Filter, und sein × (*Alle Änderungen zeigen*) entfernt ihn.
- *Mehr laden* zeigt ältere Änderungen.

Der Bereich listet nur Änderungen des Metamodells. Das ganze Audit-Log verlangt die Berechtigung `audit:read`.

## Wenn jemand anderes etwas geändert hat {#concurrent-changes}

Zwei Administratorinnen oder Administratoren können dasselbe Element öffnen. Hat jemand anderes es gespeichert, nachdem du es geöffnet hast, überschreibt OEA diese Änderung nicht stillschweigend: Der Dialog warnt *Inzwischen von jemand anderem geändert* und zeigt den aktuellen Stand. Du entscheidest:

- *Mit meiner Eingabe überschreiben* speichert deine Eingabe über die andere Änderung.
- *Meine Eingabe verwerfen* schließt den Dialog; du siehst den aktuellen Stand.

Dasselbe gilt, wenn du ein Element löschst, das inzwischen geändert wurde.

## Das Metamodell per Skript bearbeiten {#scripting}

Alles auf der Seite gibt es auch über die API, zum Beispiel für Skripte, die eine Instanz einrichten:

```bash
curl "${auth[@]}" -X POST "$OEA/metamodel/metatypes" -H 'Content-Type: application/json' \
  -d '{"name": "SecurityZone", "abbreviation": "SZ", "configId": "00000000-0000-0000-0000-000000000001"}'
curl "${auth[@]}" -X POST "$OEA/metamodel/property-definitions" -H 'Content-Type: application/json' \
  -d '{"name": "Trust Level", "dataType": "enum"}'
curl "${auth[@]}" -X POST "$OEA/metamodel/property-definitions/$PROPERTY/enum-values" \
  -H 'Content-Type: application/json' -H 'If-Match: "1"' -d '{"value": "high"}'
curl "${auth[@]}" -X POST "$OEA/metamodel/metatypes/$TYPE/property-mappings" -H 'Content-Type: application/json' -H 'If-Match: "1"' \
  -d '{"propertyDefId": "'"$PROPERTY"'", "necessity": "mandatory", "validFrom": "2027-01-01"}'
# die Version der Sprache ist das ETag der Beschriftungen
ETAG=$(curl "${auth[@]}" -s -o /dev/null -D - "$OEA/metamodel/labels/de" | tr -d '\r' | awk -F': ' 'tolower($1) == "etag" {print $2}')
curl "${auth[@]}" -X PUT "$OEA/metamodel/labels/de" -H 'Content-Type: application/json' -H "If-Match: $ETAG" \
  -d '{"labels": {"metatype.'"$TYPE"'.name": "Sicherheitszone"}}'
```

- Entitätstypen, Eigenschaften und Kategorien tragen eine `version`, die auch als `ETag` zurückkommt. Schicke sie mit `If-Match: "<version>"` zurück, wenn du ein Element, eine Zuordnung, einen Wert oder eine Einstellung für den erneuten Import änderst oder löschst: Hat jemand das Element inzwischen geändert, wird die Anfrage mit `412` abgelehnt (`stale-version`, mit `currentVersion`), und nichts ändert sich. Ohne `If-Match` wird die Anfrage mit `428` (`precondition-required`) abgelehnt, auch bei den Einstellungen für den erneuten Import und den Beschriftungen: Die Version der Beschriftungen einer Sprache ist das `ETag` von `GET /metamodel/labels/{locale}`, die globale Einstellung für den erneuten Import hat die `version` der Instanzkonfiguration (siehe [der Versions-Roundtrip](../api/#versions)).
- Ablehnungen nutzen die Problemtypen `name-taken`, `read-only-metatype`, `in-use` (mit der Anzahl der Entitäten in `count`), `conflict` und `validation-failed` (mit `invalidFields`).
- Ein Label-Schlüssel nennt das Element über seine Kennung: `metatype.{id}.name`, `property-category.{id}.name`, `property-def.{id}.label`, `enum-value.{id}.label` oder `architecture-layer.{id}.name`; ein leerer Text entfernt dein Label, und ein unbekannter Schlüssel lehnt die ganze Änderung ab.
- Verbindungstypen werden mit `"isConnection": true` und den Listen `allowedSourceMetatypeIds` und `allowedTargetMetatypeIds` angelegt; `GET /metamodel/allowed-connections?sourceMetatypeId=…&targetMetatypeId=…` beantwortet, welche Verbindungstypen zwei Entitätstypen in welcher Richtung verbinden dürfen.
- `GET /metamodel/metatypes/{id}/property-mappings?includeHistory=true` listet alle Einträge der Zuordnungen mit ihrem `state`. Die Einstellungen für den erneuten Import sind `PUT /metamodel/settings/reimport-policy` und `PUT /metamodel/metatypes/{id}/reimport-policy`. `PUT /metamodel/metatypes/{id}/parallel-changes` mit `{"showInBaseline": true}` und `If-Match` setzt die Markierung paralleler Änderungen; der Entitätstyp zeigt sie als `showParallelChanges`, und die Änderung wird als `metamodel.metatype-parallel-changes-changed` festgehalten. `PUT /metamodel/metatypes/{id}/mention-before-go-live` mit `{"mentionableBeforeGoLive": true}` und `If-Match` setzt die Einstellung der Erwähnungen eines Elementtyps; der Entitätstyp zeigt sie als `mentionableBeforeGoLive`, und die Änderung wird als `metamodel.metatype-mention-before-go-live-changed` festgehalten.
- Schichten: `GET /metamodel/architecture-layers` listet sie in ihrer Reihenfolge mit `metatypeCount` und `version` (Berechtigung `entity:read` oder `metamodel:write`); `POST /metamodel/architecture-layers` mit `{"name": "Business"}` legt eine am Ende an, und `PUT /metamodel/architecture-layers/{id}` mit `{"name": "Business", "sortOrder": 0}` benennt sie um und verschiebt sie. `PUT` und `DELETE` brauchen `If-Match` (`428` ohne, `412` bei einer alten Version) und antworten mit `409`: `read-only-metatype` bei einer Schicht eines Pakets, `in-use` (mit der Anzahl der Entitätstypen in `count`) bei einer Schicht, die Entitätstypen haben, und `name-taken` bei einem vergebenen Namen. Ein Name mit mehr als 100 Zeichen, ein leerer Name und die 21. Schicht ergeben `422`. Ein Entitätstyp trägt seine Schicht als `architectureLayerId` (`null` für keine) und, schreibgeschützt, `architectureLayerName`; eine unbekannte ID ergibt `422` mit `architectureLayerId`. Audit-Ereignisse: `metamodel.layer-created`, `metamodel.layer-updated` und `metamodel.layer-deleted`, aufgelistet von `GET /metamodel/changes?kind=layer`.
- Jede Änderung schreibt ein Audit-Ereignis, zum Beispiel `metamodel.metatype-updated`, `metamodel.mapping-deleted` mit der Anzahl der betroffenen Entitäten, `metamodel.mapping-effective`, wenn ein Eintrag wirksam wird, oder `metamodel.labels-changed`.
- `GET /metamodel/configurations` listet die Konfiguration der Instanz und die Erweiterungen mit ihrem `editMode`. `PUT /metamodel/configurations/{id}` mit `{"name": "Instance metamodel", "editMode": "import-only"}` und `If-Match` sperrt eine Konfiguration; `gui-and-import` entsperrt sie.

### Erweiterungen von Lösungen {#extensions}

Mit einer Erweiterung probieren Architektinnen und Architekten neue Entitätstypen für eine Lösung aus, ohne das Metamodell der Instanz zu ändern. Erweiterungen sind für die Lösungen eines späteren Releases vorbereitet und haben noch keine Seite im Portal. Sie verlangen `solution-metamodel:write`, das die Rollen `enterprise-architect` und `metamodel-admin` haben:

```bash
curl "${auth[@]}" -X POST "$OEA/metamodel/configurations" -H 'Content-Type: application/json' \
  -d '{"solutionId": "'"$SOLUTION"'", "name": "Cloud Migration 2027"}'
curl "${auth[@]}" -X POST "$OEA/metamodel/metatypes" -H 'Content-Type: application/json' \
  -d '{"name": "CloudService", "configId": "'"$EXTENSION"'", "baseMetatypeId": "'"$COMPONENT"'"}'
curl "${auth[@]}" "$OEA/metamodel/metatypes?configId=$EXTENSION"
```

- `GET /metamodel/metatypes?configId=<extension>` liefert das wirksame Metamodell: die Entitätstypen der Instanz und die der Erweiterung, jeder mit seiner `configId`. Ohne `configId` enthält die Liste nur die Entitätstypen der Instanz.
- Eine Erweiterung kann keinen Namen der Instanz verwenden und keinen Namen zweimal (`409`, `name-taken`). Ein Entitätstyp der Instanz kann keinen Namen annehmen, den eine Erweiterung verwendet. Verschiedene Erweiterungen dürfen denselben Namen verwenden.
- Basistypen und erlaubte Quellen und Ziele stammen aus der Instanz oder derselben Erweiterung. Ein Entitätstyp behält seine Konfiguration.
- Eigenschaften, Kategorien und Übersetzungen gehören zur Instanz. Den Entitätstypen einer Erweiterung ordnest du vorhandene Eigenschaften zu.
- Eine Erweiterung hat ihren eigenen Sperrmodus und bleibt deshalb bearbeitbar, während die Instanz gesperrt ist. Eine Erweiterung kannst du löschen, solange sie keine Entitätstypen hat.
- Die Entitätstypen einer Erweiterung werden noch nicht für Entitäten verwendet. Der Batch lehnt eine solche Entität mit `METATYPE_NOT_FOUND` ab.
- Audit-Ereignisse: `metamodel.configuration-created`, `metamodel.configuration-updated` und `metamodel.configuration-deleted`.

`GET /metamodel/changes` listet die Änderungen des Bereichs *Änderungen*, die neuesten zuerst, mit den Filtern `kind` (zum Beispiel `metatype`, `mapping` oder `package`), `actorRef`, `from`, `to` und `batchId` und den Parametern `page` und `pageSize` zum Blättern. `actors` nennt alle Personen, die das Metamodell geändert haben. Es verlangt `metamodel:write`.
