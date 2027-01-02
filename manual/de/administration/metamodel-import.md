---
title: Metamodell-Datei importieren
covers:
  screens: []
  stories: [US-033]
---

# Metamodell-Datei importieren

Der Import liest eine Datei in das Metamodell der Instanz ein: die Datei des [Exports](./metamodel-export) einer anderen Instanz (oder derselben, für eine Wiederherstellung) oder ein Metamodell-Paket. Er zeigt vorab, was er täte, bevor er etwas schreibt, lässt dich die Einträge wählen, die übernommen werden, und importiert sie in einem Schritt. Der Import verlangt die Berechtigung `metamodel:write`. Er geht auch, solange das Metamodell [gesperrt](./metamodel-editing#lock-mode) ist: Der Import ist der Weg, ein gesperrtes Metamodell zu ändern.

## Import in der Anwendung

Wähle im Menü *Metamodell* den Eintrag *Metamodell* und den Abschnitt *Import*. Wähle eine YAML- oder JSON-Datei oder ziehe sie auf die Fläche. Die Seite liest sie sofort und zeigt die Vorschau. Eine Datei, die sich nicht lesen lässt, zeigt ihre Fehler mit der Zeile jedes Fehlers, und es wird nichts importiert.

Die Vorschau listet die Einträge nach Art: Pakete, Schichten, Kategorien, Eigenschaften, Entitätstypen, Viewpoints, Dokumentensammlungen, Ergänzungen zu Paketen, Pflichtverbindungen, Übersetzungen von Paketen und die drei Modellzuordnungen. Jeder Eintrag hat einen von vier Zuständen, ausgeschrieben und mit einem Symbol markiert:

- *Neu*: Die Instanz hat kein solches Element.
- *Geändert*: Die Instanz hat das Element, und die Datei weicht ab. Der Eintrag nennt die Felder, die sich ändern.
- *Unverändert*: Die Instanz hat das Element so, wie die Datei es hat.
- *Nicht importierbar*: Der Eintrag nennt den Grund, zum Beispiel dass der Name zu einem eingebauten Typ oder zu einem Paket gehört oder dass er auf ein Element verweist, das es nicht gibt. Ein solcher Eintrag lässt sich nicht wählen.

Die neuen Einträge und die Pakete, die neu oder geändert sind, sind schon gewählt. Ein Filter zeigt nur einen Zustand, und *Alle* und *Keine* wählen eine ganze Art oder entfernen sie. Wer einen Eintrag wählt, wählt auch, was er braucht: Wählst du einen Entitätstyp, sind seine neuen Eigenschaften mitgewählt, und eine Zeile unter der Liste sagt es. Wer einen Eintrag entfernt, entfernt auch, was ihn braucht. Ein Eintrag, der einen nicht importierbaren braucht, lässt sich nicht wählen. Die Schaltfläche *N Einträge importieren* ist ausgeschaltet, solange nichts gewählt ist.

Elemente werden über ihre ID zugeordnet, und ein Element ohne Treffer mit demselben Namen gilt als dasselbe Element. Zwei Instanzen, die denselben Typ unabhängig angelegt haben, haben verschiedene IDs; der Import verbindet sie über den Namen und zeigt zuerst die geänderten Felder.

## Was ein Import ändert

Alle gewählten Einträge werden in einer Transaktion geschrieben: Entweder wird alles importiert oder nichts. Ändert jemand das Metamodell zwischen der Vorschau und dem Import, wird nicht importiert, die Seite sagt es und zeigt die neue Vorschau; deine Auswahl bleibt, soweit sie noch möglich ist.

**Eigene Inhalte** der Datei (Geltungsbereich *Organisation*) werden angelegt und geändert wie Inhalte, die du auf dem Bildschirm eingibst, und bleiben bearbeitbar. Hat die Instanz das Element schon, überschreibt der Import die Felder, die die Datei trägt. Was nur die Instanz hat, bleibt: Eine Eigenschaft, die die Instanz einem Entitätstyp hinzugefügt hat und die die Datei nicht kennt, bleibt erhalten, ebenso ein Feld, das die Datei auslässt. Erlaubte Verbindungen werden vereinigt. Der Import löscht nie eigene Inhalte; löschen geht nur auf dem Bildschirm. Nähme eine Teilauswahl einem Entitätstyp eine Eigenschaft weg, wird der ganze Import abgelehnt und nichts gespeichert; wähle dann die genannten Basistypen mit.

**Pakete** bleiben schreibgeschützt. Ein Paket, das die Instanz nicht hat, wird aus der Datei installiert. Ein Paket in einer anderen Version wird auf die Version der Datei gebracht, auch wenn diese älter ist als die installierte. Die Vorschau nennt dann, was das löscht: die Werte von Entitäten für Eigenschaften, die die ältere Version nicht hat, Viewpoints und ihre Diagramme, Zuordnungen deiner Organisation, die ein erneuter Import entfernt (siehe [Metamodell-Pakete](./metamodel-packages)), und die Schicht von Entitätstypen. Ein Paket mit solchen Verlusten verlangt eine Bestätigung, die die Zahlen nennt, und erst die Bestätigung startet den Import. Ein Paket in derselben Version ist unverändert.

Nach dem Import zeigt die Seite die Zahlen nach Art und den Stapel. Jeder Import hat eine Stapel-ID: Die Datei, ihre Pakete und ihre Entitätstypen tragen sie im Audit-Trail, und die Liste der Änderungen unter *Änderungen* lässt sich danach filtern.

## Grenzen

Die Datei darf höchstens so groß sein, wie für Importe eingestellt ist (standardmäßig 10 MB); eine größere Datei wird abgelehnt, bevor sie gelesen wird. Eine Datei hat höchstens 10 000 Einträge. Die Grenzen des Metamodells gelten nach dem Import: höchstens 20 Schichten und 50 Dokumentensammlungen (archivierte eingerechnet) je Instanz. Ein Eintrag, der eine Grenze überschritte, ist nicht importierbar.

## Import über die API

```bash
# die Vorschau: es wird nichts geschrieben
curl "${auth[@]}" -F file=@metamodel.yaml "$OEA/metamodel/import/file/preview"

# der Import der gewählten Schlüssel der Vorschau, mit ihrem Fingerabdruck
curl "${auth[@]}" -F file=@metamodel.yaml \
  -F 'entries=["metatype:3f1e7c52-0b0e-4f8e-9a40-5c0f4f2d7a11"];type=application/json' \
  -F 'fingerprint=<Fingerabdruck der Vorschau>' \
  "$OEA/metamodel/import/file"
```

Die Vorschau antwortet für jeden Eintrag mit `key`, `status`, `reason` und `requires`. Der Import braucht den `fingerprint` der Vorschau: Weicht das Metamodell oder die Datei von der Vorschau ab, antwortet er `409` (`preview-outdated`) und speichert nichts. Eine Datei oder Auswahl, die nicht gültig ist, ergibt `422` (`invalid-metamodel-file`) mit der Liste der Fehler; eine Datei über der Grenze ergibt `413`. Ein Principal ohne Person, wie das lokale Systemadmin-Konto, kann nicht importieren (`403`). Der Audit-Trail enthält `metamodel.file-imported` mit der Stapel-ID, `metamodel.package-imported` je Paket und `metamodel.metatype-imported` je Entitätstyp; ein abgelehnter Import schreibt `metamodel.file-rejected`.
