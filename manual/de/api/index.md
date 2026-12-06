---
title: Die API verwenden
covers:
  screens: []
  stories: []
---

# Die API verwenden

Jede Funktion von OEA steht über die REST-API zur Verfügung. Die API ist im Vertrag `api/openapi.yaml` (OpenAPI 3.1) beschrieben; die Seiten dieses Kapitels werden daraus erzeugt und listen nur die Operationen, die diese Version implementiert. Die Beschreibungen der Operationen stammen aus dem englischen Vertrag.

## Basis-URL

Alle Operationen liegen unter `/api/v1` der Instanz, zum Beispiel `https://oea.example.org/api/v1/health`.

## Authentisierung

Es gibt keinen anonymen Zugriff, abgesehen von wenigen öffentlichen Operationen (Health, Setup, Anmeldung). Die Weboberfläche verwendet eine **Sitzung**:

1. Melde dich mit `POST /auth/local/login` (lokales Systemadmin-Konto) oder über einen Identity-Provider an (`GET /auth/oidc/{providerId}/start`).
2. Die Sitzung ist das Cookie `__Host-OEA_SESSION`. Die Antwort der Anmeldung enthält ein `csrfToken`.
3. Sende das Token im Header `X-XSRF-TOKEN` mit jedem ändernden Request (`POST`, `PUT`, `PATCH`, `DELETE`).
4. Beende die Sitzung mit `POST /auth/logout`.

[Für die Administration über die API anmelden](../administration/#api-login) zeigt das mit `curl`.

Skripte und Integrationen verwenden stattdessen ein **Access-Token** eines Service-Accounts: siehe [API-Zugriff ohne Browser](./access-without-browser).

## Berechtigungen

Jede Operation nennt den Zugriff, den sie verlangt:

- **öffentlich**: ohne Anmeldung
- **jeder angemeldete Principal**: jede Sitzung; Prüfungen am Objekt selbst können dazukommen
- **Berechtigung**: die genannten Berechtigungen sind nötig; *eine der Berechtigungen* bedeutet, dass eine davon genügt; *zusätzlich …, wenn: …* nennt Berechtigungen, die ein bestimmter Request zusätzlich braucht

Berechtigungen kommen aus Rollen, siehe [Rollen und Berechtigungen](../administration/roles-and-permissions).

## Gemeinsame Ressourcen ändern: der Versions-Roundtrip {#versions}

Mehrere Personen ändern die gemeinsamen Ressourcen von OEA gleichzeitig: Plateaus, die Deltas einer Lösung, die Konfiguration eines Katalogs, die Ordner des Navigationsbaums, das Metamodell mit seinen Beschriftungen, Personen, Service-Accounts und die Einstellungen der Administration. Damit das letzte Speichern die anderen nicht stillschweigend überschreibt, hat jede solche Ressource eine **Version**. Die Version beginnt bei 1 und steigt mit jeder Änderung um eins.

1. Lies die Ressource. Die Antwort enthält die Version als `version` im Body und, wenn die Antwort genau diese Ressource ist, als Header `ETag` (`"3"`). Einige Antworten sind Listen: Die Sichtbarkeit der Eigenschaften und die Beschriftungen einer Sprache tragen die Version nur im `ETag`.
2. Sende den ändernden Request (`PUT`, `PATCH`, `DELETE` oder ein `POST`, das die Ressource ändert, etwa den Go-live eines Plateaus) mit dem Header `If-Match` und der gelesenen Version:

```bash
curl "${auth[@]}" -X PUT -H 'If-Match: "3"' -d '{"name": "Target 2027"}' "$OEA/plateaus/$PLATEAU"
```

3. Die Antwort enthält die neue Version. Hat jemand anderes die Ressource seit deinem Lesen geändert, lautet die Antwort **412** (`urn:oea:problem:stale-version`) mit der aktuellen Version in `currentVersion`; nichts ändert sich. Lies die Ressource neu, wende deine Änderung auf das Gefundene an und sende sie mit der neuen Version. Ohne den Header lautet die Antwort **428** (`urn:oea:problem:precondition-required`).

`If-Match` akzeptiert genau ein starkes `ETag` mit einer Zahl von 1 bis 2147483647 ohne führende Null. Jeder andere Wert wird mit 412 beantwortet: `*`, ein schwacher Wert (`W/"3"`), eine Liste (`"3", "4"`), ein Wert ohne Anführungszeichen, `"0"` und `"03"`. Eine Berechtigung wird vor der Version geprüft; eine fehlende Berechtigung wird daher auch mit veralteter Version mit 403 beantwortet.

Nur deine eigenen Ressourcen unter `/me/` (die Einstellungen und deine zweiten Faktoren) brauchen kein `If-Match`. Auch das Anlegen einer Ressource, etwa eines Plateaus, eines Katalogs oder eines Ordners, braucht keines.

## Fehler

Fehler werden als RFC 9457 Problem Details beantwortet (`application/problem+json`). Das Feld `type` benennt das Problem als `urn:oea:problem:<name>`, zum Beispiel `urn:oea:problem:validation-failed`; die Referenz listet die Problem-Typen pro Antwort.

- `401`: nicht angemeldet, oder die Sitzung ist beendet
- `403`: eine nötige Berechtigung fehlt; die Antwort verrät nicht, welche
- `404`: das Objekt gibt es nicht – oder du darfst es nicht sehen
- `412`: die Ressource wurde seit deinem Lesen geändert; siehe [der Versions-Roundtrip](#versions)
- `428`: der Header `If-Match` fehlt
- `413`: der Request-Body ist zu groß (siehe [Größenlimits für Requests](../administration/operations#request-size-limits))
- `422`: der Request ist wohlgeformt, aber nicht gültig

## Referenz

Die Referenz hat eine Seite pro Bereich der API; öffne sie in der Seitenleiste.
