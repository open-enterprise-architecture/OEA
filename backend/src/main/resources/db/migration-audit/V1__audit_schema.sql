-- Audit schema (ADR-024, ADR-033 §1-§5, ADR-037; docs/data-model.puml).
-- Runs as oea_owner, the owner of schema audit.
-- Until the first go-live a change is made here; then this file is frozen and every change is a new migration (ADR-015).

CREATE TABLE audit.events (
    id              BIGSERIAL   PRIMARY KEY,
    event_type      TEXT        NOT NULL,
    event_category  TEXT        NOT NULL CHECK (event_category IN ('change', 'security', 'access', 'system')),
    severity        TEXT        NOT NULL CHECK (severity IN ('info', 'warning', 'high', 'critical')),
    outcome         TEXT        NOT NULL CHECK (outcome IN ('success', 'failure', 'denied')),
    occurred_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    source          TEXT        NOT NULL CHECK (source IN ('UI', 'API', 'Job', 'Import', 'CLI')),
    source_ip       INET,
    request_id      TEXT,
    -- Actor (pseudonymous, ADR-033 §3)
    actor_type      TEXT        NOT NULL CHECK (actor_type IN
                        ('person', 'service-account', 'system-admin-account', 'system', 'unauthenticated')),
    actor_person_id BIGINT,
    actor_admin_id  UUID,
    -- Target
    target_type     TEXT,
    target_id       TEXT,
    entity_id       INTEGER,
    entity_name     TEXT,
    details         JSONB,
    -- External integration (ADR-026, ADR-033 §7)
    agent_id        TEXT,
    agent_label     TEXT        CHECK (char_length(agent_label) <= 100),
    agent_run       TEXT,
    -- Hash chain (ADR-033 §5)
    chain_seq       BIGINT      NOT NULL UNIQUE,
    hash_version    SMALLINT    NOT NULL,
    prev_hash       BYTEA       NOT NULL CHECK (octet_length(prev_hash) = 32),
    record_hash     BYTEA       NOT NULL CHECK (octet_length(record_hash) = 32),
    CONSTRAINT events_actor_reference CHECK (
        (actor_type IN ('person', 'service-account')) = (actor_person_id IS NOT NULL)
        AND (actor_type = 'system-admin-account') = (actor_admin_id IS NOT NULL))
);

-- The metamodel changes, newest first (us-034-metamodel-changes, design D3)
CREATE INDEX events_metamodel_occurred ON audit.events (occurred_at DESC, id DESC)
    WHERE event_type LIKE 'metamodel.%';

-- Reading the audit log, latest first (us-182-read-audit-log, design D2): the whole log, by actor and
-- by event type. Filters of severity, outcome and category are applied on the first of them.
CREATE INDEX events_occurred ON audit.events (occurred_at DESC, id DESC);
CREATE INDEX events_actor_person ON audit.events (actor_person_id, occurred_at DESC, id DESC)
    WHERE actor_person_id IS NOT NULL;
CREATE INDEX events_actor_admin ON audit.events (actor_admin_id, occurred_at DESC, id DESC)
    WHERE actor_admin_id IS NOT NULL;
CREATE INDEX events_type ON audit.events (event_type, occurred_at DESC, id DESC);

CREATE TABLE audit.event_changes (
    id               BIGSERIAL PRIMARY KEY,
    event_id         BIGINT    NOT NULL REFERENCES audit.events (id),
    property_def_id  UUID,
    property_name    TEXT      NOT NULL,
    system_field     BOOLEAN   NOT NULL DEFAULT false,
    -- Values (REQ-160 AC4)
    value_protection TEXT      NOT NULL DEFAULT 'plain' CHECK (value_protection IN ('plain', 'encrypted')),
    old_value        TEXT,
    new_value        TEXT,
    old_value_enc    BYTEA,
    new_value_enc    BYTEA,
    key_id           TEXT,
    -- Hash chain
    chain_seq        BIGINT    NOT NULL UNIQUE,
    hash_version     SMALLINT  NOT NULL,
    prev_hash        BYTEA     NOT NULL CHECK (octet_length(prev_hash) = 32),
    record_hash      BYTEA     NOT NULL CHECK (octet_length(record_hash) = 32),
    CONSTRAINT event_changes_value_protection CHECK (
        (value_protection = 'encrypted' AND old_value IS NULL AND new_value IS NULL AND key_id IS NOT NULL)
        OR (value_protection = 'plain' AND old_value_enc IS NULL AND new_value_enc IS NULL AND key_id IS NULL))
);

CREATE INDEX event_changes_event_id ON audit.event_changes (event_id);

CREATE TABLE audit.retention_settings (
    id                    BIGSERIAL   PRIMARY KEY,
    retention_days        INTEGER     NOT NULL CHECK (retention_days >= 365),
    recorded_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    effective_from        TIMESTAMPTZ NOT NULL,
    recorded_by_person_id BIGINT,
    recorded_by_admin_id  UUID,
    -- Hash chain
    chain_seq             BIGINT      NOT NULL UNIQUE,
    hash_version          SMALLINT    NOT NULL,
    prev_hash             BYTEA       NOT NULL CHECK (octet_length(prev_hash) = 32),
    record_hash           BYTEA       NOT NULL CHECK (octet_length(record_hash) = 32),
    CONSTRAINT retention_settings_single_recorder CHECK (
        recorded_by_person_id IS NULL OR recorded_by_admin_id IS NULL)
);

CREATE TABLE audit.chain_head (
    id         SMALLINT    PRIMARY KEY CHECK (id = 1),
    last_seq   BIGINT      NOT NULL,
    last_hash  BYTEA       NOT NULL CHECK (octet_length(last_hash) = 32),
    updated_at TIMESTAMPTZ NOT NULL
);

-- Audit value keys (change us-126-role-restricted-enforcement D4; ADR-033 §3, REQ-160 AC4,
-- REQ-188). A data key encrypts the old and new values of restricted
-- properties in audit.event_changes; it is stored only wrapped by the
-- key-encryption key. The table is not part of the hash chain: re-wrapping a key after a
-- rotation of the key-encryption key must not touch the chain, and the records are never
-- re-encrypted.

CREATE TABLE audit.value_keys (
    key_id      TEXT        PRIMARY KEY,
    wrapped_key TEXT        NOT NULL,
    kek_id      TEXT        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Privileges (ADR-033 §2, ADR-037): nothing for PUBLIC; the runtime role may only
-- append and read; chain_head stays owner-only; auditors read everything.
REVOKE ALL ON ALL TABLES IN SCHEMA audit FROM PUBLIC;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA audit FROM PUBLIC;

GRANT USAGE ON SCHEMA audit TO oea_app, oea_audit_cleanup, oea_auditor;

GRANT INSERT, SELECT ON audit.events, audit.event_changes, audit.retention_settings TO oea_app;
GRANT USAGE ON SEQUENCE audit.events_id_seq, audit.event_changes_id_seq, audit.retention_settings_id_seq TO oea_app;
-- Startup validation reads the schema history as the runtime role.
GRANT SELECT ON audit.flyway_schema_history TO oea_app;

GRANT SELECT ON ALL TABLES IN SCHEMA audit TO oea_auditor;

GRANT SELECT, INSERT ON audit.value_keys TO oea_app;
GRANT UPDATE (wrapped_key, kek_id) ON audit.value_keys TO oea_app;

-- Audit hash chain (ADR-033 §5; canonical serialization in docs/audit-hash-chain.md).
-- The trigger function is SECURITY DEFINER so that
-- the runtime role can append links without any right on audit.chain_head.

-- F(value): 4-byte big-endian length || value bytes; NULL = FF FF FF FF
CREATE FUNCTION audit.chain_field(value text) RETURNS bytea
    LANGUAGE sql IMMUTABLE
    SET search_path = pg_catalog
AS $$
    SELECT CASE WHEN value IS NULL THEN '\xffffffff'::bytea
                ELSE int4send(octet_length(convert_to(value, 'UTF8'))) || convert_to(value, 'UTF8') END
$$;

CREATE FUNCTION audit.chain_field(value bytea) RETURNS bytea
    LANGUAGE sql IMMUTABLE
    SET search_path = pg_catalog
AS $$
    SELECT CASE WHEN value IS NULL THEN '\xffffffff'::bytea ELSE int4send(length(value)) || value END
$$;

-- Text forms of docs/audit-hash-chain.md
CREATE FUNCTION audit.chain_text(value timestamptz) RETURNS text
    LANGUAGE sql IMMUTABLE
    SET search_path = pg_catalog
AS $$
    SELECT to_char(value AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
$$;

CREATE FUNCTION audit.chain_text(value inet) RETURNS text
    LANGUAGE sql IMMUTABLE
    SET search_path = pg_catalog
AS $$
    -- output function form: no prefix length for host addresses (inet::text would add it)
    SELECT CASE WHEN value IS NULL THEN NULL ELSE format('%s', value) END
$$;

CREATE FUNCTION audit.append_to_chain() RETURNS trigger
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = audit, pg_catalog
AS $$
DECLARE
    head  audit.chain_head%ROWTYPE;
    input bytea;
BEGIN
    IF current_setting('transaction_isolation') <> 'read committed' THEN
        RAISE EXCEPTION 'audit records must be written in READ COMMITTED transactions (ADR-033 §5)';
    END IF;

    SELECT * INTO head FROM audit.chain_head WHERE id = 1 FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'audit.chain_head is missing';
    END IF;

    -- Values supplied by the application are overwritten.
    NEW.chain_seq    := head.last_seq + 1;
    NEW.hash_version := 1;
    NEW.prev_hash    := head.last_hash;

    input := chain_field(NEW.hash_version::text) || chain_field(NEW.chain_seq::text)
          || chain_field(NEW.prev_hash) || chain_field(TG_ARGV[0]);

    IF TG_ARGV[0] = 'events' THEN
        input := input
            || chain_field(NEW.id::text) || chain_field(NEW.event_type) || chain_field(NEW.event_category)
            || chain_field(NEW.severity) || chain_field(NEW.outcome) || chain_field(chain_text(NEW.occurred_at))
            || chain_field(NEW.source) || chain_field(chain_text(NEW.source_ip)) || chain_field(NEW.request_id)
            || chain_field(NEW.actor_type) || chain_field(NEW.actor_person_id::text)
            || chain_field(NEW.actor_admin_id::text) || chain_field(NEW.target_type) || chain_field(NEW.target_id)
            || chain_field(NEW.entity_id::text) || chain_field(NEW.entity_name) || chain_field(NEW.details::text)
            || chain_field(NEW.agent_id) || chain_field(NEW.agent_label) || chain_field(NEW.agent_run);
    ELSIF TG_ARGV[0] = 'event_changes' THEN
        input := input
            || chain_field(NEW.id::text) || chain_field(NEW.event_id::text) || chain_field(NEW.property_def_id::text)
            || chain_field(NEW.property_name) || chain_field(NEW.system_field::text)
            || chain_field(NEW.value_protection) || chain_field(NEW.old_value) || chain_field(NEW.new_value)
            || chain_field(NEW.old_value_enc) || chain_field(NEW.new_value_enc) || chain_field(NEW.key_id);
    ELSIF TG_ARGV[0] = 'retention_settings' THEN
        input := input
            || chain_field(NEW.id::text) || chain_field(NEW.retention_days::text)
            || chain_field(chain_text(NEW.recorded_at)) || chain_field(chain_text(NEW.effective_from))
            || chain_field(NEW.recorded_by_person_id::text) || chain_field(NEW.recorded_by_admin_id::text);
    ELSE
        RAISE EXCEPTION 'unknown audit chain table tag %', TG_ARGV[0];
    END IF;

    NEW.record_hash := sha256(input);

    UPDATE audit.chain_head
       SET last_seq = NEW.chain_seq, last_hash = NEW.record_hash, updated_at = now()
     WHERE id = 1;
    RETURN NEW;
END
$$;

REVOKE ALL ON FUNCTION audit.chain_field(text), audit.chain_field(bytea), audit.chain_text(timestamptz),
    audit.chain_text(inet), audit.append_to_chain() FROM PUBLIC;

CREATE TRIGGER events_append_to_chain BEFORE INSERT ON audit.events
    FOR EACH ROW EXECUTE FUNCTION audit.append_to_chain('events');
CREATE TRIGGER event_changes_append_to_chain BEFORE INSERT ON audit.event_changes
    FOR EACH ROW EXECUTE FUNCTION audit.append_to_chain('event_changes');
CREATE TRIGGER retention_settings_append_to_chain BEFORE INSERT ON audit.retention_settings
    FOR EACH ROW EXECUTE FUNCTION audit.append_to_chain('retention_settings');

-- Genesis: prev_hash of chain_seq 1 is 32 zero bytes.
INSERT INTO audit.chain_head (id, last_seq, last_hash, updated_at)
VALUES (1, 0, '\x0000000000000000000000000000000000000000000000000000000000000000'::bytea, now());

-- Retention seed (ADR-033 §4, REQ-083): 7 years, first link of the chain.
INSERT INTO audit.retention_settings (retention_days, effective_from) VALUES (2555, now());
