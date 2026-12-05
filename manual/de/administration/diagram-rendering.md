---
title: Diagramm-Rendering
covers:
  screens: [SCR-038]
  stories: []
---

# Diagramm-Rendering

Kapitel der [Dokumentation einer Entität](../usage/entity-documentation) können **PlantUML**- und **Draw.io**-Diagramme enthalten. Beide sind optionale Dienste, die als eigene Container in `compose.yaml` mitgeliefert werden: `plantuml` und `drawio`. **Nichts ist vorkonfiguriert.** Eine Administratorin oder ein Administrator schaltet jeden Dienst in den Systemeinstellungen ein. Bis dahin verlassen keine Inhalte die Instanz: PlantUML-Blöcke zeigen ihren Code mit einer Warnung, und Draw.io-Blöcke zeigen nur ihre Vorschau, ohne Editor.

Du brauchst die Berechtigung `settings:manage`, die die Rolle `system-admin` hat. Die Seite **Systemeinstellungen** (Link in der Kopfzeile, Route `/admin/settings`) enthält den Abschnitt **Diagramm-Rendering**.

::: warning Lizenzen der Dienste
`compose.yaml` verweist nur auf die Images `plantuml/plantuml-server` (der PlantUML-Server, GPL-3.0) und `jgraph/drawio` (Draw.io, Apache-2.0). OEA liefert sie nicht aus: Du ziehst und betreibst sie selbst und bist dafür verantwortlich, ihre Lizenzen einzuhalten. [THIRD-PARTY-LICENSES.md](https://github.com/open-enterprise-architecture/OEA/blob/main/THIRD-PARTY-LICENSES.md) führt sie zur Information auf.
:::

## Die beiden Dienste

| Dienst | Image | Veröffentlichte Adresse (Standard) | Erreicht durch |
|---|---|---|---|
| `plantuml` | `plantuml/plantuml-server`, per Digest festgelegt, läuft mit `PLANTUML_SECURITY_PROFILE=SANDBOX` | `127.0.0.1:8082` (zur Diagnose) | das OEA-Backend, im Compose-Netz als `http://plantuml:8080` |
| `drawio` | `jgraph/drawio`, per Digest festgelegt | `127.0.0.1:8081` | der Browser jeder Person, die ein Diagramm bearbeitet |

Die veröffentlichten Adressen änderst du mit `OEA_PLANTUML_BIND`, `OEA_PLANTUML_PORT`, `OEA_DRAWIO_BIND` und `OEA_DRAWIO_PORT` in `.env`. Die Images aktualisierst du, indem du den Digest in `compose.yaml` erhöhst; das Backend braucht dafür keine Variable.

`docker compose up -d` startet beide Dienste mit dem Rest. Willst du einen Dienst nicht, entferne ihn aus deiner Kopie von `compose.yaml` und lass seine URL leer.

### PlantUML

Das Backend sendet den Quelltext eines `plantuml`-Blocks an den PlantUML-Server und gibt das SVG zurück. Der mitgelieferte Dienst läuft mit dem Sicherheitsprofil `SANDBOX`: Er liest keine Dateien und lädt keine URLs. OEA weist außerdem jeden Quelltext zurück, der eine `!include…`- oder `!import`-Anweisung enthält.

Trage in den Einstellungen `http://plantuml:8080` als Server-URL und `plantuml` als erlaubten internen Host ein (siehe unten). Die Adresse ist privat, und einfaches `http` wird nur für einen erlaubten Host akzeptiert.

::: danger Ein externer PlantUML-Server
Du kannst die URL eines PlantUML-Servers eintragen, den du an anderer Stelle betreibst, über `https`. OEA kann nicht prüfen, wie dieser Server konfiguriert ist: Ohne das Profil `SANDBOX` könnte ein Quelltext Dateien des Servers lesen oder URLs von ihm laden. Nutze einen externen Server nur, wenn du ihn selbst mit `PLANTUML_SECURITY_PROFILE=SANDBOX` betreibst, und bedenke, dass jeder Quelltext an ihn gesendet wird.
:::

### Draw.io

Der Draw.io-**Editor** läuft in einem Frame im Browser, unter dem Origin, den du einträgst. Er braucht einen eigenen Origin, getrennt von OEA: Veröffentliche den Dienst `drawio` hinter deinem TLS-Reverse-Proxy unter einem eigenen Host, zum Beispiel `drawio.example.org`, und nicht unter einem Pfad des OEA-Hosts. Eine minimale nginx-Konfiguration:

```nginx
server {
    listen 443 ssl;
    server_name drawio.example.org;
    # ssl_certificate und ssl_certificate_key deines Zertifikats

    location / {
        proxy_pass http://127.0.0.1:8081;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto https;
    }
}
```

Trage `https://drawio.example.org` als Editor-URL ein. Einfaches `http` wird nur für `localhost`, `127.0.0.1` und `::1` akzeptiert, zum Ausprobieren auf einem Rechner.

Der Editor läuft ohne externe Dienste. Die **Vorschau** eines Diagramms braucht weder den Dienst noch eine URL: OEA zeichnet sie selbst, in einem Frame, der die Anwendung nicht erreichen kann. Formen aus den Draw.io-Bibliotheken (AWS, Azure und so weiter) werden in der Vorschau als einfache Rechtecke gezeichnet; der Editor zeigt sie richtig.

## URLs festlegen

1. Öffne **Systemeinstellungen**.
2. Trage unter **PlantUML** die **URL des PlantUML-Servers** ein. Sie ist eine absolute `https`-URL, oder `http`, wenn ihr Host ein erlaubter Host ist; sie hat keinen Benutzernamen, keine Query und kein Fragment und höchstens 2000 Zeichen. Leer lassen schaltet das Rendering aus.
3. Füge unter **Erlaubte interne Hosts** den Hostnamen jedes PlantUML-Servers mit privater Adresse hinzu, zum Beispiel `plantuml`. Höchstens 20 Hosts, jeder ein Hostname oder eine IP-Adresse ohne Schema, Port und Pfad. Ohne Eintrag weist OEA einen Server im internen Netz zurück.
4. Trage unter **Draw.io** die **URL des Draw.io-Editors** ein: ein Origin (Schema, Host und optionaler Port) ohne Pfad. Leer lassen bietet keinen Editor an.
5. Wähle **Speichern**. Hast du die Draw.io-URL geändert, lädt die Seite neu: Der Browser erlaubt Frames nur vom Editor-Origin, mit dem die Seite geladen wurde, daher übernehmen alle anderen offenen Seiten die neue URL erst beim nächsten Laden.

Jede Änderung steht im Audit-Log als `settings.diagram-rendering-changed`, mit den alten und den neuen Werten. Hat eine andere Administratorin zuerst gespeichert, wirst du gebeten, neu zu laden.

## Verbindung testen

**Verbindung testen** prüft einen Dienst, ohne zu speichern:

- Der **PlantUML**-Test läuft im Backend und rendert ein festes Diagramm unter der URL im Feld, auch wenn du sie nicht gespeichert hast. Er zeigt nie die Antwort des Servers.
- Der **Draw.io**-Test läuft in deinem Browser, der den Editor lädt: Er öffnet die gespeicherte URL in einem versteckten Frame und wartet bis zu 10 Sekunden darauf, dass sich der Editor meldet. Er ist mit *Erst speichern* gesperrt, solange das Feld eine Änderung enthält.

| Ergebnis | Bedeutung |
|---|---|
| Die Verbindung funktioniert | der Dienst hat wie erwartet geantwortet |
| Die Adresse des Servers ist nicht erlaubt | der Host löst auf eine private, Loopback- oder Metadaten-Adresse auf und ist kein erlaubter Host |
| Der Server ist nicht erreichbar | keine Verbindung |
| Der Server hat nicht rechtzeitig geantwortet | keine Antwort innerhalb von 10 Sekunden (Verbinden: 5 Sekunden) |
| Der Server hat geantwortet, aber nicht wie ein … Server | ein anderer Status als 200, eine Weiterleitung, eine Antwort, die kein SVG oder größer als 2 MB ist, oder kein `init` des Editors |
| Der Server konnte nicht sicher erreicht werden | der TLS-Handshake oder das Zertifikat des Hosts ist fehlgeschlagen |

## Regeln für die Anfragen von OEA

Jede Anfrage des Backends an den PlantUML-Server folgt den Kontrollen für ausgehende Anfragen:

- Der Hostname wird einmal aufgelöst, wenn die Anfrage gestellt wird, und die Verbindung geht nur zu den geprüften Adressen. Ein Host, der auf eine Loopback-, Link-Local-, private, Unique-Local-, CGNAT- (`100.64.0.0/10`) oder Cloud-Metadaten-Adresse auflöst, wird zurückgewiesen, es sei denn, er ist ein erlaubter Host; eine einzige nicht erlaubte Adresse weist die Anfrage zurück.
- Weiterleitungen werden nicht verfolgt.
- Die Antwort muss ein SVG von höchstens 2 MB sein, innerhalb von 10 Sekunden.
- Das SVG wird im Browser erneut bereinigt: Skripte, `foreignObject`, Event-Handler und externe Verweise werden entfernt.

## Über die API

Die Einstellungen sind `GET` und `PUT /admin/diagram-rendering` (das `PUT` braucht `If-Match` mit der Version des `ETag`), der Test ist `POST /admin/diagram-rendering/plantuml-test`. Lesende erhalten `GET /rendering/capabilities` und `POST /rendering/plantuml`. Siehe die [API-Referenz](../api/).
