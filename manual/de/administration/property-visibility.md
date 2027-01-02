---
title: Sichtbarkeit von Eigenschaften
covers:
  screens: [SCR-032, SCR-040]
  stories: [US-075, US-076, US-098, US-124, US-125, US-126, US-127, US-128]
---

# Sichtbarkeit von Eigenschaften

Manche Eigenschaften sollen nicht alle sehen, die eine Entität lesen dürfen, etwa Investitionskosten oder eine Sicherheitseinstufung. Die Sicherheitsadministration legt für jede Eigenschaft fest, wer ihre Werte sehen und schreiben darf. Du brauchst die Rolle `security-admin` (Berechtigung `visibility:configure`); Metamodell-Administratoren können die Sichtbarkeit nicht ändern (siehe [Rollen und Berechtigungen](./roles-and-permissions)).

## Was die Sichtbarkeit bewirkt

- **Rollenbasierte** Eigenschaften werden in Katalogen, im Portal und beim Schreiben von Entitäten durchgesetzt:
  - Ohne Leserolle zeigt eine Spalte zur Eigenschaft ein Schloss und leere Zellen und lässt sich weder sortieren noch filtern.
  - Ohne Schreibrolle wird ein Batch oder eine Verbindung, die ihren Wert setzt oder entfernt, mit `403` abgelehnt.
  - Alte und neue Werte einer solchen Eigenschaft werden verschlüsselt im Audit-Log gespeichert.
- **Verbindungsbasierte** Eigenschaften werden auf denselben Kanälen pro Entität durchgesetzt:
  - Eine Person sieht und schreibt den Wert nur bei Entitäten, die über den gewählten Verbindungstyp mit dem Element verbunden sind, das mit ihrem Konto verknüpft ist, in beide Richtungen und über eine Verbindung (siehe [Der Entitätstyp von Personen](#person-metatype)).
  - In einem Katalog zeigt die Spalte den Wert in den Zeilen solcher Entitäten und in allen anderen eine leere Zelle. Sortierung und Filter behandeln die leeren Zellen wie Einträge ohne Wert, so hängt das Ergebnis nie von einem verborgenen Wert ab.
  - Ohne verknüpftes Element oder für das lokale Systemadministrator-Konto verhält sich die Spalte wie eine rollenbasierte Spalte ohne Leserolle.
  - Ein Batch oder eine Verbindung, die den Wert einer Entität außerhalb des Bereichs oder einer im selben Batch angelegten Entität setzt oder entfernt, wird mit `403` abgelehnt; lege zuerst die Verbindung an, die den Bereich festlegt.
  - Eine neue oder entfernte Verbindung dieses Typs gilt ab der nächsten Anfrage.
- **Override-Rollen** lesen jede Eigenschaft, unabhängig von ihrer Sichtbarkeit (siehe [Override-Rollen](#override-roles)). Sonst niemand: Weder `system-admin` noch `security-admin` lesen eingeschränkte Werte ohne Leserolle.

## Die Seite

Öffne *Sichtbarkeit von Eigenschaften* im Menü *Metamodell*. Die Seite listet jede Eigenschaft mit den Entitätstypen, die sie verwenden, ihrer Sichtbarkeit und ihrer Einschränkung; eingeschränkte Eigenschaften tragen das Badge *Eingeschränkt*. Filtere die Liste nach Name.

<Screenshot name="property-visibility" alt="Dialog für die Sichtbarkeit einer Eigenschaft mit Lese- und Schreibrollen" />

## Der Entitätstyp von Personen {#person-metatype}

Verbindungsbasierte Sichtbarkeit geht von dem Element aus, das eine Person im Modell darstellt, zum Beispiel einem *Business Actor*. Wähle diesen Entitätstyp in *Entitätstyp von Personen* oberhalb der Liste; *Keiner* schaltet verbindungsbasierte Sichtbarkeit für alle ab. Wählbar sind nur Entitätstypen, die keine Verbindungstypen sind, und ein hier verwendeter Entitätstyp lässt sich nicht löschen. Die Änderung wird als `visibility.person-metatype-changed` ins Audit-Log geschrieben.

Solange es verbindungsbasierte Eigenschaften gibt, aber kein Entitätstyp gesetzt ist, zeigt die Seite eine Warnung: Die Werte dieser Eigenschaften sieht niemand.

Das Konto einer Person wird auf der [Seite der Person](./persons#element) oder über die [API](./identity-providers#link-an-account-to-an-element) mit ihrem Element verknüpft. Eine Verknüpfung zählt nur, solange das Element existiert und vom gewählten Entitätstyp oder einem seiner Untertypen ist; ein Wechsel des Entitätstyps behält die Verknüpfungen, aber Verknüpfungen zu Elementen eines anderen Typs zählen nicht mehr.

## Konto-Zuordnung {#account-mapping}

Neben der manuellen Verknüpfung kann ein Konto **über eine Eigenschaft** mit seinem Personenelement verknüpft werden: dem Element, dessen Wert einer gewählten *Text*-Eigenschaft einem Attribut des Kontos entspricht. Neben dem Entitätstyp von Personen legt die *Konto-Zuordnung* die Eigenschaft (eine Texteigenschaft des Entitätstyps von Personen, etwa *Account ID* des [Organisations-Pakets](./metamodel-packages#organization-package)) und das Attribut fest: die **E-Mail-Adresse** (ohne Beachtung der Groß- und Kleinschreibung) oder das **IdP-Subject** einer Identitätsbindung des Kontos. Mitarbeiter-ID und externe Referenz folgen mit der Bereitstellung, die sie füllt. Mit *Keine Zuordnung* enden alle Verknüpfungen über die Zuordnung; manuelle Verknüpfungen bleiben.

- **Wer verknüpft wird:** ein Konto im Status `invited` oder `active` ohne manuelle Verknüpfung, wenn **genau ein** aktives Personenelement, das nicht manuell mit einem anderen Konto verknüpft ist, diesen Wert hat und kein anderes Konto dasselbe Attribut hat. Ein Wert, der mehrere Elemente oder mehrere Konten trifft, ergibt **keine Verknüpfung**; die Personenansicht zeigt dann den Konflikt (`mappingConflict` mit den Element-IDs und der Zahl der Konten). Eine manuelle Verknüpfung hat immer Vorrang, und ein von Hand verknüpftes Element, das ein anderes Konto über die Zuordnung hält, antwortet mit `409`.
- **Folgt den Daten:** Die Verknüpfungen werden im selben Schritt wie das Schreiben des Werts neu berechnet (auch bei Stapelschreibvorgängen, Diagramm-Speichern und wenn eine Lösung live geht), beim Löschen oder Wiederherstellen des Elements (auch per Kaskade), beim Hinzufügen oder Entfernen einer Identitätsbindung, bei einem Statuswechsel eines Kontos und bei einer Änderung der Zuordnung oder des Entitätstyps von Personen. Jede Änderung wird als `person.account-linked` mit `source: mapping` protokolliert (eine manuelle mit `source: manual`).
- **Verantwortlichkeiten bleiben bei den Elementen:** Ein Konto zu deaktivieren oder zu offboarden oder seine Identität zu lösen beendet nur die Verknüpfung; das Personenelement und seine *Responsible*-Verbindungen bleiben unverändert, und die Verknüpfung kehrt zurück, wenn das Konto wieder aktiv ist.
- **Die Eigenschaft muss schreibgeschützt sein:** Sie braucht den Sichtbarkeitsmodus *Rollenbasiert* (sonst `422` mit `propertyDefId`), damit nur die gewählten Rollen Werte schreiben, die Konten verknüpfen. Solange sie die Zuordnungseigenschaft ist, kann ihr Modus *Rollenbasiert* nicht verlassen (`422` mit `visibilityMode`). Die Eigenschaft zu löschen oder vom Entitätstyp von Personen zu entfernen löscht die Zuordnung und ihre Verknüpfungen.
- **Funktionstrennung:** Eine Anfrage, die **deinem eigenen** Konto eine neue Verknüpfung geben würde – deinen eigenen Wert schreiben, ein Element wiederherstellen, ein Go-live oder eine Identität an dein eigenes Konto binden –, wird mit `403` abgelehnt, als `authz.denied` mit dem Grund `self-administration` protokolliert, und nichts ändert sich. Zusammen mit dem Schreibschutz kann kein Schreibender sein eigenes Konto mit einem Element verknüpfen, das einen Geltungsbereich trägt. Ein Servicekonto mit Schreibrolle schreibt Werte für andere; wähle die Schreibrollen mit Sorgfalt.
- Die Änderung der Zuordnung wird als `visibility.person-link-mapping-changed` protokolliert. `GET` und `PUT /admin/property-visibility/person-link-mapping` lesen (`visibility:configure` oder `person:manage`) und setzen (`visibility:configure`, mit `If-Match`) sie: `{"propertyDefId": "<ID>", "accountAttribute": "idp-subject"}` oder `{"propertyDefId": null}` zum Löschen. `GET /admin/persons/{personId}` zeigt `mappedEntityId`, `linkSource` (`manual` oder `mapping`) und `mappingConflict`; die Verknüpfung, die für die Sichtbarkeit zählt, ist `entityId`, falls gesetzt, sonst `mappedEntityId`.

## Override-Rollen {#override-roles}

Ausnahmen wie eine Fehleranalyse oder eine Datenmigration verlangen manchmal, dass jemand alle eingeschränkten Werte sieht, ohne dass die Leserollen jeder Eigenschaft geändert werden. Dafür setzt die Sicherheitsadministration eine Rolle auf die Override-Liste: Öffne *Override-Rollen* im Menü *Metamodell* oder folge dem Link auf der Seite *Sichtbarkeit von Eigenschaften*.

<Screenshot name="override-roles" alt="Override-Rollen mit dem Audit-Hinweis und der Rollenauswahl" />

- Hake die Rollen an und wähle *Speichern*. Nach der Installation ist die Liste leer, und sie fasst höchstens 20 Rollen. Meist nimmst du dafür eine [eigene Rolle](./roles-and-permissions#custom-roles) wie `migration-support` und vergibst sie nur für die Dauer der Arbeit.
- Wer eine Override-Rolle hat, sieht in Katalogen und im Portal jeden Wert und kann danach sortieren und filtern, aber nur bei Entitäten, die ohnehin lesbar sind: Die Override-Rolle gibt keinen Zugriff auf Entitäten und erlaubt nicht, eingeschränkte Werte zu schreiben.
- Jede Abfrage, die einen Wert nur wegen einer Override-Rolle zeigt, schreibt einen Eintrag `property-override-access` ins Audit-Log, mit den Eigenschaften und den Entitäten, deren Werte gezeigt wurden. Ein Wert, den die Person über eine Leserolle oder eine Verbindung lesen dürfte, zählt nicht.
- Jede Änderung der Liste wird als `visibility.override-changed` mit alter und neuer Liste im Audit-Log festgehalten; fügst du eine deiner eigenen Rollen hinzu, wird die Änderung als selbstbegünstigend markiert.
- Eine Änderung gilt ab der nächsten Anfrage.

## Sichtbarkeit ändern

Klicke auf den Stift einer Eigenschaft und wähle die Sichtbarkeit:

- **Öffentlich:** Alle, die die Entität lesen dürfen, sehen den Wert. Das ist der Standard jeder Eigenschaft.
- **Rollenbasiert:** Nur Inhaber der gewählten Leserollen sehen den Wert, und nur Inhaber der gewählten Schreibrollen dürfen ihn ändern. Wähle mindestens eine Leserolle; jede Schreibrolle muss auch eine Leserolle sein. Ohne Schreibrolle darf niemand den Wert ändern.
- **Verbindungsbasiert:** Nur Personen, die über den gewählten Verbindungstyp mit der Entität verbunden sind, sehen und ändern den Wert, zum Beispiel eine Domänenarchitektin, die über *Domain Assignment* verbunden ist. Wählbar sind nur Verbindungstypen.

Der Dialog zeigt nur die Felder der gewählten Sichtbarkeit und weist auf eine fehlende Auswahl hin, bevor er speichert. Jede Änderung wird als `visibility.changed` ins Audit-Log geschrieben; eine Änderung, die eine deiner eigenen Rollen begünstigt, wird als selbstbegünstigend markiert.

Solange ein Verbindungstyp für eine verbindungsbasierte Eigenschaft verwendet wird, braucht das Anlegen von Verbindungen dieses Typs die Berechtigung `visibility-scope:assign` (Rolle `security-admin`), damit sich niemand selbst Zugriff verschafft. Ein solcher Verbindungstyp lässt sich nicht löschen.

In der Metamodell-Konfiguration tragen eingeschränkte Eigenschaften das Badge *Eingeschränkt*, und der Dialog einer Eigenschaft zeigt ihre Sichtbarkeit nur lesend (siehe [Metamodell bearbeiten](./metamodel-editing)).

## Änderungshistorie {#change-history}

Die [Änderungshistorie](../usage/change-history) einer Entität nennt die Felder, die jede Version geändert hat, nie ihre Werte. Für ein Feld, das die lesende Person nicht lesen darf, entscheidet der Abschnitt *Änderungshistorie* unter der Liste, wie es erscheint:

1. Wähle den Entitätstyp.
2. Wähle für jede Rolle *Eingeschränkt* (das Feld erscheint mit dem Badge *Eingeschränkt*) oder *Ausgeblendet* (das Feld fehlt).
3. Wähle *Speichern*. Nur die geänderten Rollen werden gespeichert; ein abgelehnter Eintrag wird in seiner Zeile markiert, und dann wird nichts gespeichert.

Ohne Einstellung zeigt jede Rolle *Eingeschränkt*. Eine Person mit mehreren Rollen sieht die offenere Einstellung: Das Feld fehlt nur, wenn jede ihrer Rollen es für den Entitätstyp ausblendet. Eine Einstellung gilt für genau einen Entitätstyp, nicht für seine Untertypen, und ein Paketimport behält sie. Jeder geänderte Eintrag wird als `visibility.history-changed` ins Audit-Log geschrieben; eine eigene Rolle wieder auf *Eingeschränkt* zu setzen wird als selbstbegünstigend markiert.

## Über die API

- `GET /admin/property-visibility` listet die Sichtbarkeit jeder Eigenschaft mit `visibilityMode`, `readRoles`, `writeRoles`, `scopingConnectionType` und den Entitätstypen in `metatypes`.
- `PUT /admin/property-visibility` ändert die aufgeführten Eigenschaften in einem Schritt, zum Beispiel:

  ```bash
  # die Version der ganzen Konfiguration ist das ETag der Liste
  ETAG=$(curl "${auth[@]}" -s -o /dev/null -D - "$OEA/admin/property-visibility" | tr -d '\r' | awk -F': ' 'tolower($1) == "etag" {print $2}')
  jq -n --arg id "$PROPERTY_ID" '[{propertyDefId: $id, visibilityMode: "role-restricted",
    readRoles: ["enterprise-architect", "auditor"], writeRoles: ["enterprise-architect"]}]' |
    curl "${auth[@]}" -X PUT -H "If-Match: $ETAG" -d @- "$OEA/admin/property-visibility"
  ```

  Die Liste ist eine Ressource mit einer Version, die nur im `ETag` der Antwort steht; `PUT` braucht sie als `If-Match`. Ein ungültiger Eintrag antwortet mit `422` und dem Feld in `invalidFields`, etwa `[0].readRoles`, und nichts wird geändert.

- `GET` und `PUT /admin/property-visibility/person-metatype` lesen und setzen den Entitätstyp von Personen, zum Beispiel `{"metatypeId": "<ID des Entitätstyps>"}`, oder `{"metatypeId": null}` für keinen. Ein Verbindungstyp oder ein unbekannter Entitätstyp antwortet mit `422` und `metatypeId` in `invalidFields`. Die Einstellung hat eine eigene `version`, die `PUT` als `If-Match` braucht.

- `GET` und `PUT /admin/property-visibility/override-roles` lesen und ersetzen die Override-Rollen, zum Beispiel `{"roles": ["migration-support"]}`. Eine unbekannte Rolle antwortet mit `422` und `roles` in `invalidFields`; mehr als 20 Rollen antworten mit `400`. Die Liste hat eine eigene `version` für `If-Match`.

- `GET` und `PUT /admin/history-visibility` lesen und ändern die Einstellungen der Änderungshistorie, zum Beispiel `{"entries": [{"roleId": "viewer", "metatypeId": "<ID des Entitätstyps>", "mode": "hide"}]}`. `show-restricted` entfernt einen Eintrag. Eine Änderung enthält 1 bis 500 Einträge; eine unbekannte Rolle, ein unbekannter Entitätstyp oder Modus antwortet mit `422` und dem Eintrag in `invalidFields`, etwa `entries[0].roleId`, und nichts wird geändert.

Alle brauchen `visibility:configure`. Jedes `PUT` dieser Seite braucht den Header `If-Match` mit der gelesenen Version (siehe [der Versions-Roundtrip](../api/#versions)); die Kontozuordnung, die Override-Rollen, der Entitätstyp von Personen, die Einstellungen der Änderungshistorie und die Liste der Eigenschaften haben je eine eigene, damit das Speichern des einen die anderen nicht ungültig macht. Hat jemand die Einstellung geändert, nachdem du die Seite geöffnet hast, sagt die Seite „Changed by someone else meanwhile“ und bietet *Reload* an; deine Eingabe bleibt stehen, bis du neu lädst.
