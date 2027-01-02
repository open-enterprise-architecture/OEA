---
title: Administration
covers:
  screens: []
  stories: []
---

# Administration

Abgesehen von der Metamodell-Konfiguration, der Sichtbarkeit von Eigenschaften, den Rollen, den Personen, den Service-Accounts, dem Audit-Log und den Systemeinstellungen (Diagramm-Rendering, Rechtschreibprüfung) hat die Administration in dieser Version keine Bildschirme; du administrierst die Instanz über die [API](../api/). Die Beispiele in diesem Kapitel verwenden `curl` und `jq` und halten Passwörter und Geheimnisse von der Kommandozeile fern.

- [Identity-Provider und Personen](./identity-providers): einen OpenID-Connect-Provider anbinden und Personen an ihre Identitäten binden
- [Rollen und Berechtigungen](./roles-and-permissions): die eingebauten Rollen und wie du sie über IdP-Gruppen vergibst
- [Metamodell-Pakete](./metamodel-packages): die Starterkonfiguration oder ein eigenes Metamodell importieren
- [Metamodell exportieren](./metamodel-export): das Metamodell als YAML- oder JSON-Datei herunterladen
- [Metamodell-Datei importieren](./metamodel-import): einen Export oder eine Paketdatei mit Vorschau und Auswahl der Einträge einlesen
- [Sichtbarkeit von Eigenschaften](./property-visibility): festlegen, wer die Werte jeder Eigenschaft sehen und schreiben darf
- [Vier-Augen-Genehmigung](./four-eyes-approval): einen zweiten Administrator für privilegierte Änderungen verlangen, über Anfragen entscheiden und Benachrichtigungen lesen
- [Webportal](./web-portal): festlegen, ob das Portal das Repository und die Notizen seiner Diagramme zeigt
- [Personen und ihr Zugriff](./persons): Personen anlegen, ihren Zugriff geben, zurücksetzen und beenden und alles exportieren, was über eine Person gespeichert ist
- [Service-Accounts](./service-accounts): externen Systemen mit einem ablaufenden Client-Secret Zugriff auf die API geben
- [Audit-Log lesen](./audit-log): Audit-Ereignisse filtern und lesen, was sich geändert hat, im Client und im Portal
- [Diagramm-Rendering](./diagram-rendering): die Dienste PlantUML und Draw.io in den Systemeinstellungen einschalten und testen
- [Rechtschreibprüfung](./spell-checking): den optionalen Dienst LanguageTool starten und seine URL in den Systemeinstellungen eintragen
- [Betrieb](./operations): Datenbankrollen, Größenlimits für Requests, Schlüsselrotation, Prüfung des Audit-Trails und PostgreSQL-Upgrades

## Für die Administration über die API anmelden {#api-login}

Melde dich mit dem Systemadmin-Konto an. Die Sitzung ist das Cookie `__Host-OEA_SESSION`; das CSRF-Token steht im Antwort-Body und muss jeden ändernden Request begleiten:

```bash
OEA=https://oea.example.org/api/v1
read -rs OEA_ADMIN_PASSWORD

jq -n --arg p "$OEA_ADMIN_PASSWORD" '{loginName: "admin", password: $p}' |
  curl -sS -D login.headers -o login.json -H 'Content-Type: application/json' -d @- "$OEA/auth/local/login"
SESSION=$(sed -n 's/^set-cookie: __Host-OEA_SESSION=\([^;]*\).*/\1/Ip' login.headers)
CSRF=$(jq -r .csrfToken login.json)
auth=(-sS -H "Cookie: __Host-OEA_SESSION=$SESSION" -H "X-XSRF-TOKEN: $CSRF" -H 'Content-Type: application/json')
```

Nach der Setup-Phase antwortet der Passwortschritt mit `401`, dem Problem-Typ `urn:oea:problem:second-factor-required` und einer `loginTransaction`; schließe die Anmeldung mit `POST /auth/local/login/totp` und `{"loginTransaction": "…", "code": "…"}` ab.

Das Ändern eines Providers und das Einrichten eines zweiten Faktors brauchen eine Anmeldung innerhalb der letzten 5 Minuten; melde dich erneut an, wenn die Antwort `401 reauthentication-required` lautet. Melde dich am Ende ab:

```bash
curl "${auth[@]}" -X POST "$OEA/auth/logout"
```
