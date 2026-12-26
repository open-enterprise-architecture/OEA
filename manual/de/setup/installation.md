---
title: Installation
covers:
  screens: []
  stories: []
---

# Installation

OEA besteht aus einer PostgreSQL-Datenbank, einem einmaligen Migrationsschritt und dem Backend. Das Backend liefert auch das Web-Portal aus, unter derselben Adresse und demselben Port wie die API. Die Betreiberdatei `compose.yaml` im Repository startet alle drei mit Docker Compose (oder Podman Compose). Wenn du ein eigenes PostgreSQL betreibst, folge [Eigenes PostgreSQL](#eigenes-postgresql).

## Voraussetzungen

- Docker mit Compose v2 oder Podman mit Compose
- PostgreSQL 15 oder neuer, wenn du eine eigene Datenbank verwendest (das Compose-Setup verwendet PostgreSQL 18)
- Eine Datei für den Key-Encryption-Key, lesbar für den Container-Benutzer

### Hardware-Dimensionierung

Das sind Richtwerte, geschätzt aus der Architektur; gemessene Werte folgen mit [REQ-205](https://github.com/open-enterprise-architecture/OEA/blob/main/requirements/req/REQ-205-server-memory-footprint.md). Sie decken Backend, PostgreSQL und Betriebssystem auf einem Server ab; ein selbst betriebener Identity-Provider (zum Beispiel Keycloak) braucht etwa 1 bis 1,5 GB zusätzlich.

| Größe | Repository | Gleichzeitige Nutzer | Arbeitsspeicher | CPU-Kerne | Platte für die Datenbank |
|---|---|---|---|---|---|
| Klein | bis etwa 10.000 Entitäten | einige Dutzend | 4 GB | 2 | 10 GB |
| Mittel bis groß | bis etwa 50.000 Entitäten | bis 50 | 8 GB | 4 | 20 GB |
| Sehr groß | etwa 100.000 Entitäten | 50 und mehr, mit Analysen | 16 GB | 8 | 40 GB |

- **Backend**: plane etwa 1 bis 1,5 GB ein. Das Image setzt den Java-Heap auf 75 % des Container-Speichers (`-XX:MaxRAMPercentage=75`); wenn du den Backend-Container begrenzt, gib ihm also mindestens 1,5 GB.
- **PostgreSQL**: der restliche Speicher. Setze `shared_buffers` auf etwa ein Viertel des Server-Speichers; den Rest nutzt das Betriebssystem als Datei-Cache. Jede Analyseabfrage darf bis zu 32 MB Arbeitsspeicher belegen.
- **Platte**: die Entitätsdaten bleiben klein (etwa 500 MB für 50.000 Entitäten), aber Versionshistorie und Audit-Trail wachsen mit jeder Änderung. Die Werte oben enthalten Platz für beides und für Wachstum; lege Backups auf anderem Speicher ab.

## Mit Docker Compose installieren

1. Kopiere `.env.example` nach `.env` und fülle **jeden** Wert aus. Verwende lange Zufallswerte (mindestens 16 Zeichen); bekannte Entwicklungswerte werden abgelehnt. Committe `.env` nie.

   | Variable | Zweck |
   |---|---|
   | `POSTGRES_PASSWORD` | PostgreSQL-Superuser, nur vom Provisioning-Skript beim ersten Start verwendet |
   | `OEA_OWNER_PASSWORD`, `OEA_REPORTING_OWNER_PASSWORD` | Owner-Rollen des Migrationsschritts |
   | `OEA_APP_PASSWORD` | Laufzeitrolle des Backends |
   | `OEA_AUDIT_CLEANUP_PASSWORD`, `OEA_AUDITOR_PASSWORD`, `OEA_ANALYTICS_PASSWORD` | Rollen für Audit-Aufbewahrung, Audit-Prüfung und Analytics |
   | `OEA_KEK_FILE` | Pfad der Datei mit dem Key-Encryption-Key |
   | `OEA_HTTP_BIND`, `OEA_HTTP_PORT` | optional: veröffentlichte Adresse, Standard `127.0.0.1:8080` |
   | `OEA_LOG_FORMAT` | optional: `ecs`, `logstash` oder `gelf` für JSON-Logs, Standard ist Klartext (siehe [Log-Format](../administration/operations#log-format)) |
   | `OEA_PLANTUML_BIND`, `OEA_PLANTUML_PORT`, `OEA_DRAWIO_BIND`, `OEA_DRAWIO_PORT` | optional: veröffentlichte Adressen der Diagramm-Dienste, Standard `127.0.0.1:8082` und `127.0.0.1:8081` (siehe [Diagramm-Dienste](#diagramm-dienste)) |
   | `OEA_TRUSTED_PROXIES` | optional: Adressen deiner Reverse Proxys, Standard sind Loopback und die privaten Netze (siehe [Reverse Proxy](#reverse-proxy)) |

2. Erzeuge den Key-Encryption-Key. Er verschlüsselt gespeicherte Geheimnisse (zweite Faktoren, Client-Secrets von Identity-Providern). Bewahre ihn außerhalb der Datenbank-Backups auf:

   ```bash
   head -c 32 /dev/urandom | base64 > /secure/path/oea-kek.key
   chmod 0444 /secure/path/oea-kek.key
   ```

3. Starte OEA:

   ```bash
   docker compose up -d
   ```

   Beim ersten Start führt PostgreSQL das Provisioning-Skript aus und legt die Datenbankrollen an. Danach erzeugt der Migrationsschritt das Schema, und das Backend startet.

4. Prüfe, ob die Instanz läuft:

   ```bash
   curl http://127.0.0.1:8080/api/v1/health
   ```

   Die Antwort enthält nur den Gesamtstatus `UP` oder `DOWN`. Das Web-Portal erreichst du unter `http://127.0.0.1:8080/`.

Weiter geht es mit dem [ersten Administrator](./first-administrator).

::: warning Öffentlicher Zugriff
Mach die Instanz nicht aus dem Internet erreichbar, bevor die Setup-Phase beendet ist (siehe [Erster Administrator](./first-administrator)). Stell einen Reverse Proxy mit TLS vor OEA: Das Portal braucht `https`, weil das Session-Cookie `Secure` ist und das Backend `Strict-Transport-Security` sendet. Setze die öffentliche Adresse mit `OEA_WEB_PUBLIC_URL` (`https`), bevor du einen Identity-Provider anbindest.
:::

## Diagramm-Dienste

`compose.yaml` startet außerdem die Dienste `plantuml` (ein PlantUML-Server) und `drawio` (den Draw.io-Editor), die die Diagramme der [Dokumentation einer Entität](../usage/entity-documentation) rendern und bearbeiten. Sie sind optional und werden von einer Administratorin oder einem Administrator in den Systemeinstellungen eingeschaltet; nichts ist vorkonfiguriert, und das Backend braucht dafür keine Variable. Veröffentliche `drawio` hinter deinem TLS-Proxy unter einem eigenen Host; [Diagramm-Rendering](../administration/diagram-rendering) beschreibt beide Dienste, die Einstellungen und die Tests.

Der Dienst `languagetool`, ein LanguageTool-Server für die Rechtschreibprüfung des Kapitel-Editors, gehört ebenfalls zu `compose.yaml`, aber unter dem Compose-Profil `spellcheck`: `docker compose --profile spellcheck up -d` startet ihn, und er braucht etwa 1 bis 2 GB Speicher. [Rechtschreibprüfung](../administration/spell-checking) beschreibt den Dienst und die Einstellungen.

Die Images `plantuml/plantuml-server` (der PlantUML-Server, GPL-3.0) und `jgraph/drawio` (Draw.io, Apache-2.0) werden, wie das Image `postgres`, nicht mit OEA ausgeliefert: `compose.yaml` verweist nur darauf, du ziehst und betreibst sie selbst und bist dafür verantwortlich, ihre Lizenzen einzuhalten.

## Reverse Proxy

OEA übernimmt die Adresse des Clients, das Schema und den Host aus Headern, die der Reverse Proxy setzt. Es braucht sie, um fehlgeschlagene Anmeldungen pro Client zu drosseln, die Client-Adresse im Audit-Trail festzuhalten und den `Origin` von Änderungen mit der öffentlichen Adresse zu vergleichen. Dein Proxy muss diese Header bei jeder Anfrage setzen und jeden Wert überschreiben, den der Client geschickt hat:

| Header | Wert |
|---|---|
| `X-Forwarded-For` | Adresse des Clients; anhängen, wenn der Header schon existiert |
| `X-Forwarded-Proto` | `https` |
| `X-Forwarded-Host` | öffentlicher Hostname, zum Beispiel `oea.example.org` |
| `X-Forwarded-Port` | öffentlicher Port; bei 443 weglassen |

OEA beachtet diese Header nur, wenn die Anfrage von einem vertrauten Proxy kommt. Standardmäßig vertraut es Loopback (`127.0.0.0/8`, `::1`) und den privaten Netzen (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `100.64.0.0/10`, `169.254.0.0/16`, `fc00::/7`, `fe80::/10`). Das deckt einen Proxy auf demselben Host wie das Compose-Setup ab, der über das Gateway des Compose-Netzes verbindet. Von jeder anderen Adresse werden die Header ignoriert.

Wenn Clients den Backend-Port direkt aus einem privaten Netz erreichen, schränke die Liste mit `OEA_TRUSTED_PROXIES` ein, einer kommagetrennten Liste von Adressen oder CIDR-Bereichen deiner Proxys:

```bash
OEA_TRUSTED_PROXIES=172.18.0.1/32,10.20.0.5
```

Ein ungültiger Wert verhindert den Start, und das Log nennt `OEA_TRUSTED_PROXIES`.

Eine minimale nginx-Konfiguration:

```nginx
server {
    listen 443 ssl;
    server_name oea.example.org;
    # ssl_certificate und ssl_certificate_key deines Zertifikats

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto https;
        proxy_set_header X-Forwarded-Host $host;
        proxy_set_header X-Forwarded-Port 443;
    }
}
```

### WebSocket für die Live-Zusammenarbeit

Das gemeinsame Arbeiten an einem Diagramm ([Diagramme](../usage/diagrams#collaboration)) und das gemeinsame Schreiben in einem Dokument ([Entitäten dokumentieren](../usage/entity-documentation#write-together)) laufen über WebSockets unter `/api/v1/diagrams/{id}/collaboration`, `/api/v1/entities/{id}/documentation/{collectionId}/collaboration` und `/api/v1/solutions/{id}/documents/{documentId}/collaboration`. Der Proxy muss das Upgrade durchreichen und eine ruhige Verbindung mindestens 60 Sekunden offen halten (OEA sendet jede Sekunde einen Ping):

```nginx
    location ~ ^/api/v1/(diagrams|entities|solutions)/.+/collaboration$ {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 60s;
        # und die X-Forwarded-* Header des Blocks darüber
    }
```

OEA prüft den `Origin` des Upgrades wie den einer Änderung. Fehlen die Upgrade-Header am Proxy, funktionieren die Seiten und zeigen *Die Live-Zusammenarbeit ist nicht verfügbar.* Zum Abschalten setzt du `oea.collaboration.enabled=false` (Umgebungsvariable `OEA_COLLABORATION_ENABLED=false`); die Endpunkte antworten dann mit 404, und die Kapitel von Dokumenten werden mit *Speichern* gespeichert. Eine Instanz nimmt bis zu 500 dieser Verbindungen an, Diagramme und Dokumente zusammen.

### Live-Aktualisierung {#live-updates}

Geöffnete Kataloge, Dashboards, Entitätsdetails und Portalseiten erfahren von Änderungen über einen Ereignisstrom: ein langlebiges `GET /api/v1/events/stream` pro Browser, das nur Kennungen überträgt. Der Proxy darf die Antwort nicht puffern und muss die Verbindung offen halten; das Backend sendet alle 15 Sekunden eine Kommentarzeile, ein Lese-Timeout von 60 Sekunden genügt:

```nginx
    location = /api/v1/events/stream {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_buffering off;
        proxy_read_timeout 60s;
        # und die X-Forwarded-*-Header des Blocks oben
    }
```

Das Backend sendet außerdem `X-Accel-Buffering: no`, das nginx beachtet. Ohne den Strom funktionieren die Seiten und zeigen Änderungen anderer erst nach dem Neuladen. Eine Person darf 10 Ströme gleichzeitig halten (ein Browser nutzt einen für alle seine Tabs); der 11. wird mit 429 und `Retry-After: 30` beantwortet. Die Instanz nimmt standardmäßig 1.000 Ströme an: Setze `oea.sse.max-streams` (Umgebungsvariable `OEA_SSE_MAX_STREAMS`, 1 bis 10.000; ein anderer Wert verhindert den Start); über dem Limit antwortet ein Strom mit 503 und `Retry-After: 30`. Zum Abschalten setze `oea.sse.enabled=false` (`OEA_SSE_ENABLED=false`); der Endpunkt antwortet dann mit 404. Der Browser öffnet einen Strom nur für eine angemeldete Person, und er endet mit der Sitzung.

### Anwesenheit {#presence}

Die Avatare der Personen, die dasselbe Objekt geöffnet haben, brauchen neben den Diagramm-Sitzungen einen zweiten WebSocket-Pfad: `GET /api/v1/entities/{id}/presence`, `/api/v1/catalogs/{id}/presence`, `/api/v1/views/dashboards/{id}/presence` und `/api/v1/solutions/{id}/entities/{entityId}/presence`, alle mit dem Subprotokoll `oea.presence.v1`. Reiche sie wie die Diagramm-Sitzungen mit den Upgrade-Headern durch:

```nginx
    location ~ ^/api/v1/(entities|catalogs|views/dashboards|solutions)/.+/presence$ {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 60s;
        # und die X-Forwarded-*-Header des Blocks oben
    }
```

OEA prüft den `Origin` des Upgrades und speichert nichts von der Anwesenheit. Ein Objekt nimmt 50 Teilnehmende auf (die 51. Verbindung wird mit 1013 geschlossen); die Instanz nimmt standardmäßig 1.000 Verbindungen an: Setze `oea.presence.max-connections` (Umgebungsvariable `OEA_PRESENCE_MAX_CONNECTIONS`, 1 bis 10.000; ein anderer Wert stoppt den Start). Ohne die Upgrade-Header am Proxy funktionieren die Seiten und zeigen keine Avatare. Zum Abschalten setze `oea.presence.enabled=false` (`OEA_PRESENCE_ENABLED=false`); die Endpunkte antworten dann 404.

## Eigenes PostgreSQL

Wenn du eine verwaltete Cloud-Datenbank oder einen bestehenden Cluster verwendest, führst du Provisioning und Migration selbst aus.

### Provisioning (einmalig)

Das Skript `deploy/postgres/initdb/10-oea-roles.sh` legt die sechs Datenbankrollen an, setzt ihre Passwörter, beschränkt `CONNECT` auf die Datenbank auf die OEA-Rollen und legt die Schemas mit ihren Ownern an. Du brauchst eine leere Datenbank (Standardname `oea`), eine Rolle, die Rollen anlegen darf, und `psql` 15 oder neuer:

```bash
export PGHOST=db.example.org PGPORT=5432 PGUSER=postgres PGPASSWORD=...
export OEA_DB_NAME=oea
export OEA_OWNER_PASSWORD=... OEA_REPORTING_OWNER_PASSWORD=... OEA_APP_PASSWORD=...
export OEA_AUDIT_CLEANUP_PASSWORD=... OEA_AUDITOR_PASSWORD=... OEA_ANALYTICS_PASSWORD=...
deploy/postgres/initdb/10-oea-roles.sh
```

- Das Skript liest Passwörter nur aus der Umgebung; sie erscheinen nie auf der Kommandozeile oder in der Ausgabe.
- Fehlt ein Passwort, bricht das Skript ab und nennt die fehlenden Variablen.
- Du kannst das Skript erneut ausführen: Es setzt Rollenattribute, Passwörter und Schema-Owner zurück, du kannst damit also auch Rollenpasswörter rotieren.
- Behandle jedes Passwort als Deployment-Geheimnis: Bewahre es in einem Secret Store auf, nicht in deiner Shell-History.

Die Rollen beschreibt [Betrieb](../administration/operations#datenbankrollen).

### Migration (vor jedem Start einer neuen Version)

Schemamigrationen laufen in einem einmaligen Schritt, bevor das Backend startet, nie im laufenden Backend:

```bash
java -jar oea-backend.jar migrate \
  --oea.migration.url=jdbc:postgresql://db.example.org:5432/oea \
  --oea.migration.owner.password="$OEA_OWNER_PASSWORD" \
  --oea.migration.reporting-owner.password="$OEA_REPORTING_OWNER_PASSWORD"
```

Du kannst die Einstellungen auch als Umgebungsvariablen übergeben (`OEA_MIGRATION_URL`, `OEA_MIGRATION_OWNER_PASSWORD`, `OEA_MIGRATION_REPORTINGOWNER_PASSWORD`); ohne `oea.migration.url` wird `spring.datasource.url` verwendet. Der Schritt endet bei Erfolg mit Code `0` und bei jedem Fehler mit `1`.

| Migrationsset | Läuft als | Schema-History-Tabelle |
|---|---|---|
| `db/migration` | `oea_owner` | `public.flyway_schema_history` |
| `db/migration-audit` | `oea_owner` | `audit.flyway_schema_history` |
| `db/migration-reporting` | `oea_reporting_owner` | `reporting.flyway_schema_history` |

### Backend starten

Das Backend verbindet sich mit der Laufzeitrolle `oea_app`:

```bash
SPRING_DATASOURCE_URL=jdbc:postgresql://db.example.org:5432/oea \
SPRING_DATASOURCE_USERNAME=oea_app \
SPRING_DATASOURCE_PASSWORD="$OEA_APP_PASSWORD" \
OEA_SECURITY_KEK_CURRENT=/run/secrets/oea_kek \
OEA_WEB_PUBLIC_URL=https://oea.example.org \
java -jar oea-backend.jar
```

- `OEA_WEB_PUBLIC_URL` (`oea.web.public-url`) ist die Adresse, unter der die Benutzer OEA erreichen. Du brauchst sie, sobald ein Identity-Provider aktiviert ist; sie muss `https` verwenden und darf keine Loopback-Adresse sein.
- Ist der Migrationsschritt für die aktuelle Version nicht gelaufen, startet das Backend nicht und nennt den Migrationsschritt.
- Das Backend startet nicht, wenn die Schlüsseldatei fehlt, nicht lesbar ist, nicht genau 256 Bit hat oder der Entwicklungsschlüssel des Repositorys ist.
- `OEA_DATABASE_STATEMENTTIMEOUT` (`oea.database.statement-timeout`, Standard `60s`) bricht jede Datenbankanweisung des Backends ab, die länger läuft; erlaubt sind 1 Sekunde bis 1 Stunde. Der Migrationsschritt ist nicht begrenzt.
- `OEA_CATALOG_QUERYTIMEOUT` (`oea.catalog.query-timeout`, Standard `10s`) bricht eine Katalogabfrage ab, die länger läuft; erlaubt sind 1 Sekunde bis zur Grenze für Anweisungen. Eine abgebrochene Abfrage wird mit 503 *Query took too long* beantwortet und als `catalog.query-timeout` ins Audit-Log geschrieben.
- Mit einem Wert außerhalb dieser Bereiche startet das Backend nicht und nennt die Einstellung.
