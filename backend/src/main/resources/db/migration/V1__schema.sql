-- The schema public of OEA (ADR-037; docs/data-model.puml). Runs as oea_owner, the owner of the schema.
--
-- OEA is not in operation anywhere yet: until the first go-live a change of the schema is made here, in the statement it
-- concerns, not in a further migration (owner decision 2026-12-27). A development database is then created anew. From the
-- first go-live on this file is frozen and every change is a new migration.
--
-- Tables stand in the order of their dependencies; a foreign key to a later table follows that table. The runtime role
-- oea_app gets only the rights named at each table.

-- Startup validation reads the schema history as the runtime role.
GRANT USAGE ON SCHEMA public TO oea_app;
GRANT SELECT ON public.flyway_schema_history TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Bootstrapping (UC-02, US-013; docs/data-model.puml).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE system_admin_accounts (
    id                       UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    login_name               TEXT        NOT NULL UNIQUE CHECK (login_name ~ '^[a-z][a-z0-9._-]{2,63}$'),
    status                   TEXT        NOT NULL DEFAULT 'bootstrapped'
        CHECK (status IN ('bootstrapped', 'active', 'deactivated')),
    created_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    first_login_at           TIMESTAMPTZ,
    last_used_at             TIMESTAMPTZ,
    deactivated_at           TIMESTAMPTZ,
    deactivated_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    -- A remote system admin is a person; the local account may also deactivate itself (design D7)
    deactivated_by_person_id BIGINT,
    CONSTRAINT system_admin_accounts_deactivated_by_single CHECK (
        deactivated_by_admin_id IS NULL OR deactivated_by_person_id IS NULL)
);

-- Runtime role: no DELETE on accounts and credentials (they are deactivated or revoked)
GRANT SELECT, INSERT, UPDATE ON system_admin_accounts TO oea_app;

CREATE TABLE system_settings (
    id                                     SMALLINT    PRIMARY KEY CHECK (id = 1),
    -- Instance (ADR-001): set by the bootstrapping, immutable afterwards
    instance_slug                          TEXT        NOT NULL
        CHECK (instance_slug ~ '^[a-z0-9][a-z0-9-]{1,61}[a-z0-9]$'),
    -- Authorization / sessions (ADR-032)
    privileged_assignment_approval         BOOLEAN     NOT NULL DEFAULT false,
    allow_reactivation_of_offboarded       BOOLEAN     NOT NULL DEFAULT false,
    session_retention_days                 INTEGER     NOT NULL DEFAULT 30 CHECK (session_retention_days > 0),
    -- Raw analytics (ADR-034)
    analytics_enabled                      BOOLEAN     NOT NULL DEFAULT false,
    analytics_statement_timeout_seconds    INTEGER     NOT NULL DEFAULT 30
        CHECK (analytics_statement_timeout_seconds BETWEEN 1 AND 120),
    analytics_max_rows                     INTEGER     NOT NULL DEFAULT 10000
        CHECK (analytics_max_rows BETWEEN 1 AND 100000),
    analytics_max_result_bytes             INTEGER     NOT NULL DEFAULT 10485760 CHECK (analytics_max_result_bytes > 0),
    analytics_max_concurrent_per_principal INTEGER     NOT NULL DEFAULT 2
        CHECK (analytics_max_concurrent_per_principal > 0),
    analytics_queries_per_minute           INTEGER     NOT NULL DEFAULT 30 CHECK (analytics_queries_per_minute > 0),
    analytics_pool_size                    INTEGER     NOT NULL DEFAULT 4 CHECK (analytics_pool_size > 0),
    -- Change tracking
    updated_at                             TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by_admin_id                    UUID        REFERENCES system_admin_accounts (id),
    -- Setup phase (ADR-042)
    setup_phase_ended_at                   TIMESTAMPTZ,
    setup_phase_ended_by_action            TEXT        CHECK (setup_phase_ended_by_action IN
        ('identity-binding', 'idp-group-mapping', 'role-assignment', 'person-credential', 'service-account')),
    password_min_length                    SMALLINT    NOT NULL DEFAULT 12
        CHECK (password_min_length BETWEEN 12 AND 128),
    password_require_uppercase             BOOLEAN     NOT NULL DEFAULT false,
    password_require_lowercase             BOOLEAN     NOT NULL DEFAULT false,
    password_require_digits                BOOLEAN     NOT NULL DEFAULT false,
    password_require_special_chars         BOOLEAN     NOT NULL DEFAULT false,
    -- 0 = no expiry (REQ-028 AC5)
    password_expiry_days                   SMALLINT    NOT NULL DEFAULT 0
        CHECK (password_expiry_days BETWEEN 0 AND 3650),
    -- number of previous passwords, including the current one, that must not be reused
    password_history_count                 SMALLINT    NOT NULL DEFAULT 0
        CHECK (password_history_count BETWEEN 0 AND 24),
    -- switch of the administrators; effective only while the operator permits it
    person_password_login                  BOOLEAN     NOT NULL DEFAULT true,
    updated_by_person_id                   BIGINT,
    second_factor_enforced                 BOOLEAN     NOT NULL DEFAULT false,
    -- role IDs that need no second factor; never a role with an admin-class permission (REQ-029)
    second_factor_exempt_roles             TEXT[]      NOT NULL DEFAULT '{}',
    password_policy_version                INTEGER     NOT NULL DEFAULT 1 CHECK (password_policy_version >= 1),
    second_factor_policy_version           INTEGER     NOT NULL DEFAULT 1 CHECK (second_factor_policy_version >= 1),
    -- The setting (D1): the switch is system_settings.privileged_assignment_approval; here the timeout of new
    -- requests and the version of the resource /admin/settings/privileged-change-approval (ADR-052).
    approval_timeout_days                  INTEGER     NOT NULL DEFAULT 7
        CONSTRAINT system_settings_approval_timeout_days CHECK (approval_timeout_days BETWEEN 1 AND 30),
    privileged_change_approval_version     INTEGER     NOT NULL DEFAULT 1
        CONSTRAINT system_settings_privileged_change_approval_version CHECK (privileged_change_approval_version >= 1),
    -- The windows of the versions (design D7), a resource of its own with a version like the four-eyes setting.
    collaboration_version_idle_minutes     INTEGER     NOT NULL DEFAULT 2
        CONSTRAINT system_settings_collab_idle CHECK (collaboration_version_idle_minutes BETWEEN 1 AND 60),
    collaboration_version_max_minutes      INTEGER     NOT NULL DEFAULT 15
        CONSTRAINT system_settings_collab_max CHECK (collaboration_version_max_minutes BETWEEN 5 AND 240),
    collaboration_versions_version         INTEGER     NOT NULL DEFAULT 1
        CONSTRAINT system_settings_collab_version CHECK (collaboration_versions_version >= 1),
    -- The release for the web portal (us-186-portal-release, design D1): the repository with its catalogs, dashboards,
    -- entities and diagrams, and the sticky notes of the diagrams; a resource of its own with a version.
    portal_repository_released             BOOLEAN     NOT NULL DEFAULT true,
    portal_notes_released                  BOOLEAN     NOT NULL DEFAULT false,
    portal_release_version                 INTEGER     NOT NULL DEFAULT 1
        CONSTRAINT system_settings_portal_release_version CHECK (portal_release_version >= 1),
    CONSTRAINT system_settings_setup_phase CHECK ((setup_phase_ended_at IS NULL) = (setup_phase_ended_by_action IS NULL)),
    CONSTRAINT system_settings_collab_window CHECK (collaboration_version_max_minutes >= collaboration_version_idle_minutes)
);

CREATE FUNCTION system_settings_keep_instance_slug() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path = public, pg_catalog
AS $$
BEGIN
    IF NEW.instance_slug IS DISTINCT FROM OLD.instance_slug THEN
        RAISE EXCEPTION 'instance_slug is immutable after bootstrapping (ADR-001)';
    END IF;
    RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION system_settings_keep_instance_slug() FROM PUBLIC;

CREATE TRIGGER system_settings_keep_instance_slug BEFORE UPDATE ON system_settings
    FOR EACH ROW EXECUTE FUNCTION system_settings_keep_instance_slug();

CREATE FUNCTION system_settings_keep_setup_phase_end() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path = public, pg_catalog
AS $$
BEGIN
    IF OLD.setup_phase_ended_at IS NOT NULL AND NEW.setup_phase_ended_at IS DISTINCT FROM OLD.setup_phase_ended_at THEN
        RAISE EXCEPTION 'the end of the setup phase is irreversible (ADR-042)';
    END IF;
    RETURN NEW;
END
$$;
REVOKE ALL ON FUNCTION system_settings_keep_setup_phase_end() FROM PUBLIC;

CREATE TRIGGER system_settings_keep_setup_phase_end BEFORE UPDATE ON system_settings
    FOR EACH ROW EXECUTE FUNCTION system_settings_keep_setup_phase_end();

GRANT SELECT, INSERT, UPDATE ON system_settings TO oea_app;

CREATE TABLE local_credentials (
    id                      UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    system_admin_account_id UUID        REFERENCES system_admin_accounts (id),
    type                    TEXT        NOT NULL CHECK (type IN ('passkey', 'totp', 'password', 'recovery-codes')),
    status                  TEXT        NOT NULL DEFAULT 'active',
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_used_at            TIMESTAMPTZ,
    revoked_at              TIMESTAMPTZ,
    revoked_reason          TEXT        CHECK (revoked_reason IN
        ('device_lost', 'superseded', 'admin_action', 'person_request', 'factor_reset')),
    revoked_by_admin_id     UUID        REFERENCES system_admin_accounts (id),
    person_id               BIGINT,
    -- A password reset by a person administrator records who revoked the old password
    revoked_by_person_id    BIGINT,
    CONSTRAINT local_credentials_status_check
        CHECK (status IN ('pending', 'active', 'revoked')),
    CONSTRAINT local_credentials_owner CHECK ((system_admin_account_id IS NULL) <> (person_id IS NULL))
);

-- At most one active password per owner
CREATE UNIQUE INDEX local_credentials_one_active_password_per_admin
    ON local_credentials (system_admin_account_id) WHERE type = 'password' AND status = 'active';
-- At most one active password per person (as per system admin account)
CREATE UNIQUE INDEX local_credentials_one_active_password_per_person
    ON local_credentials (person_id) WHERE type = 'password' AND status = 'active';
-- History check (design D3): the passwords of an owner by revocation time
CREATE INDEX local_credentials_password_history
    ON local_credentials (person_id, revoked_at DESC) WHERE type = 'password' AND status = 'revoked';

GRANT SELECT, INSERT, UPDATE ON local_credentials TO oea_app;

CREATE TABLE password_credentials (
    credential_id UUID        PRIMARY KEY REFERENCES local_credentials (id),
    password_hash TEXT        NOT NULL CHECK (password_hash LIKE '$argon2id$%'),
    origin        TEXT        NOT NULL DEFAULT 'self-set'
        CHECK (origin IN ('self-set', 'initial', 'admin-reset', 'break-glass')),
    expires_at    TIMESTAMPTZ,
    CONSTRAINT password_credentials_temporary_expiry CHECK ((origin = 'self-set') = (expires_at IS NULL))
);

GRANT SELECT, INSERT, UPDATE ON password_credentials TO oea_app;

CREATE TABLE bootstrap_setup_tokens (
    id         SMALLINT    PRIMARY KEY CHECK (id = 1),
    token_hash BYTEA       NOT NULL CHECK (octet_length(token_hash) = 32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL
);

GRANT SELECT, INSERT, UPDATE, DELETE ON bootstrap_setup_tokens TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Identity, authorization and sessions (change us-013-system-admin-login; docs/data-model.puml).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE persons (
    id                          BIGSERIAL   PRIMARY KEY,
    person_type                 TEXT        NOT NULL DEFAULT 'human' CHECK (person_type IN ('human', 'service-account')),
    name                        TEXT        NOT NULL,
    email                       TEXT        UNIQUE,
    employee_id                 TEXT,
    status                      TEXT        NOT NULL DEFAULT 'invited'
        CHECK (status IN ('invited', 'active', 'inactive', 'offboarded')),
    status_changed_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    status_changed_by_person_id BIGINT      REFERENCES persons (id),
    status_changed_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    start_date                  DATE,
    end_date                    DATE,
    detail_level                TEXT        NOT NULL DEFAULT 'reference-only'
        CHECK (detail_level IN ('full', 'reference-only', 'anonymized')),
    external_ref_system         TEXT,
    external_ref_id             TEXT,
    -- No value means the language of the browser.
    ui_language                 TEXT,
    ui_theme                    TEXT        NOT NULL DEFAULT 'system',
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- WebAuthn user handle of a person: 64 random bytes, never the e-mail address or the ID (US-022)
    webauthn_user_handle        BYTEA       UNIQUE CHECK (octet_length(webauthn_user_handle) = 64),
    -- the element of the EA model that represents the person; one account per element
    entity_id                   INTEGER,
    description                 TEXT        CHECK (char_length(description) <= 1000),
    -- The element linked through the mapping; the manual link stays entity_id, the effective link
    -- is coalesce(entity_id, mapped_entity_id)
    mapped_entity_id            INTEGER,
    version                     INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    -- The spell checking preferences of a person (REQ-080 AC2 AC4 AC7); like ui_language they do not raise persons.version.
    spell_check_enabled         BOOLEAN     NOT NULL DEFAULT TRUE,
    spell_check_style_hints     BOOLEAN     NOT NULL DEFAULT TRUE,
    spell_check_language        TEXT        NULL
        CONSTRAINT persons_spell_check_language_check
        CHECK (spell_check_language IN ('en-US', 'en-GB', 'de-DE', 'de-AT', 'de-CH', 'fr', 'it')),
    CONSTRAINT persons_service_accounts_never_invited CHECK (person_type = 'human' OR status <> 'invited'),
    CONSTRAINT persons_ui_language CHECK (ui_language IN ('de', 'en', 'fr', 'it'))
);

ALTER TABLE system_admin_accounts ADD CONSTRAINT system_admin_accounts_deactivated_by_person_id_fkey
    FOREIGN KEY (deactivated_by_person_id) REFERENCES persons (id);

ALTER TABLE system_settings ADD CONSTRAINT system_settings_updated_by_person_id_fkey
    FOREIGN KEY (updated_by_person_id) REFERENCES persons (id);

ALTER TABLE local_credentials ADD CONSTRAINT local_credentials_person_id_fkey
    FOREIGN KEY (person_id) REFERENCES persons (id);

ALTER TABLE local_credentials ADD CONSTRAINT local_credentials_revoked_by_person_id_fkey
    FOREIGN KEY (revoked_by_person_id) REFERENCES persons (id);

-- Login of persons by e-mail address, case-insensitive (design D2)
CREATE INDEX persons_email_lower ON persons (lower(email));
CREATE UNIQUE INDEX persons_entity_id ON persons (entity_id) WHERE entity_id IS NOT NULL;
-- names of service accounts are unique, ignoring case; humans may share names
CREATE UNIQUE INDEX persons_service_account_name_unique ON persons (lower(name))
    WHERE person_type = 'service-account';
CREATE UNIQUE INDEX persons_mapped_entity_id ON persons (mapped_entity_id) WHERE mapped_entity_id IS NOT NULL;

-- Runtime role. Persons, roles and mappings are never deleted (status, soft delete);
-- identity bindings are removed when unbinding; transient tables are cleaned up.
GRANT SELECT, INSERT, UPDATE ON persons TO oea_app;
GRANT USAGE ON SEQUENCE persons_id_seq TO oea_app;

CREATE TABLE auth_providers (
    id                      UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    provider_type           TEXT        NOT NULL DEFAULT 'generic-oidc'
        CHECK (provider_type IN ('entra-id', 'authentik', 'generic-oidc')),
    name                    TEXT        NOT NULL,
    issuer                  TEXT        NOT NULL UNIQUE,
    client_id               TEXT        NOT NULL,
    client_secret_encrypted TEXT,
    client_secret_key_id    TEXT,
    scopes                  TEXT        NOT NULL DEFAULT 'openid profile email',
    active                  BOOLEAN     NOT NULL DEFAULT true,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ,
    version                 INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    online_token_validation BOOLEAN     NOT NULL DEFAULT false,
    CONSTRAINT auth_providers_secret_key CHECK ((client_secret_encrypted IS NULL) = (client_secret_key_id IS NULL))
);

GRANT SELECT, INSERT, UPDATE ON auth_providers TO oea_app;

CREATE TABLE person_identities (
    id                     UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    person_id              BIGINT      NOT NULL REFERENCES persons (id),
    auth_provider_id       UUID        NOT NULL REFERENCES auth_providers (id),
    issuer                 TEXT        NOT NULL,
    subject                TEXT        NOT NULL,
    link_method            TEXT        NOT NULL CHECK (link_method IN ('admin-entered', 'email-match')),
    linked_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    confirmed_at           TIMESTAMPTZ,
    confirmed_by_person_id BIGINT      REFERENCES persons (id),
    confirmed_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    last_login_at          TIMESTAMPTZ,
    -- a login (last_login_at) does not raise it
    version                INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    CONSTRAINT person_identities_login_key UNIQUE (issuer, subject)
);

GRANT SELECT, INSERT, UPDATE, DELETE ON person_identities TO oea_app;

CREATE TABLE permissions (
    id          TEXT    PRIMARY KEY,
    category    TEXT    NOT NULL,
    admin_class BOOLEAN NOT NULL,
    sort_order  INTEGER NOT NULL DEFAULT 0
);

GRANT SELECT ON permissions TO oea_app;

CREATE TABLE authorization_roles (
    id                             TEXT        PRIMARY KEY,
    name                           TEXT        NOT NULL,
    description                    TEXT,
    is_builtin                     BOOLEAN     NOT NULL DEFAULT false,
    assignable_to_service_accounts BOOLEAN     NOT NULL DEFAULT false,
    overrides_property_visibility  BOOLEAN     NOT NULL DEFAULT false,
    created_at                     TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by_person_id           BIGINT      REFERENCES persons (id),
    created_by_admin_id            UUID        REFERENCES system_admin_accounts (id),
    updated_at                     TIMESTAMPTZ,
    updated_by_person_id           BIGINT      REFERENCES persons (id),
    updated_by_admin_id            UUID        REFERENCES system_admin_accounts (id),
    deleted_at                     TIMESTAMPTZ,
    deleted_by_person_id           BIGINT      REFERENCES persons (id),
    deleted_by_admin_id            UUID        REFERENCES system_admin_accounts (id),
    version                        INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1)
);

GRANT SELECT, INSERT, UPDATE ON authorization_roles TO oea_app;

CREATE TABLE role_permissions (
    role_id              TEXT        NOT NULL REFERENCES authorization_roles (id),
    permission_id        TEXT        NOT NULL REFERENCES permissions (id),
    added_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    added_by_person_id   BIGINT      REFERENCES persons (id),
    added_by_admin_id    UUID        REFERENCES system_admin_accounts (id),
    approval_status      TEXT        NOT NULL DEFAULT 'approved' CHECK (approval_status IN ('pending', 'approved', 'rejected')),
    decided_at           TIMESTAMPTZ,
    decided_by_person_id BIGINT      REFERENCES persons (id),
    decided_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    PRIMARY KEY (role_id, permission_id)
);

-- The pending permissions of a rejected, expired or cancelled request are deleted (D5), so the role can
-- request them again later
GRANT SELECT, INSERT, UPDATE, DELETE ON role_permissions TO oea_app;

CREATE TABLE idp_group_mappings (
    id                   UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    auth_provider_id     UUID        NOT NULL REFERENCES auth_providers (id),
    issuer               TEXT        NOT NULL,
    claim_type           TEXT        NOT NULL DEFAULT 'group' CHECK (claim_type IN ('group', 'app-role')),
    group_identifier     TEXT        NOT NULL,
    display_label        TEXT,
    role_id              TEXT        NOT NULL REFERENCES authorization_roles (id),
    active               BOOLEAN     NOT NULL DEFAULT true,
    approval_status      TEXT        NOT NULL DEFAULT 'approved' CHECK (approval_status IN ('pending', 'approved', 'rejected')),
    decided_at           TIMESTAMPTZ,
    decided_by_person_id BIGINT      REFERENCES persons (id),
    decided_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by_person_id BIGINT      REFERENCES persons (id),
    created_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    updated_at           TIMESTAMPTZ,
    updated_by_person_id BIGINT      REFERENCES persons (id),
    updated_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    deleted_at           TIMESTAMPTZ,
    deleted_by_person_id BIGINT      REFERENCES persons (id),
    deleted_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    -- Last time a mapping granted its role effectively (US-018, SoD-7 usable path; design D2)
    last_matched_at      TIMESTAMPTZ,
    version              INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1)
);

-- One live mapping per issuer, group and role
CREATE UNIQUE INDEX idp_group_mappings_live ON idp_group_mappings (issuer, group_identifier, role_id)
    WHERE deleted_at IS NULL;

GRANT SELECT, INSERT, UPDATE ON idp_group_mappings TO oea_app;

CREATE TABLE sessions (
    id                          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    token_hash                  BYTEA       NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
    person_id                   BIGINT      REFERENCES persons (id),
    system_admin_account_id     UUID        REFERENCES system_admin_accounts (id),
    client_type                 TEXT        NOT NULL CHECK (client_type = 'web-portal'),
    auth_method                 TEXT        NOT NULL,
    auth_provider_id            UUID        REFERENCES auth_providers (id),
    second_factor_verified      BOOLEAN     NOT NULL DEFAULT false,
    required_action             TEXT        CHECK (required_action IN ('change-password', 'enroll-second-factor')),
    created_at                  TIMESTAMPTZ NOT NULL DEFAULT now(),
    authenticated_at            TIMESTAMPTZ NOT NULL,
    last_activity_at            TIMESTAMPTZ NOT NULL,
    absolute_expires_at         TIMESTAMPTZ NOT NULL,
    client_ip                   INET,
    user_agent                  TEXT,
    idp_refresh_token_encrypted TEXT,
    idp_claims_evaluated_at     TIMESTAMPTZ,
    idp_groups_claim_status     TEXT        CHECK (idp_groups_claim_status IN ('present', 'missing', 'truncated')),
    revoked_at                  TIMESTAMPTZ,
    revoked_reason              TEXT        CHECK (revoked_reason IN ('logout', 'person-status-change', 'role-change',
        'credential-revoked', 'password-reset', 'factor-reset', 'refresh-token-reuse',
        'idp-refresh-failed', 'admin-action', 'expired')),
    revoked_by_person_id        BIGINT      REFERENCES persons (id),
    revoked_by_admin_id         UUID        REFERENCES system_admin_accounts (id),
    -- The first read of the audit log in this session was recorded as audit.read (us-182-read-audit-log, D4)
    audit_read_recorded_at      TIMESTAMPTZ,
    -- Key ID of the encrypted IdP refresh token (REQ-188, rotation), group identifiers of the last
    -- evaluation (SoD-1, access review) and the expiry of the
    -- IdP refresh token, which bounds the session (owner decision 2026-10-15, REQ-001, REQ-165)
    idp_refresh_token_key_id    TEXT,
    idp_group_identifiers       TEXT[],
    idp_token_expires_at        TIMESTAMPTZ,
    CONSTRAINT sessions_one_principal CHECK ((person_id IS NULL) <> (system_admin_account_id IS NULL)),
    CONSTRAINT sessions_oidc_provider CHECK ((auth_method = 'oidc') = (auth_provider_id IS NOT NULL)),
    CONSTRAINT sessions_idp_refresh_token_key CHECK (
        (idp_refresh_token_encrypted IS NULL) = (idp_refresh_token_key_id IS NULL)),
    CONSTRAINT sessions_idp_fields_oidc_only CHECK (
        auth_method = 'oidc' OR (idp_group_identifiers IS NULL AND idp_token_expires_at IS NULL
                                 AND idp_refresh_token_encrypted IS NULL)),
    CONSTRAINT sessions_auth_method_check
        CHECK (auth_method IN ('oidc', 'passkey', 'password-totp', 'password-passkey', 'password'))
);

GRANT SELECT, INSERT, UPDATE ON sessions TO oea_app;

CREATE TABLE totp_credentials (
    credential_id       UUID     PRIMARY KEY REFERENCES local_credentials (id),
    secret_encrypted    TEXT     NOT NULL,
    key_id              TEXT     NOT NULL,
    algorithm           TEXT     NOT NULL DEFAULT 'SHA1' CHECK (algorithm IN ('SHA1', 'SHA256', 'SHA512')),
    digits              SMALLINT NOT NULL DEFAULT 6 CHECK (digits IN (6, 8)),
    period_seconds      SMALLINT NOT NULL DEFAULT 30 CHECK (period_seconds > 0),
    last_used_time_step BIGINT,
    label               TEXT
);

GRANT SELECT, INSERT, UPDATE ON totp_credentials TO oea_app;

CREATE TABLE login_transactions (
    id                      UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    token_hash              BYTEA       NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
    system_admin_account_id UUID        REFERENCES system_admin_accounts (id),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at              TIMESTAMPTZ NOT NULL,
    failed_codes            SMALLINT    NOT NULL DEFAULT 0,
    person_id               BIGINT      REFERENCES persons (id),
    CONSTRAINT login_transactions_owner CHECK ((system_admin_account_id IS NULL) <> (person_id IS NULL))
);

GRANT SELECT, INSERT, UPDATE, DELETE ON login_transactions TO oea_app;

CREATE TABLE auth_throttle (
    throttle_key      TEXT        PRIMARY KEY,
    failures          INTEGER     NOT NULL DEFAULT 0,
    window_started_at TIMESTAMPTZ NOT NULL,
    locked_until      TIMESTAMPTZ
);

GRANT SELECT, INSERT, UPDATE, DELETE ON auth_throttle TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- OIDC login of persons (change us-001-oidc-login; docs/data-model.puml).
-- ---------------------------------------------------------------------------------------------------------------------

-- IdP-derived roles per session (ADR-032 DM-10); replaced at every evaluation
CREATE TABLE session_idp_roles (
    session_id           UUID        NOT NULL REFERENCES sessions (id) ON DELETE CASCADE,
    idp_group_mapping_id UUID        NOT NULL REFERENCES idp_group_mappings (id),
    role_id              TEXT        NOT NULL REFERENCES authorization_roles (id),
    derived_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (session_id, idp_group_mapping_id)
);

-- Runtime role: both tables are transient per session or per login
GRANT SELECT, INSERT, UPDATE, DELETE ON session_idp_roles TO oea_app;

-- Running authorization code flows: state, nonce and PKCE verifier, single use, 10 minutes
CREATE TABLE oidc_login_states (
    state_hash              BYTEA       PRIMARY KEY CHECK (octet_length(state_hash) = 32),
    browser_binding_hash    BYTEA       NOT NULL CHECK (octet_length(browser_binding_hash) = 32),
    auth_provider_id        UUID        NOT NULL REFERENCES auth_providers (id),
    nonce                   TEXT        NOT NULL,
    code_verifier_encrypted TEXT        NOT NULL,
    code_verifier_key_id    TEXT        NOT NULL,
    return_to               TEXT        NOT NULL CHECK (return_to LIKE '/%' AND return_to NOT LIKE '//%'),
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at              TIMESTAMPTZ NOT NULL
);

GRANT SELECT, INSERT, UPDATE, DELETE ON oidc_login_states TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Metamodel (change us-033-import-metamodel; docs/data-model.puml, ADR-002, ADR-022).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE metamodel_configurations (
    id                             UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    scope                          TEXT        NOT NULL DEFAULT 'instance' CHECK (scope IN ('instance', 'solution')),
    parent_id                      UUID        REFERENCES metamodel_configurations (id),
    solution_id                    UUID,
    schema_version                 TEXT        NOT NULL DEFAULT '1.0',
    edit_mode                      TEXT        NOT NULL DEFAULT 'gui-and-import'
        CHECK (edit_mode IN ('gui-and-import', 'import-only')),
    rules_edit_mode                TEXT        NOT NULL DEFAULT 'gui-and-import'
        CHECK (rules_edit_mode IN ('gui-and-import', 'import-only')),
    last_modified_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_modified_by_person_id     BIGINT      REFERENCES persons (id),
    last_modified_by_admin_id      UUID        REFERENCES system_admin_accounts (id),
    config                         JSONB       NOT NULL DEFAULT '{}',
    reimport_organization_mappings TEXT        NOT NULL DEFAULT 'keep'
        CHECK (reimport_organization_mappings IN ('keep', 'remove')),
    name                           TEXT        NOT NULL,
    version                        INTEGER     NOT NULL DEFAULT 1 CONSTRAINT metamodel_configurations_version CHECK (version >= 1),
    CONSTRAINT metamodel_configurations_one_actor
        CHECK (last_modified_by_person_id IS NULL OR last_modified_by_admin_id IS NULL),
    CONSTRAINT metamodel_configurations_parent CHECK ((scope = 'solution') = (parent_id IS NOT NULL)),
    CONSTRAINT metamodel_configurations_name CHECK (length(name) BETWEEN 1 AND 100),
    -- an extension belongs to a solution; the reference gets its foreign key with solutions (S10)
    CONSTRAINT metamodel_configurations_solution CHECK ((scope = 'solution') = (solution_id IS NOT NULL))
);

-- The instance configuration (singleton, design D4)
CREATE UNIQUE INDEX metamodel_configurations_one_instance ON metamodel_configurations (scope) WHERE scope = 'instance';
CREATE UNIQUE INDEX metamodel_configurations_unique_name ON metamodel_configurations (lower(name));

-- extensions without metatypes can be deleted (design D1); the instance configuration never
CREATE FUNCTION metamodel_configurations_keep_instance() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path = public, pg_catalog
AS $$
BEGIN
    IF OLD.scope = 'instance' THEN
        RAISE EXCEPTION 'the instance configuration cannot be deleted';
    END IF;
    RETURN OLD;
END
$$;
REVOKE ALL ON FUNCTION metamodel_configurations_keep_instance() FROM PUBLIC;

CREATE TRIGGER metamodel_configurations_keep_instance BEFORE DELETE ON metamodel_configurations
    FOR EACH ROW EXECUTE FUNCTION metamodel_configurations_keep_instance();

-- Runtime role. Metamodel content is never deleted by the runtime; mappings, enum values and
-- connection constraints are replaced when a package is re-imported.
GRANT SELECT, INSERT, UPDATE, DELETE ON metamodel_configurations TO oea_app;

CREATE TABLE metatypes (
    id                             UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    config_id                      UUID        NOT NULL REFERENCES metamodel_configurations (id),
    name                           TEXT        NOT NULL CHECK (length(name) BETWEEN 1 AND 100),
    abbreviation                   TEXT        CHECK (length(abbreviation) <= 10),
    is_connection                  BOOLEAN     NOT NULL DEFAULT false,
    architecture_layer_id          UUID,
    sort_order                     INTEGER     NOT NULL DEFAULT 0,
    scope                          TEXT        NOT NULL DEFAULT 'organization'
        CHECK (scope IN ('built-in', 'imported', 'organization')),
    source_package_id              TEXT,
    source_package_version         TEXT,
    created_at                     TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by                     BIGINT      REFERENCES persons (id),
    -- Base type of a metatype: it inherits the property mappings of all its base types; cycles are
    -- rejected by the service. The re-import setting decides whether a package re-import removes the
    -- organization mappings of the metatype ('inherit' follows the base type, then the global setting).
    base_metatype_id               UUID        REFERENCES metatypes (id),
    reimport_organization_mappings TEXT        NOT NULL DEFAULT 'inherit'
        CHECK (reimport_organization_mappings IN ('inherit', 'keep', 'remove')),
    version                        INTEGER     NOT NULL DEFAULT 1 CONSTRAINT metatypes_version CHECK (version >= 1),
    -- Whether the baseline of a solution marks entities of the metatype that another active solution
    -- changes; off by default, not inherited, kept by a package re-import (owner decision 2026-11-13).
    show_parallel_changes          BOOLEAN     NOT NULL DEFAULT false,
    -- The composition mark (US-135, REQ-142): the connection metatype of the automatic connection
    is_composition                 BOOLEAN     NOT NULL DEFAULT false,
    -- Whether the search for entity mentions in a solution document offers the proposed entities (deltas "new") of the
    -- metatype before the go-live; off by default, not inherited, kept by a package re-import (owner decision 2026-12-07).
    mentionable_before_go_live     BOOLEAN     NOT NULL DEFAULT false,
    CONSTRAINT metatypes_name_per_config UNIQUE (config_id, name),
    CONSTRAINT metatypes_origin CHECK ((scope = 'imported') = (source_package_id IS NOT NULL)
                                       AND (source_package_id IS NULL) = (source_package_version IS NULL)),
    CONSTRAINT metatypes_base_not_self CHECK (base_metatype_id <> id),
    CONSTRAINT metatypes_composition_is_connection CHECK (NOT is_composition OR is_connection)
);

CREATE INDEX metatypes_base ON metatypes (base_metatype_id) WHERE base_metatype_id IS NOT NULL;
-- At most one composition metatype per instance (the service allows the mark in the instance configuration only)
CREATE UNIQUE INDEX metatypes_one_composition ON metatypes ((true)) WHERE is_composition;
CREATE INDEX metatypes_architecture_layer_idx ON metatypes (architecture_layer_id)
    WHERE architecture_layer_id IS NOT NULL;

-- Organization metamodel content can be deleted by metamodel administrators (US-032).
GRANT SELECT, INSERT, UPDATE, DELETE ON metatypes TO oea_app;

CREATE TABLE metatype_connection_constraints (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    metatype_id         UUID NOT NULL REFERENCES metatypes (id),
    direction           TEXT NOT NULL CHECK (direction IN ('source', 'target')),
    allowed_metatype_id UUID NOT NULL REFERENCES metatypes (id),
    CONSTRAINT metatype_connection_constraints_unique UNIQUE (metatype_id, direction, allowed_metatype_id)
);

GRANT SELECT, INSERT, UPDATE, DELETE ON metatype_connection_constraints TO oea_app;

-- Connections every entity of an element metatype must have (US-189, REQ-243; change us-189-mandatory-connections).
CREATE TABLE metatype_mandatory_connections (
    id                     UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    metatype_id            UUID        NOT NULL REFERENCES metatypes (id),
    connection_metatype_id UUID        NOT NULL REFERENCES metatypes (id),
    direction              TEXT        NOT NULL CHECK (direction IN ('outgoing', 'incoming')),
    other_metatype_id      UUID        REFERENCES metatypes (id),
    created_by             BIGINT      REFERENCES persons (id),
    created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT metatype_mandatory_connections_unique
        UNIQUE NULLS NOT DISTINCT (metatype_id, connection_metatype_id, direction, other_metatype_id)
);

GRANT SELECT, INSERT, DELETE ON metatype_mandatory_connections TO oea_app;

CREATE TABLE property_categories (
    id                     UUID    PRIMARY KEY DEFAULT gen_random_uuid(),
    name                   TEXT    NOT NULL UNIQUE CHECK (length(name) BETWEEN 1 AND 100),
    sort_order             INTEGER NOT NULL DEFAULT 0,
    description            TEXT,
    scope                  TEXT    NOT NULL DEFAULT 'organization'
        CHECK (scope IN ('built-in', 'imported', 'organization')),
    source_package_id      TEXT,
    source_package_version TEXT,
    version                INTEGER NOT NULL DEFAULT 1 CONSTRAINT property_categories_version CHECK (version >= 1),
    CONSTRAINT property_categories_origin CHECK ((scope = 'imported') = (source_package_id IS NOT NULL)
                                                 AND (source_package_id IS NULL) = (source_package_version IS NULL))
);

GRANT SELECT, INSERT, UPDATE, DELETE ON property_categories TO oea_app;

CREATE TABLE property_definitions (
    id                         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name                       TEXT        NOT NULL UNIQUE CHECK (length(name) BETWEEN 1 AND 100),
    sql_column_name            TEXT        NOT NULL UNIQUE CHECK (sql_column_name ~ '^[a-z][a-z0-9_]{0,62}$'
        AND sql_column_name NOT IN ('id', 'urn', 'metatype_id', 'name', 'description',
        'is_logical', 'created_at', 'updated_at')),
    data_type                  TEXT        NOT NULL CHECK (data_type IN ('string', 'integer', 'boolean', 'enum',
        'reference', 'date', 'url', 'text')),
    category_id                UUID        REFERENCES property_categories (id),
    ref_metatype_id            UUID        REFERENCES metatypes (id),
    max_length                 INTEGER,
    min_value                  NUMERIC,
    max_value                  NUMERIC,
    pattern                    TEXT,
    visibility_mode            TEXT        NOT NULL DEFAULT 'public'
        CHECK (visibility_mode IN ('public', 'role-restricted', 'connection-scoped')),
    scoping_connection_type_id UUID        REFERENCES metatypes (id),
    scope                      TEXT        NOT NULL DEFAULT 'organization'
        CHECK (scope IN ('built-in', 'imported', 'organization')),
    source_package_id          TEXT,
    source_package_version     TEXT,
    created_at                 TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by                 BIGINT      REFERENCES persons (id),
    -- A deleted definition that the entity history references is retired: hidden, not mappable, its
    -- name stays taken.
    retired_at                 TIMESTAMPTZ,
    version                    INTEGER     NOT NULL DEFAULT 1 CONSTRAINT property_definitions_version CHECK (version >= 1),
    CONSTRAINT property_definitions_reference CHECK ((data_type = 'reference') = (ref_metatype_id IS NOT NULL)),
    CONSTRAINT property_definitions_scoping
        CHECK ((visibility_mode = 'connection-scoped') = (scoping_connection_type_id IS NOT NULL)),
    CONSTRAINT property_definitions_origin CHECK ((scope = 'imported') = (source_package_id IS NOT NULL)
                                                  AND (source_package_id IS NULL) = (source_package_version IS NULL))
);

GRANT SELECT, INSERT, UPDATE, DELETE ON property_definitions TO oea_app;

CREATE TABLE property_enum_values (
    id              UUID    PRIMARY KEY DEFAULT gen_random_uuid(),
    property_def_id UUID    NOT NULL REFERENCES property_definitions (id),
    value           TEXT    NOT NULL CHECK (length(value) BETWEEN 1 AND 100),
    sort_order      INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT property_enum_values_unique UNIQUE (property_def_id, value)
);

GRANT SELECT, INSERT, UPDATE, DELETE ON property_enum_values TO oea_app;

CREATE TABLE metatype_property_mappings (
    id                   UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    metatype_id          UUID        NOT NULL REFERENCES metatypes (id),
    property_def_id      UUID        NOT NULL REFERENCES property_definitions (id),
    necessity            TEXT        NOT NULL CHECK (necessity IN ('mandatory', 'warning', 'optional')),
    valid_from           DATE        NOT NULL,
    default_value_text   TEXT,
    default_value_int    INT8,
    default_value_bool   BOOLEAN,
    default_value_date   DATE,
    default_value_ref    INTEGER,
    default_value_enum   TEXT,
    sort_order           INTEGER     NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by           BIGINT      REFERENCES persons (id),
    -- Every entry records its scope: entries of administrators are 'organization', also when they
    -- override the necessity of a package mapping (ADR-049); rows of a package keep the package scope.
    scope                TEXT        NOT NULL,
    effective_applied_at TIMESTAMPTZ,
    CONSTRAINT metatype_property_mappings_unique UNIQUE (metatype_id, property_def_id, valid_from),
    CONSTRAINT metatype_property_mappings_one_default CHECK (num_nonnulls(default_value_text, default_value_int,
        default_value_bool, default_value_date, default_value_ref, default_value_enum) <= 1),
    CONSTRAINT metatype_property_mappings_scope CHECK (scope IN ('built-in', 'imported', 'organization'))
);

-- entries whose effects (marks) the scheduled check still has to apply
CREATE INDEX metatype_property_mappings_pending ON metatype_property_mappings (valid_from)
    WHERE effective_applied_at IS NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON metatype_property_mappings TO oea_app;

-- Package imports (design D5); the batch ID is shared by the audit events of the import
CREATE TABLE metamodel_package_imports (
    id                    UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    package_id            TEXT        NOT NULL,
    package_version       TEXT        NOT NULL,
    publisher             TEXT        NOT NULL,
    batch_id              UUID        NOT NULL,
    imported_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    imported_by_person_id BIGINT      REFERENCES persons (id),
    imported_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    metatypes_created     INTEGER     NOT NULL CHECK (metatypes_created >= 0),
    metatypes_updated     INTEGER     NOT NULL CHECK (metatypes_updated >= 0),
    -- the packages of one metamodel file import share its batch ID (us-033-metamodel-file-import D11)
    CONSTRAINT metamodel_package_imports_batch_package UNIQUE (batch_id, package_id),
    CONSTRAINT metamodel_package_imports_one_actor
        CHECK ((imported_by_person_id IS NULL) <> (imported_by_admin_id IS NULL))
);

GRANT SELECT, INSERT, UPDATE ON metamodel_package_imports TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Repository (change us-141-entity-batch-upsert; docs/data-model.puml, ADR-016, ADR-019, ADR-022, ADR-026).
-- entity_connections follows with connections (US-141 AC2).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE entities (
    id                     SERIAL      PRIMARY KEY,
    metatype_id            UUID        NOT NULL REFERENCES metatypes (id),
    name                   TEXT        NOT NULL CHECK (btrim(name) <> '' AND length(name) <= 255),
    description            TEXT        NOT NULL DEFAULT '' CHECK (length(description) <= 2000),
    is_logical             BOOLEAN     NOT NULL DEFAULT true,
    version                INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    parent_entity_id       INTEGER     REFERENCES entities (id),
    is_structural_grouper  BOOLEAN     NOT NULL DEFAULT false,
    auto_created           BOOLEAN     NOT NULL DEFAULT false,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by             BIGINT      NOT NULL REFERENCES persons (id),
    updated_at             TIMESTAMPTZ,
    updated_by             BIGINT      REFERENCES persons (id),
    external_id            TEXT        CHECK (external_id <> ''),
    deleted_at             TIMESTAMPTZ,
    deleted_by             BIGINT      REFERENCES persons (id),
    deletion_reason        TEXT,
    deleted_with_entity_id INTEGER     REFERENCES entities (id),
    -- An entity or connection is imported when it carries the package it came from: the package ID,
    -- its version and its display name at the import. Only the content import (S21) sets the columns; no
    -- operation of the API does, so an entity created by any write path is own. All three are set or
    -- none. The existing grants of oea_app on entities cover the columns.
    source_package_id      TEXT        NULL,
    source_package_version TEXT        NULL,
    source_package_name    TEXT        NULL,
    CONSTRAINT entities_deleted_with_deleted
        CHECK (deleted_with_entity_id IS NULL OR deleted_at IS NOT NULL),
    CONSTRAINT entities_source_package_all_or_none CHECK (
        (source_package_id IS NULL AND source_package_version IS NULL AND source_package_name IS NULL)
        OR (source_package_id IS NOT NULL AND source_package_version IS NOT NULL AND source_package_name IS NOT NULL)),
    CONSTRAINT entities_source_package_id_format CHECK (source_package_id ~ '^[a-z0-9][a-z0-9-]{1,62}$'),
    CONSTRAINT entities_source_package_version_length CHECK (char_length(source_package_version) BETWEEN 1 AND 32),
    CONSTRAINT entities_source_package_name_length CHECK (char_length(source_package_name) BETWEEN 1 AND 200)
);

ALTER TABLE persons ADD CONSTRAINT persons_entity_id_fkey
    FOREIGN KEY (entity_id) REFERENCES entities (id);

ALTER TABLE persons ADD CONSTRAINT persons_mapped_entity_id_fkey
    FOREIGN KEY (mapped_entity_id) REFERENCES entities (id);

-- Deleted entities keep their external ID (ADR-019 decides about reuse)
CREATE UNIQUE INDEX entities_external_id ON entities (external_id) WHERE external_id IS NOT NULL;
CREATE INDEX entities_active ON entities (metatype_id) WHERE deleted_at IS NULL;
-- The default order of a catalog (name, then ID) and the keyset seek of its next page
CREATE INDEX entities_active_name ON entities (metatype_id, lower(name), id) WHERE deleted_at IS NULL;
CREATE INDEX entities_parent ON entities (parent_entity_id)
    WHERE deleted_at IS NULL AND parent_entity_id IS NOT NULL;
CREATE INDEX entities_deleted_with ON entities (deleted_with_entity_id) WHERE deleted_with_entity_id IS NOT NULL;
CREATE INDEX entities_deleted ON entities (deleted_at DESC, id DESC) WHERE deleted_at IS NOT NULL;

-- Runtime role: entities are never hard-deleted (ADR-019); removing a value deletes its row;
-- the history is append-only (no UPDATE, DELETE, TRUNCATE)
GRANT SELECT, INSERT, UPDATE ON entities TO oea_app;
GRANT USAGE ON SEQUENCE entities_id_seq TO oea_app;

CREATE TABLE entity_property_values (
    id              UUID    PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_id       INTEGER NOT NULL REFERENCES entities (id),
    property_def_id UUID    NOT NULL REFERENCES property_definitions (id),
    value_text      TEXT,
    value_int       INT8,
    value_bool      BOOLEAN,
    value_date      DATE,
    value_ref       INTEGER REFERENCES entities (id),
    value_enum      TEXT,
    CONSTRAINT entity_property_values_unique UNIQUE (entity_id, property_def_id),
    CONSTRAINT entity_property_values_one_value
        CHECK (num_nonnulls(value_text, value_int, value_bool, value_date, value_ref, value_enum) <= 1)
);

CREATE INDEX entity_property_values_property ON entity_property_values (property_def_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON entity_property_values TO oea_app;

-- Entity history (ADR-022 delta versioning, ADR-033 §10): append-only for the runtime role
CREATE TABLE entity_version_headers (
    id                    BIGSERIAL   PRIMARY KEY,
    entity_id             INTEGER     NOT NULL REFERENCES entities (id),
    version               INTEGER     NOT NULL CHECK (version >= 1),
    changed_by            BIGINT      NOT NULL REFERENCES persons (id),
    changed_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    restored_from_version INTEGER,
    change_reason         TEXT,
    restored_fields       TEXT[],
    CONSTRAINT entity_version_headers_unique UNIQUE (entity_id, version),
    CONSTRAINT entity_version_headers_restored_from
        CHECK (restored_from_version IS NULL OR (restored_from_version >= 1 AND restored_from_version < version)),
    CONSTRAINT entity_version_headers_reason
        CHECK (change_reason IS NULL OR (restored_from_version IS NOT NULL AND length(change_reason) <= 1000)),
    CONSTRAINT entity_version_headers_restored_fields
        CHECK (restored_fields IS NULL OR (restored_from_version IS NOT NULL AND cardinality(restored_fields) >= 1))
);

CREATE INDEX entity_version_headers_recent ON entity_version_headers (changed_at DESC, id DESC);

GRANT SELECT, INSERT ON entity_version_headers TO oea_app;
GRANT USAGE ON SEQUENCE entity_version_headers_id_seq TO oea_app;

CREATE TABLE entity_system_field_history (
    id             BIGSERIAL   PRIMARY KEY,
    entity_id      INTEGER     NOT NULL REFERENCES entities (id),
    entity_version INTEGER     NOT NULL,
    field_name     TEXT        NOT NULL,
    old_value      TEXT,
    new_value      TEXT,
    changed_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    changed_by     BIGINT      NOT NULL REFERENCES persons (id),
    CONSTRAINT entity_system_field_history_field_name_check
        CHECK (field_name IN ('name', 'description', 'is_logical', 'metatype_id', 'source_entity_id', 'target_entity_id',
                              'parent_entity_id'))
);

CREATE INDEX entity_system_field_history_entity ON entity_system_field_history (entity_id, entity_version);

GRANT SELECT, INSERT ON entity_system_field_history TO oea_app;
GRANT USAGE ON SEQUENCE entity_system_field_history_id_seq TO oea_app;

CREATE TABLE entity_property_value_history (
    id              BIGSERIAL   PRIMARY KEY,
    entity_id       INTEGER     NOT NULL REFERENCES entities (id),
    property_def_id UUID        NOT NULL REFERENCES property_definitions (id),
    entity_version  INTEGER     NOT NULL,
    value_text      TEXT,
    value_int       INT8,
    value_bool      BOOLEAN,
    value_date      DATE,
    value_ref       INTEGER     REFERENCES entities (id),
    value_enum      TEXT,
    changed_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    changed_by      BIGINT      NOT NULL REFERENCES persons (id),
    CONSTRAINT entity_property_value_history_one_value
        CHECK (num_nonnulls(value_text, value_int, value_bool, value_date, value_ref, value_enum) <= 1)
);

CREATE INDEX entity_property_value_history_entity ON entity_property_value_history (entity_id, entity_version);

GRANT SELECT, INSERT ON entity_property_value_history TO oea_app;
GRANT USAGE ON SEQUENCE entity_property_value_history_id_seq TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Catalogs (change us-046-create-catalog; docs/data-model.puml, business-objects/catalog.md, ADR-030, ADR-032).
-- Columns, joins, saved filters and saved views live in config (JSONB, ADR-030).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE catalogs (
    id                  UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name                TEXT        NOT NULL CHECK (name = btrim(name) AND name <> '' AND length(name) <= 255),
    description         TEXT        NOT NULL DEFAULT '' CHECK (length(description) <= 1000),
    primary_metatype_id UUID        NOT NULL REFERENCES metatypes (id),
    default_join_mode   TEXT        NOT NULL DEFAULT 'aggregate' CHECK (default_join_mode IN ('rows', 'aggregate')),
    scope               TEXT        NOT NULL DEFAULT 'instance' CHECK (scope IN ('instance', 'personal')),
    created_by          BIGINT      NOT NULL REFERENCES persons (id),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_modified_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_modified_by    BIGINT      NOT NULL REFERENCES persons (id),
    config              JSONB       NOT NULL
        DEFAULT '{"columns": [], "joinDefinitions": [], "savedFilters": [], "savedViews": []}',
    -- columns, joins, saved filters and saved views are parts of the JSONB config: one version per catalog
    version             INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1)
);

-- One namespace for both scopes, compared case-insensitively after trimming (REQ-043)
CREATE UNIQUE INDEX catalogs_name ON catalogs (lower(btrim(name)));
CREATE INDEX catalogs_created_by ON catalogs (created_by) WHERE scope = 'personal';

-- Runtime role: catalogs are deleted for real (us-184-delete-catalog D1; no architecture content)
GRANT SELECT, INSERT, UPDATE, DELETE ON catalogs TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Local role assignments (change us-144-local-role-assignments; ADR-032 DM-4; docs/data-model.puml).
-- Never hard-deleted: a revocation sets revoked_*; reaching valid_to expires the
-- assignment without a status change.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE role_assignments (
    id                   UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    person_id            BIGINT      NOT NULL REFERENCES persons (id),
    role_id              TEXT        NOT NULL REFERENCES authorization_roles (id),
    source               TEXT        NOT NULL DEFAULT 'local' CHECK (source IN ('local')),
    status               TEXT        NOT NULL DEFAULT 'granted'
        CHECK (status IN ('pending', 'granted', 'rejected', 'revoked')),
    valid_from           TIMESTAMPTZ NOT NULL DEFAULT now(),
    valid_to             TIMESTAMPTZ,
    reason               TEXT        CHECK (char_length(reason) <= 500),
    granted_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    granted_by_person_id BIGINT      REFERENCES persons (id),
    granted_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    -- SoD-3: the assignment combined metamodel and visibility administration (flag at creation)
    sod_conflict         BOOLEAN     NOT NULL DEFAULT false,
    -- Four-eyes approval (Q15, setting privilegedAssignmentApproval; US-150)
    approval_required    BOOLEAN     NOT NULL DEFAULT false,
    decided_at           TIMESTAMPTZ,
    decided_by_person_id BIGINT      REFERENCES persons (id),
    decided_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    decision_comment     TEXT        CHECK (char_length(decision_comment) <= 500),
    -- Revocation
    revoked_at           TIMESTAMPTZ,
    revoked_by_person_id BIGINT      REFERENCES persons (id),
    revoked_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    revocation_reason    TEXT        CHECK (char_length(revocation_reason) <= 500),
    -- Expiry recorded once in the audit trail (design D4)
    expiry_recorded_at   TIMESTAMPTZ,
    CONSTRAINT role_assignments_validity CHECK (valid_to IS NULL OR valid_to > valid_from),
    CONSTRAINT role_assignments_one_granter CHECK ((granted_by_person_id IS NULL) <> (granted_by_admin_id IS NULL)),
    CONSTRAINT role_assignments_not_self_granted CHECK (granted_by_person_id IS DISTINCT FROM person_id),
    CONSTRAINT role_assignments_revocation CHECK ((status = 'revoked') = (revoked_at IS NOT NULL)),
    CONSTRAINT role_assignments_one_revoker CHECK (
        revoked_at IS NULL OR ((revoked_by_person_id IS NULL) <> (revoked_by_admin_id IS NULL))),
    CONSTRAINT role_assignments_decision CHECK (
        NOT (approval_required AND status IN ('granted', 'rejected')) OR decided_at IS NOT NULL)
);

CREATE INDEX role_assignments_granted ON role_assignments (person_id) WHERE status = 'granted';

-- Runtime role: no DELETE (DM-4, no hard delete)
GRANT SELECT, INSERT, UPDATE ON role_assignments TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Passkeys of persons (change us-022-passkeys, design D2; docs/data-model.puml). A passkey is a local credential of type 'passkey' with the WebAuthn data of
-- WebAuthn4J (ADR-048); challenges of registrations and logins are kept until used or expired.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE passkey_credentials (
    credential_id            UUID    PRIMARY KEY REFERENCES local_credentials (id),
    -- the credential ID chosen by the authenticator; identifies the passkey at the login
    webauthn_credential_id   BYTEA   NOT NULL UNIQUE,
    -- AAGUID, credential ID and COSE public key (WebAuthn4J AttestedCredentialDataConverter)
    attested_credential_data BYTEA   NOT NULL,
    sign_count               BIGINT  NOT NULL DEFAULT 0 CHECK (sign_count >= 0),
    transports               TEXT[],
    backup_eligible          BOOLEAN NOT NULL,
    backed_up                BOOLEAN NOT NULL,
    label                    TEXT    CHECK (char_length(label) <= 64)
);

GRANT SELECT, INSERT, UPDATE ON passkey_credentials TO oea_app;

CREATE TABLE webauthn_challenges (
    id                   UUID        PRIMARY KEY,
    purpose              TEXT        NOT NULL CHECK (purpose IN ('registration', 'login', 'second-factor')),
    challenge            BYTEA       NOT NULL CHECK (octet_length(challenge) = 32),
    person_id            BIGINT      REFERENCES persons (id),
    login_transaction_id UUID        REFERENCES login_transactions (id) ON DELETE CASCADE,
    label                TEXT        CHECK (char_length(label) <= 64),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at           TIMESTAMPTZ NOT NULL,
    CONSTRAINT webauthn_challenges_owner CHECK (
        (purpose = 'login' AND person_id IS NULL AND login_transaction_id IS NULL)
        OR (purpose = 'registration' AND person_id IS NOT NULL AND login_transaction_id IS NULL)
        OR (purpose = 'second-factor' AND person_id IS NOT NULL AND login_transaction_id IS NOT NULL))
);

CREATE INDEX webauthn_challenges_expires_at ON webauthn_challenges (expires_at);

GRANT SELECT, INSERT, UPDATE, DELETE ON webauthn_challenges TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Editing of the metamodel through the API (change us-032-metatype-editing, design D3;
-- docs/data-model.puml).
-- ---------------------------------------------------------------------------------------------------------------------

-- Entities that miss a mandatory property mapped after they were written; cleared when the entity
-- gets a value or the property is removed from its metatype.
CREATE TABLE entity_mandatory_marks (
    entity_id       INTEGER     NOT NULL REFERENCES entities (id),
    property_def_id UUID        NOT NULL REFERENCES property_definitions (id),
    marked_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (entity_id, property_def_id)
);

CREATE INDEX entity_mandatory_marks_property ON entity_mandatory_marks (property_def_id);

GRANT SELECT, INSERT, DELETE ON entity_mandatory_marks TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Translated labels of metamodel content and the language of a person
-- (change us-140-dynamic-labels, design D2 and D6; ADR-025, ADR-049; docs/data-model.puml).
-- ---------------------------------------------------------------------------------------------------------------------

-- One row per element, field, locale and scope: package labels ('imported') and organization
-- labels are separate rows, so a re-import replaces only the package rows and the organization
-- label wins on the same key (ADR-049). The reference is polymorphic and has no foreign key;
-- every delete path of an element removes its rows in the same transaction.
CREATE TABLE i18n_entries (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_type TEXT        NOT NULL,
    entity_id   UUID        NOT NULL,
    locale      TEXT        NOT NULL CHECK (locale IN ('de', 'en', 'fr', 'it')),
    field       TEXT        NOT NULL,
    value       TEXT        NOT NULL,
    scope       TEXT        NOT NULL CHECK (scope IN ('imported', 'organization')),
    package_id  TEXT,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT i18n_entries_key UNIQUE (entity_type, entity_id, locale, field, scope),
    CONSTRAINT i18n_entries_origin CHECK ((scope = 'imported') = (package_id IS NOT NULL)),
    CONSTRAINT i18n_entries_entity_type_check
        CHECK (entity_type IN ('metatype', 'property_category', 'property_def', 'enum_value', 'architecture_layer',
                               'document_collection', 'document_chapter')),
    CONSTRAINT i18n_entries_field_check
        CHECK (field IN ('name', 'label', 'description', 'title', 'prompt')),
    CONSTRAINT i18n_entries_value_check
        CHECK (length(value) BETWEEN 1 AND CASE WHEN field IN ('description', 'prompt') THEN 2000 ELSE 200 END)
);

CREATE INDEX i18n_entries_locale ON i18n_entries (locale);
CREATE INDEX i18n_entries_entity ON i18n_entries (entity_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON i18n_entries TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Connections: entities of a connection metatype with a fixed source and target
-- (us-036-connection-metatypes D1; US-036, REQ-036, ADR-010).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE entity_connections (
    entity_id        INTEGER PRIMARY KEY REFERENCES entities (id),
    source_entity_id INTEGER NOT NULL REFERENCES entities (id),
    target_entity_id INTEGER NOT NULL REFERENCES entities (id)
);

CREATE INDEX entity_connections_source ON entity_connections (source_entity_id);
CREATE INDEX entity_connections_target ON entity_connections (target_entity_id);

GRANT SELECT, INSERT ON entity_connections TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Navigation tree: folders and their entries (change us-054-catalog-navigation-tree D1; US-054,
-- REQ-050, REQ-094, REQ-095, REQ-097; docs/data-model.puml, business-objects/tree-node.md).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE tree_nodes (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name        TEXT        NOT NULL CHECK (name = btrim(name) AND length(name) BETWEEN 1 AND 255),
    description TEXT        CHECK (length(description) <= 500),
    parent_id   UUID        REFERENCES tree_nodes (id) ON DELETE CASCADE,
    sort_order  INTEGER     NOT NULL DEFAULT 0,
    created_by  BIGINT      REFERENCES persons (id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- a folder: name, parent and position; an entry: folder and position
    version     INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    -- only the root, created below, has no creator
    CONSTRAINT tree_nodes_creator CHECK ((parent_id IS NULL) = (created_by IS NULL))
);

-- folder names are unique among their siblings regardless of case (BR-01)
CREATE UNIQUE INDEX tree_nodes_sibling_name
    ON tree_nodes (coalesce(parent_id, '00000000-0000-0000-0000-000000000000'), lower(name));
-- exactly one root (BR-02)
CREATE UNIQUE INDEX tree_nodes_single_root ON tree_nodes ((parent_id IS NULL)) WHERE parent_id IS NULL;
CREATE INDEX tree_nodes_parent ON tree_nodes (parent_id);

-- the root cannot be deleted (BR-02); deleting a folder deletes its subtree by the cascade (BR-05)
CREATE FUNCTION tree_nodes_keep_root() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path = public, pg_catalog
AS $$
BEGIN
    IF OLD.parent_id IS NULL THEN
        RAISE EXCEPTION 'the root folder cannot be deleted';
    END IF;
    RETURN OLD;
END
$$;
REVOKE ALL ON FUNCTION tree_nodes_keep_root() FROM PUBLIC;

CREATE TRIGGER tree_nodes_keep_root BEFORE DELETE ON tree_nodes
    FOR EACH ROW EXECUTE FUNCTION tree_nodes_keep_root();

GRANT SELECT, INSERT, UPDATE, DELETE ON tree_nodes TO oea_app;

CREATE TABLE tree_node_items (
    id            UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    tree_node_id  UUID        NOT NULL REFERENCES tree_nodes (id) ON DELETE CASCADE,
    item_type     TEXT        NOT NULL,
    -- soft reference without a foreign key: an entry never protects or deletes its target (REQ-095)
    reference_id  UUID,
    display_label TEXT        CHECK (display_label = btrim(display_label) AND length(display_label) BETWEEN 1 AND 255),
    sort_order    INTEGER     NOT NULL DEFAULT 0,
    created_by    BIGINT      NOT NULL REFERENCES persons (id),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    entity_id     INTEGER     REFERENCES entities (id),
    version       INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    -- an entity entry has exactly the entity reference, every other entry exactly the UUID reference
    CONSTRAINT tree_node_items_reference CHECK (
        CASE WHEN item_type = 'entity' THEN entity_id IS NOT NULL AND reference_id IS NULL
             ELSE reference_id IS NOT NULL AND entity_id IS NULL END),
    CONSTRAINT tree_node_items_item_type_check
        CHECK (item_type IN ('tree-node', 'entity', 'diagram', 'catalog', 'solution', 'dashboard'))
);

-- a target appears at most once per folder, but in any number of folders (BR-06, REQ-097)
CREATE UNIQUE INDEX tree_node_items_once_per_folder ON tree_node_items (tree_node_id, item_type, reference_id);
-- an entity appears at most once per folder, but in any number of folders (BR-06, REQ-097)
CREATE UNIQUE INDEX tree_node_items_entity_once_per_folder ON tree_node_items (tree_node_id, entity_id)
    WHERE entity_id IS NOT NULL;
CREATE INDEX tree_node_items_entity ON tree_node_items (entity_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON tree_node_items TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Read and write roles of a role-restricted property (change us-124-property-visibility D1;
-- REQ-124, ADR-032 §5; docs/data-model.puml). The mode and the scoping type
-- stay in property_definitions; the service checks that every write role is a read role.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE property_visibility_roles (
    property_def_id UUID NOT NULL REFERENCES property_definitions (id),
    role_id         TEXT NOT NULL REFERENCES authorization_roles (id),
    access          TEXT NOT NULL CHECK (access IN ('read', 'write')),
    PRIMARY KEY (property_def_id, role_id, access)
);

GRANT SELECT, INSERT, DELETE ON property_visibility_roles TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Account link and person metatype for connection-scoped visibility (change
-- us-127-connection-scoped-visibility D1; REQ-127, ADR-032 DM-7; docs/data-model.puml,
-- business-objects/person.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- the entity type whose elements represent persons; one row, present before the setup
CREATE TABLE visibility_settings (
    id                          SMALLINT PRIMARY KEY CHECK (id = 1),
    person_metatype_id          UUID     REFERENCES metatypes (id),
    -- one version for each independent part of the administration of visibility
    property_visibility_version INTEGER  NOT NULL DEFAULT 1 CHECK (property_visibility_version >= 1),
    override_roles_version      INTEGER  NOT NULL DEFAULT 1 CHECK (override_roles_version >= 1),
    person_metatype_version     INTEGER  NOT NULL DEFAULT 1 CHECK (person_metatype_version >= 1),
    history_visibility_version  INTEGER  NOT NULL DEFAULT 1 CHECK (history_visibility_version >= 1)
);

GRANT SELECT, UPDATE ON visibility_settings TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Solutions as containers of change initiatives, in project mode (us-038-create-solution D1, D2;
-- US-038, REQ-038), and the permission and built-in role that create them (ADR-032 amendment
-- 2026-11-12).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE solutions (
    id              UUID        PRIMARY KEY,
    name            TEXT        NOT NULL CHECK (length(name) BETWEEN 1 AND 255),
    description     TEXT        CHECK (length(description) <= 2000),
    status          TEXT        NOT NULL DEFAULT 'draft'
        CHECK (status IN ('draft', 'proposed', 'approved', 'in-progress', 'implemented', 'archived')),
    -- plateau mode follows in S14; the foreign keys to plateaus come with that table
    from_plateau_id UUID,
    to_plateau_id   UUID,
    owner_id        BIGINT      NOT NULL REFERENCES persons (id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by      BIGINT      NOT NULL REFERENCES persons (id),
    -- BR-01: both plateau references or none
    CONSTRAINT solutions_plateaus_both_or_none CHECK ((from_plateau_id IS NULL) = (to_plateau_id IS NULL))
);

ALTER TABLE metamodel_configurations ADD CONSTRAINT metamodel_configurations_solution_fk
    FOREIGN KEY (solution_id) REFERENCES solutions (id);

-- names are stored trimmed, so lower(name) is the case-insensitive comparison; partial over
-- non-archived solutions once archiving exists (S12)
CREATE UNIQUE INDEX solutions_name_unique ON solutions (lower(name));
CREATE INDEX solutions_to_plateau ON solutions (to_plateau_id);

GRANT SELECT, INSERT, UPDATE (status), UPDATE (from_plateau_id) ON solutions TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Entity deltas of a solution in project mode (us-040-entity-deltas D1; US-040, US-042, REQ-040).
-- A delta `new` carries the proposed entity itself and has no entity row before the go-live (S14,
-- owner decision 2026-11-12); `retiring` names an entity of the baseline.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE entity_deltas (
    id                    UUID        PRIMARY KEY,
    solution_id           UUID        NOT NULL REFERENCES solutions (id),
    delta_type            TEXT        NOT NULL CHECK (delta_type IN ('new', 'modified', 'retiring')),
    -- null for new until the go-live
    entity_id             INTEGER     REFERENCES entities (id),
    -- new only: the proposed entity
    metatype_id           UUID        REFERENCES metatypes (id),
    name                  TEXT        CHECK (length(name) BETWEEN 1 AND 255),
    description           TEXT        CHECK (length(description) <= 2000),
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by            BIGINT      NOT NULL REFERENCES persons (id),
    -- the last edit of a delta `modified` (updateSolutionDelta); the column grant also allows locking
    -- the delta row during an edit
    updated_at            TIMESTAMPTZ,
    updated_by            BIGINT      REFERENCES persons (id),
    -- the values in entity_delta_property_values count as part of the delta
    version               INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    name_edited_by        BIGINT      REFERENCES persons (id),
    description_edited_by BIGINT      REFERENCES persons (id),
    CONSTRAINT entity_deltas_new_shape CHECK (
        (delta_type = 'new') = (metatype_id IS NOT NULL AND name IS NOT NULL)
        AND (delta_type = 'new' OR entity_id IS NOT NULL))
);

CREATE INDEX entity_deltas_solution ON entity_deltas (solution_id);
-- one delta per entity and solution; one new delta per metatype and name (case-insensitive)
CREATE UNIQUE INDEX entity_deltas_entity_unique ON entity_deltas (solution_id, entity_id)
    WHERE entity_id IS NOT NULL;
CREATE UNIQUE INDEX entity_deltas_new_unique ON entity_deltas (solution_id, metatype_id, lower(name))
    WHERE delta_type = 'new';
-- The conflicts of a delta are read by entity across all solutions.
CREATE INDEX entity_deltas_entity ON entity_deltas (entity_id) WHERE entity_id IS NOT NULL;

-- The application may replace name and description of a delta and the persons at them. The metatype stays without a
-- grant: another type is another entity. `updated_at`, `updated_by`, `entity_id` and `version` change with the edits and the go-live.
GRANT SELECT, INSERT, DELETE, UPDATE (updated_at, updated_by), UPDATE (entity_id), UPDATE (version), UPDATE (name, description, name_edited_by, description_edited_by) ON entity_deltas TO oea_app;

-- typed values like entity_property_values (ADR-022)
CREATE TABLE entity_delta_property_values (
    id                UUID    PRIMARY KEY,
    delta_id          UUID    NOT NULL REFERENCES entity_deltas (id) ON DELETE CASCADE,
    property_def_id   UUID    REFERENCES property_definitions (id),
    after_value_text  TEXT,
    after_value_int   INT8,
    after_value_bool  BOOLEAN,
    after_value_date  DATE,
    after_value_ref   INTEGER REFERENCES entities (id),
    after_value_enum  TEXT,
    system_field      TEXT    CHECK (system_field IN ('name', 'description')),
    before_value_text TEXT,
    before_value_int  INT8,
    before_value_bool BOOLEAN,
    before_value_date DATE,
    before_value_ref  INTEGER REFERENCES entities (id),
    before_value_enum TEXT,
    edited_by         BIGINT  REFERENCES persons (id),
    CONSTRAINT entity_delta_property_values_unique UNIQUE (delta_id, property_def_id),
    CONSTRAINT entity_delta_property_values_field CHECK (num_nonnulls(property_def_id, system_field) = 1),
    CONSTRAINT entity_delta_property_values_after CHECK (num_nonnulls(after_value_text, after_value_int,
        after_value_bool, after_value_date, after_value_ref, after_value_enum) <= 1),
    CONSTRAINT entity_delta_property_values_before CHECK (num_nonnulls(before_value_text, before_value_int,
        before_value_bool, before_value_date, before_value_ref, before_value_enum) <= 1)
);

CREATE UNIQUE INDEX entity_delta_property_values_system_field
    ON entity_delta_property_values (delta_id, system_field) WHERE system_field IS NOT NULL;

GRANT SELECT, INSERT, DELETE ON entity_delta_property_values TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- History visibility per authorization role and metatype (change us-098-entity-history D3;
-- US-098, REQ-098, owner decision 2026-11-14; docs/data-model.puml).
-- Only `hide` is stored: a combination without a row is `show-restricted`, the default.
-- Deleting a role removes its rows; a package re-import does not touch the table.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE history_visibility_settings (
    role_id     TEXT NOT NULL REFERENCES authorization_roles (id) ON DELETE CASCADE,
    metatype_id UUID NOT NULL REFERENCES metatypes (id),
    mode        TEXT NOT NULL CHECK (mode = 'hide'),
    PRIMARY KEY (role_id, metatype_id)
);

GRANT SELECT, INSERT, DELETE ON history_visibility_settings TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Service accounts and their client secrets (change us-142-service-accounts D1, D5; US-142,
-- US-149, REQ-155, REQ-176; docs/data-model.puml, business-objects/machine-credential.md).
--
--
-- A service account is a person with person_type 'service-account'. Each secret version is a
-- row of machine_credentials: a rotation inserts a row with the same client_id and marks the
-- previous one 'rotated'; at most one row per client_id is active.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE machine_credentials (
    id                   UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id            UUID        NOT NULL,
    person_id            BIGINT      NOT NULL REFERENCES persons (id),
    client_secret_hash   TEXT        NOT NULL,
    status               TEXT        NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'rotated', 'revoked')),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by_person_id BIGINT      REFERENCES persons (id),
    created_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    expires_at           TIMESTAMPTZ NOT NULL,
    last_used_at         TIMESTAMPTZ,
    revoked_at           TIMESTAMPTZ,
    revoked_by_person_id BIGINT      REFERENCES persons (id),
    revoked_by_admin_id  UUID        REFERENCES system_admin_accounts (id),
    CONSTRAINT machine_credentials_expiry CHECK (expires_at > created_at),
    CONSTRAINT machine_credentials_revocation CHECK ((status = 'active') = (revoked_at IS NULL))
);

CREATE UNIQUE INDEX machine_credentials_one_active ON machine_credentials (client_id) WHERE status = 'active';
CREATE INDEX machine_credentials_person ON machine_credentials (person_id);

-- a foreign key cannot check the type of the referenced person
CREATE FUNCTION machine_credentials_require_service_account() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path = public, pg_catalog
AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM persons WHERE id = NEW.person_id AND person_type = 'service-account') THEN
        RAISE EXCEPTION 'machine credentials belong to service accounts only (REQ-176)';
    END IF;
    IF EXISTS (SELECT 1 FROM machine_credentials WHERE client_id = NEW.client_id AND person_id <> NEW.person_id) THEN
        RAISE EXCEPTION 'a client_id belongs to one service account';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER machine_credentials_service_account
    BEFORE INSERT OR UPDATE OF person_id, client_id ON machine_credentials
    FOR EACH ROW EXECUTE FUNCTION machine_credentials_require_service_account();

GRANT SELECT, INSERT, UPDATE ON machine_credentials TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Access tokens of service accounts (change s12-client-credentials-token D2; ADR-050, REQ-176;
-- docs/data-model.puml, business-objects/machine-credential.md).
--
-- A token is opaque: only its SHA-256 hash is stored, with the client, the secret version that
-- obtained it, its issue time, its expiry 900 seconds later and its revocation. Expired tokens
-- are deleted by the cleanup job one day after their expiry.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE access_tokens (
    id                UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    token_hash        BYTEA       NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
    client_id         UUID        NOT NULL,
    credential_id     UUID        NOT NULL REFERENCES machine_credentials (id),
    issued_at         TIMESTAMPTZ NOT NULL,
    expires_at        TIMESTAMPTZ NOT NULL,
    revoked_at        TIMESTAMPTZ,
    revocation_reason TEXT        CHECK (revocation_reason IN ('rotation', 'deactivation')),
    -- The first read of the audit log with this token was recorded as audit.read (us-182-read-audit-log, D4)
    audit_read_recorded_at TIMESTAMPTZ,
    CONSTRAINT access_tokens_lifetime CHECK (expires_at = issued_at + interval '900 seconds'),
    CONSTRAINT access_tokens_revocation CHECK ((revoked_at IS NULL) = (revocation_reason IS NULL))
);

CREATE INDEX access_tokens_client ON access_tokens (client_id);
CREATE INDEX access_tokens_expiry ON access_tokens (expires_at);

GRANT SELECT, INSERT, UPDATE, DELETE ON access_tokens TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Go-live of a solution in project mode (change us-152-solution-go-live D1; US-152;
-- docs/data-model.puml, business-objects/solution.md).
--
-- A delta `new` records the entity the go-live created for it. The go-live sets the status of the
-- solution, and soft-deletes entities of deltas `retiring` (ADR-019). Metamodel violations taken
-- live are stored as open issues of the solution.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE solution_open_issues (
    id              UUID        PRIMARY KEY,
    solution_id     UUID        NOT NULL REFERENCES solutions (id),
    entity_id       INTEGER     NOT NULL REFERENCES entities (id),
    field           TEXT        NOT NULL CHECK (length(field) BETWEEN 1 AND 64),
    property_def_id UUID,
    kind            TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolution      TEXT        CHECK (resolution IN ('value', 'removed')),
    resolved_at     TIMESTAMPTZ,
    resolved_by     BIGINT      REFERENCES persons (id),
    kept_value      TEXT,
    CONSTRAINT solution_open_issues_unique UNIQUE (solution_id, entity_id, field),
    CONSTRAINT solution_open_issues_kind_check
        CHECK (kind IN ('mandatory-missing', 'invalid-value', 'not-in-metamodel')),
    CONSTRAINT solution_open_issues_resolved
        CHECK (num_nonnulls(resolution, resolved_at, resolved_by) IN (0, 3)),
    CONSTRAINT solution_open_issues_kept
        CHECK ((kind = 'not-in-metamodel') = (kept_value IS NOT NULL))
);

CREATE INDEX solution_open_issues_entity ON solution_open_issues (entity_id);
CREATE INDEX solution_open_issues_unresolved ON solution_open_issues (entity_id)
    WHERE resolution IS NULL;

GRANT SELECT, INSERT, UPDATE (resolution, resolved_at, resolved_by) ON solution_open_issues TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Open issues blocking and resolvable, and snapshots of metamodel changes in solutions (change
-- us-153-open-issues D1; US-153, US-154; docs/data-model.puml, business-objects/solution.md).
--
--
-- An open issue is resolved with a value or by removing it, with person and time; an automatic
-- resolution is computed on read and never stored. An issue `not-in-metamodel` keeps the value
-- that the go-live could not write. A snapshot keeps a property, or one enumeration value, of an
-- instance metatype for one solution after a metamodel change removed it (decision `keep`).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE solution_metamodel_snapshots (
    id              UUID        PRIMARY KEY,
    solution_id     UUID        NOT NULL REFERENCES solutions (id),
    metatype_id     UUID        NOT NULL REFERENCES metatypes (id),
    property_def_id UUID        NOT NULL REFERENCES property_definitions (id) ON DELETE RESTRICT,
    -- null keeps the whole property; a value keeps one deleted enumeration value
    enum_value      TEXT        CHECK (length(enum_value) BETWEEN 1 AND 255),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by      BIGINT      NOT NULL REFERENCES persons (id)
);

CREATE UNIQUE INDEX solution_metamodel_snapshots_unique
    ON solution_metamodel_snapshots (solution_id, metatype_id, property_def_id, coalesce(enum_value, ''));
CREATE INDEX solution_metamodel_snapshots_property ON solution_metamodel_snapshots (property_def_id);

GRANT SELECT, INSERT, DELETE ON solution_metamodel_snapshots TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Plateaus of plateau mode (us-084-plateaus D1; US-084, US-085, US-089, US-155): at most one
-- baseline, a predecessor and a basis for target and transition plateaus, the foreign keys from
-- solutions, and the permission plateau:write (owner decisions 2026-11-17).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE plateaus (
    id                  UUID        PRIMARY KEY,
    name                TEXT        NOT NULL CHECK (length(name) BETWEEN 1 AND 255),
    description         TEXT        CHECK (length(description) <= 2000),
    status              TEXT        NOT NULL CHECK (status IN ('baseline', 'transition', 'target', 'realized')),
    succeeds            UUID        REFERENCES plateaus (id),
    basis               TEXT        CHECK (basis IN ('catalog', 'predecessor')),
    valid_from          DATE,
    valid_to            DATE,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by          BIGINT      NOT NULL REFERENCES persons (id),
    updated_at          TIMESTAMPTZ,
    updated_by          BIGINT      REFERENCES persons (id),
    version             INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    -- The blueprint of a plateau: the reference architecture it links to. No check on the status of the plateau
    -- or of the reference architecture (the service checks the approval at the write); a link to an entity that is
    -- removed for good is cleared.
    blueprint_entity_id INTEGER     NULL REFERENCES entities (id) ON DELETE SET NULL,
    -- a baseline has neither predecessor nor basis, a target or transition both; a realized
    -- plateau keeps what it had
    CONSTRAINT plateaus_baseline_shape CHECK (status <> 'baseline' OR (succeeds IS NULL AND basis IS NULL)),
    CONSTRAINT plateaus_planned_shape CHECK (status NOT IN ('target', 'transition')
        OR (succeeds IS NOT NULL AND basis IS NOT NULL)),
    -- longer cycles are checked by the service, a check cannot follow the chain
    CONSTRAINT plateaus_not_own_predecessor CHECK (succeeds <> id)
);

ALTER TABLE solutions ADD CONSTRAINT solutions_from_plateau
    FOREIGN KEY (from_plateau_id) REFERENCES plateaus (id);

ALTER TABLE solutions ADD CONSTRAINT solutions_to_plateau
    FOREIGN KEY (to_plateau_id) REFERENCES plateaus (id);

-- names are stored trimmed, so lower(name) is the case-insensitive comparison
CREATE UNIQUE INDEX plateaus_name_unique ON plateaus (lower(name));
-- BR-01 of the plateau: at most one baseline
CREATE UNIQUE INDEX plateaus_one_baseline ON plateaus (status) WHERE status = 'baseline';
CREATE INDEX plateaus_succeeds ON plateaus (succeeds);
CREATE INDEX plateaus_blueprint_entity ON plateaus (blueprint_entity_id);

-- status and valid_to change with the go-live of the plateau
GRANT SELECT, INSERT, UPDATE (name, description, valid_from, succeeds, basis, updated_at, updated_by), UPDATE (status, valid_from, valid_to), UPDATE (version), UPDATE (blueprint_entity_id) ON plateaus TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Generic viewpoints of the instance (us-090-viewpoints D1; US-090, US-093, UC-12): a name, a
-- description, and the element and connection metatypes that belong to the view. Notations follow
-- with the diagrams (owner decision 2026-11-17).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE viewpoints (
    id                     UUID        PRIMARY KEY,
    name                   TEXT        NOT NULL CHECK (length(name) BETWEEN 1 AND 255),
    description            TEXT        CHECK (length(description) <= 1000),
    version                INTEGER     NOT NULL DEFAULT 1,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by             BIGINT      NOT NULL REFERENCES persons (id),
    updated_at             TIMESTAMPTZ,
    updated_by             BIGINT      REFERENCES persons (id),
    -- Existing viewpoints get the neutral notation and stay user-defined through the defaults.
    notation               TEXT        NOT NULL DEFAULT 'generic'
        CONSTRAINT viewpoints_notation_check CHECK (notation IN ('generic', 'archimate3', 'uml', 'bpmn2')),
    viewpoint_type         TEXT        NOT NULL DEFAULT 'user-defined'
        CONSTRAINT viewpoints_viewpoint_type_check CHECK (viewpoint_type IN ('system-defined', 'user-defined')),
    source_package_id      TEXT,
    source_package_version TEXT,
    -- The override per viewpoint: true, false, or NULL for the global setting
    ask_new_parent         BOOLEAN     NULL,
    -- The course of new connections per viewpoint
    default_routing        TEXT        NOT NULL DEFAULT 'orthogonal'
        CONSTRAINT viewpoints_default_routing_check CHECK (default_routing IN ('straight', 'curved', 'orthogonal')),
    -- a viewpoint is system-defined exactly when a package installed it (BR-02)
    CONSTRAINT viewpoints_origin
        CHECK ((viewpoint_type = 'system-defined') = (source_package_id IS NOT NULL))
);

-- names are stored trimmed, so lower(name) is the case-insensitive comparison
CREATE UNIQUE INDEX viewpoints_name_unique ON viewpoints (lower(name));
CREATE INDEX viewpoints_source_package ON viewpoints (source_package_id) WHERE source_package_id IS NOT NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON viewpoints TO oea_app;

-- a deleted metatype leaves the viewpoints that allow it; the kind (element or connection) and
-- the configuration are checked by the service
CREATE TABLE viewpoint_metatypes (
    viewpoint_id UUID NOT NULL REFERENCES viewpoints (id) ON DELETE CASCADE,
    metatype_id  UUID NOT NULL REFERENCES metatypes (id) ON DELETE CASCADE,
    PRIMARY KEY (viewpoint_id, metatype_id)
);

CREATE INDEX viewpoint_metatypes_metatype ON viewpoint_metatypes (metatype_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON viewpoint_metatypes TO oea_app;

CREATE TABLE viewpoint_connection_types (
    viewpoint_id UUID NOT NULL REFERENCES viewpoints (id) ON DELETE CASCADE,
    metatype_id  UUID NOT NULL REFERENCES metatypes (id) ON DELETE CASCADE,
    PRIMARY KEY (viewpoint_id, metatype_id)
);

CREATE INDEX viewpoint_connection_types_metatype ON viewpoint_connection_types (metatype_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON viewpoint_connection_types TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Notation, system-defined viewpoints and the notation mapping (us-091-viewpoint-notations D1;
-- US-091, US-092, REQ-090 to REQ-092; docs/data-model.puml, business-objects/viewpoint.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- the optional notation mapping: one notation element per allowed metatype (BR-06, BR-07); the
-- service checks that the metatype is allowed and that the element fits the notation
CREATE TABLE viewpoint_mappings (
    viewpoint_id     UUID NOT NULL REFERENCES viewpoints (id) ON DELETE CASCADE,
    metatype_id      UUID NOT NULL REFERENCES metatypes (id) ON DELETE CASCADE,
    notation_element TEXT NOT NULL CHECK (length(notation_element) BETWEEN 1 AND 100),
    visual_hint      TEXT CHECK (visual_hint ~ '^#[0-9a-fA-F]{6}$'),
    PRIMARY KEY (viewpoint_id, metatype_id)
);

CREATE INDEX viewpoint_mappings_metatype ON viewpoint_mappings (metatype_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON viewpoint_mappings TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Dashboards and their widgets (change us-055-dashboards; docs/data-model.puml, business-objects/dashboard.md,
-- ADR-030, ADR-032). The configuration of a widget lives in config (JSONB): for a text widget
-- {content}, for a table widget {catalogId, savedViewId, pageSize}; the service validates it.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE dashboards (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name        TEXT        NOT NULL CHECK (name = btrim(name) AND name <> '' AND length(name) <= 200),
    description TEXT        NOT NULL DEFAULT '' CHECK (length(description) <= 1000),
    scope       TEXT        NOT NULL CHECK (scope IN ('instance', 'personal')),
    owner_id    BIGINT      NOT NULL REFERENCES persons (id),
    version     INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by  BIGINT      NOT NULL REFERENCES persons (id),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by  BIGINT      NOT NULL REFERENCES persons (id)
);

-- Names are unique among the shared dashboards and among the personal dashboards of one owner,
-- compared case-insensitively after trimming (BR-01, US-055 AC2)
CREATE UNIQUE INDEX dashboards_instance_name ON dashboards (lower(btrim(name))) WHERE scope = 'instance';
CREATE UNIQUE INDEX dashboards_personal_name ON dashboards (owner_id, lower(btrim(name))) WHERE scope = 'personal';
CREATE INDEX dashboards_owner ON dashboards (owner_id) WHERE scope = 'personal';

-- Runtime role: dashboards are deleted for real, together with their widgets (no architecture content)
GRANT SELECT, INSERT, UPDATE, DELETE ON dashboards TO oea_app;

CREATE TABLE dashboard_widgets (
    id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    dashboard_id UUID        NOT NULL REFERENCES dashboards (id) ON DELETE CASCADE,
    type         TEXT        NOT NULL CHECK (type IN ('kpi', 'chart', 'table', 'text')),
    title        TEXT        NOT NULL CHECK (title = btrim(title) AND title <> '' AND length(title) <= 150),
    col          INTEGER     NOT NULL CHECK (col BETWEEN 1 AND 12),
    width        INTEGER     NOT NULL CHECK (width BETWEEN 1 AND 12),
    grid_row     INTEGER     NOT NULL CHECK (grid_row BETWEEN 1 AND 500),
    height       INTEGER     NOT NULL CHECK (height BETWEEN 1 AND 6),
    config       JSONB       NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by   BIGINT      NOT NULL REFERENCES persons (id),
    CONSTRAINT dashboard_widgets_grid CHECK (col + width <= 13)
);

CREATE INDEX dashboard_widgets_dashboard ON dashboard_widgets (dashboard_id);
-- the dashboards that show a catalog keep it from being deleted (us-184-delete-catalog D2)
CREATE INDEX dashboard_widgets_catalog ON dashboard_widgets ((config ->> 'catalogId')) WHERE type = 'table';

GRANT SELECT, INSERT, UPDATE, DELETE ON dashboard_widgets TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Architecture layers of the metamodel (change s17-architecture-layers D1; US-057 AC4, REQ-053 BR-04,
-- ADR-017; docs/data-model.puml, business-objects/metamodel-configuration.md).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE architecture_layers (
    id                     UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    config_id              UUID        NOT NULL DEFAULT '00000000-0000-0000-0000-000000000001'
        REFERENCES metamodel_configurations (id)
        CONSTRAINT architecture_layers_instance
        CHECK (config_id = '00000000-0000-0000-0000-000000000001'),
    name                   TEXT        NOT NULL CONSTRAINT architecture_layers_name
        CHECK (name = btrim(name) AND length(name) BETWEEN 1 AND 100),
    sort_order             INTEGER     NOT NULL CONSTRAINT architecture_layers_sort_order CHECK (sort_order >= 0),
    version                INTEGER     NOT NULL DEFAULT 1 CONSTRAINT architecture_layers_version CHECK (version >= 1),
    scope                  TEXT        NOT NULL DEFAULT 'organization'
        CONSTRAINT architecture_layers_scope CHECK (scope IN ('imported', 'organization')),
    source_package_id      TEXT,
    source_package_version TEXT,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by             BIGINT      REFERENCES persons (id),
    updated_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by             BIGINT      REFERENCES persons (id),
    CONSTRAINT architecture_layers_origin CHECK ((scope = 'imported') = (source_package_id IS NOT NULL)
                                                 AND (source_package_id IS NULL) = (source_package_version IS NULL))
);

ALTER TABLE metatypes ADD CONSTRAINT metatypes_architecture_layer
    FOREIGN KEY (architecture_layer_id) REFERENCES architecture_layers (id);

-- the name is unique regardless of case and surrounding blanks (BR-18)
CREATE UNIQUE INDEX architecture_layers_name_unique ON architecture_layers (config_id, lower(btrim(name)));
CREATE INDEX architecture_layers_source_package ON architecture_layers (source_package_id)
    WHERE source_package_id IS NOT NULL;

-- Runtime role: organization layers are deleted for real; the 20-layer limit is checked by the service
GRANT SELECT, INSERT, UPDATE, DELETE ON architecture_layers TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Default sizes per allowed metatype of a viewpoint, in pt (s17-viewpoint-default-sizes D1;
-- UC-10, UC-12, US-091; docs/data-model.puml, business-objects/viewpoint.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- an element metatype has a width and a height, a connection metatype a length (all 1 to 2000 pt)
CREATE TABLE viewpoint_sizes (
    viewpoint_id UUID    NOT NULL REFERENCES viewpoints (id) ON DELETE CASCADE,
    metatype_id  UUID    NOT NULL REFERENCES metatypes (id) ON DELETE CASCADE,
    width_pt     INTEGER CHECK (width_pt  BETWEEN 1 AND 2000),
    height_pt    INTEGER CHECK (height_pt BETWEEN 1 AND 2000),
    length_pt    INTEGER CHECK (length_pt BETWEEN 1 AND 2000),
    PRIMARY KEY (viewpoint_id, metatype_id),
    CHECK ((width_pt IS NOT NULL AND height_pt IS NOT NULL AND length_pt IS NULL)
        OR (width_pt IS NULL AND height_pt IS NULL AND length_pt IS NOT NULL))
);

CREATE INDEX viewpoint_sizes_metatype ON viewpoint_sizes (metatype_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON viewpoint_sizes TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Diagrams as objects (change us-074-diagrams; docs/data-model.puml, business-objects/diagram.md, ADR-030,
-- ADR-032).
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE diagrams (
    id            UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name          TEXT        NOT NULL CHECK (name = btrim(name) AND name <> '' AND length(name) <= 200),
    description   TEXT        CHECK (length(description) <= 2000),
    -- no cascade: the service deletes and audits the diagrams before it deletes their viewpoint
    viewpoint_id  UUID        NOT NULL REFERENCES viewpoints (id),
    version       INTEGER     NOT NULL DEFAULT 1 CHECK (version >= 1),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by    BIGINT      NOT NULL REFERENCES persons (id),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by    BIGINT      NOT NULL REFERENCES persons (id),
    deleted_at    TIMESTAMPTZ,
    deleted_by    BIGINT      REFERENCES persons (id),
    -- The counter of the operations of a diagram: gap-free, because a rollback also reverts it (design D4). The row lock
    -- of the diagram serializes its writers.
    operation_seq BIGINT      NOT NULL DEFAULT 0 CONSTRAINT diagrams_operation_seq_check CHECK (operation_seq >= 0),
    CONSTRAINT diagrams_deleted_check CHECK ((deleted_at IS NULL) = (deleted_by IS NULL))
);

-- Names are stored trimmed, so lower(name) is the comparison ignoring case (as viewpoints_name_unique);
-- the name of a deleted diagram is free again (design D8 of us-074-diagrams)
CREATE UNIQUE INDEX diagrams_name_unique ON diagrams (lower(name)) WHERE deleted_at IS NULL;
CREATE INDEX diagrams_viewpoint ON diagrams (viewpoint_id);

-- Runtime role: a deleted diagram is marked and stays restorable; it is removed for good only with its viewpoint
GRANT SELECT, INSERT, UPDATE, DELETE ON diagrams TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Shapes of a diagram (change us-074-diagram-canvas; docs/data-model.puml, business-objects/diagram.md, ADR-019,
-- ADR-030). Position and size are in pt with at most two decimals; the layout of a diagram is
-- replaced as a whole on each save.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE diagram_shapes (
    -- generated by the client and stable across saves, so that comments and connections can anchor to it later
    id              UUID         PRIMARY KEY,
    diagram_id      UUID         NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    -- no cascade: entities are never removed for good in v1.0 (ADR-019); a deleted entity hides its shapes
    entity_id       INTEGER      NOT NULL REFERENCES entities (id),
    x_pt            NUMERIC(9,2) NOT NULL CHECK (x_pt BETWEEN -100000 AND 100000),
    y_pt            NUMERIC(9,2) NOT NULL CHECK (y_pt BETWEEN -100000 AND 100000),
    width_pt        NUMERIC(7,2) NOT NULL,
    height_pt       NUMERIC(7,2) NOT NULL,
    -- the drawing order: the index in the save request, the highest is drawn on top
    z_order         INTEGER      NOT NULL CHECK (z_order >= 0),
    -- A shape may lie in another shape of the same diagram (a container). SET NULL, not CASCADE: the save deletes the
    -- removed shapes before it upserts the others, so a cascade would delete a nested shape that the request keeps
    -- under another container, and the hidden shapes of deleted entities nested in a removed container. The service
    -- checks the same diagram, the drawing order, the depth, cycles and containment.
    parent_shape_id UUID         NULL REFERENCES diagram_shapes (id) ON DELETE SET NULL,
    collapsed       BOOLEAN      NOT NULL DEFAULT false,
    orientation     TEXT         NOT NULL DEFAULT 'horizontal'
        CHECK (orientation IN ('horizontal', 'vertical')),
    CONSTRAINT diagram_shapes_width_pt_check CHECK (width_pt BETWEEN 1 AND 10000),
    CONSTRAINT diagram_shapes_height_pt_check CHECK (height_pt BETWEEN 1 AND 10000)
);

CREATE INDEX diagram_shapes_diagram ON diagram_shapes (diagram_id);
CREATE INDEX diagram_shapes_entity ON diagram_shapes (entity_id);
CREATE INDEX diagram_shapes_parent ON diagram_shapes (parent_shape_id) WHERE parent_shape_id IS NOT NULL;

-- Runtime role: the save replaces the shapes of a diagram
GRANT SELECT, INSERT, UPDATE, DELETE ON diagram_shapes TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Edges of a diagram (change us-074-diagram-connections; docs/data-model.puml, business-objects/diagram.md, ADR-019,
-- ADR-030). An edge shows a connection from a shape of its source entity to a shape of its target
-- entity; the bend points are in pt with at most two decimals. The edges of a diagram are replaced as a whole on each
-- save, like its shapes.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE diagram_edges (
    -- generated by the client and stable across saves
    id              UUID    PRIMARY KEY,
    diagram_id      UUID    NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    -- no cascade: entities are never removed for good in v1.0 (ADR-019); a deleted connection hides its edges
    connection_id   INTEGER NOT NULL REFERENCES entities (id),
    -- removing a shape removes its edges
    source_shape_id UUID    NOT NULL REFERENCES diagram_shapes (id) ON DELETE CASCADE,
    target_shape_id UUID    NOT NULL REFERENCES diagram_shapes (id) ON DELETE CASCADE,
    -- [[x, y], ...] in pt from source to target, at most 50 (checked by the service)
    points          JSONB   NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(points) = 'array'),
    -- The course of an edge. The default only fills the rows that exist; it is dropped again, so that every write names it.
    routing         TEXT    NOT NULL
        CONSTRAINT diagram_edges_routing_check CHECK (routing IN ('straight', 'curved', 'orthogonal'))
);

CREATE INDEX diagram_edges_diagram ON diagram_edges (diagram_id);
CREATE INDEX diagram_edges_connection ON diagram_edges (connection_id);

-- Runtime role: the save replaces the edges of a diagram
GRANT SELECT, INSERT, UPDATE, DELETE ON diagram_edges TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Nested shapes, hierarchy lines and the setting "Ask for a new parent" (change us-074-diagram-nesting;
-- docs/data-model.puml, business-objects/diagram.md, ADR-019, ADR-030).
-- ---------------------------------------------------------------------------------------------------------------------

-- A line from a container shape to the shape of a child entity that the diagram shows elsewhere; shown only while
-- the hierarchy holds. Replaced as a whole on each save, like the edges.
CREATE TABLE diagram_hierarchy_lines (
    id              UUID PRIMARY KEY,
    diagram_id      UUID NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    parent_shape_id UUID NOT NULL REFERENCES diagram_shapes (id) ON DELETE CASCADE,
    child_shape_id  UUID NOT NULL REFERENCES diagram_shapes (id) ON DELETE CASCADE,
    CHECK (parent_shape_id <> child_shape_id),
    UNIQUE (parent_shape_id, child_shape_id)
);

CREATE INDEX diagram_hierarchy_lines_diagram ON diagram_hierarchy_lines (diagram_id);
CREATE INDEX diagram_hierarchy_lines_child ON diagram_hierarchy_lines (child_shape_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON diagram_hierarchy_lines TO oea_app;

-- The global setting, one row like visibility_settings
CREATE TABLE diagram_settings (
    id             SMALLINT    PRIMARY KEY CHECK (id = 1),
    ask_new_parent BOOLEAN     NOT NULL DEFAULT true,
    version        INTEGER     NOT NULL DEFAULT 1,
    updated_at     TIMESTAMPTZ NULL,
    updated_by     BIGINT      NULL REFERENCES persons (id)
);

GRANT SELECT, UPDATE ON diagram_settings TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Organization model, account mapping and derived account link (change us-075-lane-assignments
-- D2, D5; REQ-077, REQ-127; docs/data-model.puml, business-objects/process.md and person.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- Which metatypes play the parts organizational unit, role, person, belongs-to, performs-role
-- and responsible; one row like visibility_settings, a part is unset (NULL) until set
CREATE TABLE organization_model (
    id                        SMALLINT    PRIMARY KEY CHECK (id = 1),
    org_unit_metatype_id      UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    role_metatype_id          UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    person_metatype_id        UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    belongs_to_metatype_id    UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    performs_role_metatype_id UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    responsible_metatype_id   UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    version                   INTEGER     NOT NULL DEFAULT 1,
    updated_at                TIMESTAMPTZ NULL,
    updated_by                BIGINT      NULL REFERENCES persons (id)
);

GRANT SELECT, UPDATE ON organization_model TO oea_app;

-- The account mapping: the string property of the person metatype and the account attribute
-- that is compared with it; one row, unset while property_def_id is NULL
CREATE TABLE person_link_mapping (
    id                SMALLINT PRIMARY KEY CHECK (id = 1),
    property_def_id   UUID     NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    account_attribute TEXT     NULL CHECK (account_attribute IN ('email', 'idp-subject')),
    version           INTEGER  NOT NULL DEFAULT 1 CHECK (version >= 1)
);

GRANT SELECT, UPDATE ON person_link_mapping TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Lineage model (change us-065-lineage-model-and-query D3; REQ-062, ADR-010;
-- docs/data-model.puml and business-objects/metamodel-configuration.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- Which metatypes play the parts data object, data flow, carries-data, data input and data
-- output; one row like organization_model, a part is unset (NULL) until set
CREATE TABLE lineage_model (
    id                       SMALLINT    PRIMARY KEY CHECK (id = 1),
    data_object_metatype_id  UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    data_flow_metatype_id    UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    carries_data_metatype_id UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    data_input_metatype_id   UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    data_output_metatype_id  UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    version                  INTEGER     NOT NULL DEFAULT 1,
    updated_at               TIMESTAMPTZ NULL,
    updated_by               BIGINT      NULL REFERENCES persons (id)
);

GRANT SELECT, UPDATE ON lineage_model TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Document collections of the metamodel (change us-070-document-collections D1, D3; US-070, REQ-067,
-- UC-09; docs/data-model.puml, business-objects/document-collection.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- A documentation type: a name unique ignoring case, a description and the texts' base locale;
-- archived_at is null while the collection is active (archiving instead of deleting, D2, D7)
CREATE TABLE document_collections (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name        TEXT        NOT NULL CONSTRAINT document_collections_name
        CHECK (name = btrim(name) AND length(name) BETWEEN 1 AND 200),
    description TEXT        NOT NULL DEFAULT '' CONSTRAINT document_collections_description
        CHECK (length(description) <= 2000),
    base_locale TEXT        NOT NULL CONSTRAINT document_collections_base_locale
        CHECK (base_locale IN ('de', 'en', 'fr', 'it')),
    archived_at TIMESTAMPTZ,
    archived_by BIGINT      REFERENCES persons (id),
    version     BIGINT      NOT NULL DEFAULT 1 CONSTRAINT document_collections_version CHECK (version >= 1),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by  BIGINT      REFERENCES persons (id),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by  BIGINT      REFERENCES persons (id),
    CONSTRAINT document_collections_archive CHECK ((archived_at IS NULL) = (archived_by IS NULL))
);

CREATE UNIQUE INDEX document_collections_name_unique ON document_collections (lower(name));

-- Runtime role: collections are deleted for real; the limits are checked by the service
GRANT SELECT, INSERT, UPDATE, DELETE ON document_collections TO oea_app;

-- The element metatypes a collection is offered for (their subtypes included); an empty assignment
-- means no type. A deleted metatype or collection removes its rows.
CREATE TABLE document_collection_metatypes (
    collection_id UUID NOT NULL REFERENCES document_collections (id) ON DELETE CASCADE,
    metatype_id   UUID NOT NULL REFERENCES metatypes (id) ON DELETE CASCADE,
    PRIMARY KEY (collection_id, metatype_id)
);

CREATE INDEX document_collection_metatypes_metatype ON document_collection_metatypes (metatype_id);

GRANT SELECT, INSERT, UPDATE, DELETE ON document_collection_metatypes TO oea_app;

-- The chapter templates in order; the UUID lets labels and, in change us-071, written chapters name a template
CREATE TABLE document_chapter_templates (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    collection_id UUID NOT NULL REFERENCES document_collections (id) ON DELETE CASCADE,
    chapter_id    TEXT NOT NULL CONSTRAINT document_chapter_templates_chapter_id
        CHECK (length(chapter_id) BETWEEN 1 AND 60 AND chapter_id ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    title         TEXT NOT NULL CONSTRAINT document_chapter_templates_title CHECK (length(title) BETWEEN 1 AND 200),
    prompt        TEXT NOT NULL DEFAULT '' CONSTRAINT document_chapter_templates_prompt CHECK (length(prompt) <= 2000),
    position      INT  NOT NULL CONSTRAINT document_chapter_templates_position CHECK (position BETWEEN 0 AND 99),
    CONSTRAINT document_chapter_templates_chapter UNIQUE (collection_id, chapter_id),
    -- deferred, so that a reorder can be written in one transaction
    CONSTRAINT document_chapter_templates_position_unique UNIQUE (collection_id, position)
        DEFERRABLE INITIALLY DEFERRED
);

GRANT SELECT, INSERT, UPDATE, DELETE ON document_chapter_templates TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Documentation of entities (change us-071-entity-documentation D1; US-071, US-129, US-130, REQ-069,
-- REQ-132, REQ-133, UC-09; docs/data-model.puml, business-objects/document-collection.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- A document: one per entity and document collection. The version grows with every change of the
-- structure (create, move, delete of a chapter). A deleted entity keeps its rows (soft delete, ADR-019);
-- the cascade covers only a physical purge.
CREATE TABLE entity_documents (
    id            UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_id     INTEGER     NOT NULL REFERENCES entities (id) ON DELETE CASCADE,
    collection_id UUID        NOT NULL REFERENCES document_collections (id) ON DELETE RESTRICT,
    version       BIGINT      NOT NULL DEFAULT 1 CONSTRAINT entity_documents_version CHECK (version >= 1),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by    BIGINT      NOT NULL REFERENCES persons (id),
    CONSTRAINT entity_documents_unique UNIQUE (entity_id, collection_id)
);

-- the count of documented entities of a collection (D9) and the check of the foreign key
CREATE INDEX entity_documents_collection ON entity_documents (collection_id);

-- Runtime role: a chapter is deleted for real, with its versions (cascade); the limits are checked by the service
GRANT SELECT, INSERT, UPDATE, DELETE ON entity_documents TO oea_app;

-- A chapter: free, nested and ordered; seeded from a template, which the chapter outlives
CREATE TABLE entity_document_chapters (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id UUID        NOT NULL REFERENCES entity_documents (id) ON DELETE CASCADE,
    parent_id   UUID,
    template_id UUID        REFERENCES document_chapter_templates (id) ON DELETE SET NULL,
    title       TEXT        NOT NULL CONSTRAINT entity_document_chapters_title
        CHECK (length(title) BETWEEN 1 AND 200),
    alias       TEXT        CONSTRAINT entity_document_chapters_alias
        CHECK (length(alias) BETWEEN 1 AND 60 AND alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    content     TEXT        NOT NULL DEFAULT '' CONSTRAINT entity_document_chapters_content
        CHECK (length(content) <= 100000),
    position    INT         NOT NULL CONSTRAINT entity_document_chapters_position CHECK (position BETWEEN 0 AND 499),
    version     BIGINT      NOT NULL DEFAULT 1 CONSTRAINT entity_document_chapters_version CHECK (version >= 1),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by  BIGINT      NOT NULL REFERENCES persons (id),
    -- the parent lies in the same document; a null parent_id skips the FK (MATCH SIMPLE)
    CONSTRAINT entity_document_chapters_document_id UNIQUE (document_id, id),
    CONSTRAINT entity_document_chapters_parent FOREIGN KEY (document_id, parent_id)
        REFERENCES entity_document_chapters (document_id, id) ON DELETE CASCADE,
    -- deferred, so that a move or delete renumbers the siblings in one transaction; the root siblings
    -- share parent_id NULL, which NULLS NOT DISTINCT (PostgreSQL 15) compares as equal
    CONSTRAINT entity_document_chapters_position_unique UNIQUE NULLS NOT DISTINCT (document_id, parent_id, position)
        DEFERRABLE INITIALLY DEFERRED
);

-- the alias is unique in the document ignoring case
CREATE UNIQUE INDEX entity_document_chapters_alias_unique ON entity_document_chapters (document_id, lower(alias))
    WHERE alias IS NOT NULL;
-- a template is linked at most once per document; that it belongs to the collection of the document
-- is checked by the service
CREATE UNIQUE INDEX entity_document_chapters_template_unique ON entity_document_chapters (document_id, template_id)
    WHERE template_id IS NOT NULL;
CREATE INDEX entity_document_chapters_template ON entity_document_chapters (template_id)
    WHERE template_id IS NOT NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON entity_document_chapters TO oea_app;

-- Every state of a chapter's text: written at creation, on every change of title, alias or content and
-- on every restore; immutable. The primary key also serves the paging newest first.
CREATE TABLE entity_document_chapter_versions (
    chapter_id     UUID        NOT NULL REFERENCES entity_document_chapters (id) ON DELETE CASCADE,
    version        BIGINT      NOT NULL CONSTRAINT entity_document_chapter_versions_version CHECK (version >= 1),
    title          TEXT        NOT NULL CONSTRAINT entity_document_chapter_versions_title
        CHECK (length(title) BETWEEN 1 AND 200),
    alias          TEXT        CONSTRAINT entity_document_chapter_versions_alias
        CHECK (length(alias) BETWEEN 1 AND 60 AND alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    content        TEXT        NOT NULL CONSTRAINT entity_document_chapter_versions_content
        CHECK (length(content) <= 100000),
    saved_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    saved_by       BIGINT      NOT NULL REFERENCES persons (id),
    -- the version written by a go-live names the solution; kept when the solution is deleted
    solution_id    UUID        REFERENCES solutions (id) ON DELETE SET NULL,
    -- The open version of a person (design D6): it changes with every save until it closes.
    opened_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_at      TIMESTAMPTZ NULL DEFAULT now(),
    idle_minutes   INTEGER     NULL,
    max_minutes    INTEGER     NULL,
    close_reason   TEXT        NULL,
    -- the fields (title, alias, content) changed since the version opened, for the audit event of its close
    changed_fields TEXT[]      NOT NULL DEFAULT '{}',
    PRIMARY KEY (chapter_id, version),
    CONSTRAINT entity_document_chapter_versions_closed CHECK (close_reason IS NULL OR closed_at IS NOT NULL),
    CONSTRAINT entity_document_chapter_versions_reason CHECK (close_reason IN ('idle', 'max', 'left', 'restore',
        'write', 'go-live', 'read-only'))
);

CREATE UNIQUE INDEX entity_document_chapter_versions_open ON entity_document_chapter_versions (chapter_id, saved_by)
    WHERE closed_at IS NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON entity_document_chapter_versions TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Settings of the diagram rendering (change us-078-plantuml-drawio D1; docs/data-model.puml, ADR-015, ADR-030).
-- ---------------------------------------------------------------------------------------------------------------------

-- One row: the PlantUML server URL, the internal hosts it may resolve to, the Draw.io editor URL (REQ-178, REQ-078).
-- Neither URL is preconfigured (owner decision Q9). The version serves optimistic locking, like diagram_settings.
CREATE TABLE diagram_rendering_settings (
    id                   SMALLINT    PRIMARY KEY CHECK (id = 1),
    plantuml_server_url  TEXT        NULL CHECK (char_length(plantuml_server_url) BETWEEN 1 AND 2000),
    allowed_hosts        TEXT[]      NOT NULL DEFAULT '{}' CHECK (cardinality(allowed_hosts) <= 20),
    drawio_editor_url    TEXT        NULL CHECK (char_length(drawio_editor_url) BETWEEN 1 AND 2000),
    version              BIGINT      NOT NULL DEFAULT 1,
    updated_at           TIMESTAMPTZ NULL,
    updated_by           BIGINT      NULL REFERENCES persons (id),
    -- Off by default: the editor URL then stays as it was (offline=1, no plugin). The rule "only with a Draw.io editor URL"
    -- is checked by the service and, as a last line of defence, here.
    drawio_entity_search BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT diagram_rendering_entity_search_needs_editor
        CHECK (NOT drawio_entity_search OR drawio_editor_url IS NOT NULL)
);

GRANT SELECT, UPDATE ON diagram_rendering_settings TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Documentation in a solution (change us-071-solution-documentation D1; US-071, US-158, REQ-069, REQ-206,
-- UC-09; docs/data-model.puml, business-objects/document-collection.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- A solution document: a copy of the repository document of an entity (or the seeded templates), or the document
-- of a delta new. One per solution, subject and collection. Deleted with the solution and with its delta.
CREATE TABLE solution_documents (
    id                  UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    solution_id         UUID        NOT NULL REFERENCES solutions (id) ON DELETE CASCADE,
    collection_id       UUID        NOT NULL REFERENCES document_collections (id) ON DELETE RESTRICT,
    entity_id           INTEGER     REFERENCES entities (id) ON DELETE CASCADE,
    delta_id            UUID,
    -- the repository document copied; null when seeded from the templates; no foreign key
    base_document_id    UUID,
    version             BIGINT      NOT NULL DEFAULT 1 CONSTRAINT solution_documents_version CHECK (version >= 1),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by          BIGINT      NOT NULL REFERENCES persons (id),
    -- Where a solution document came from: the repository, a solution document of a predecessor plateau, or the templates
    source_kind         TEXT        NOT NULL,
    -- the solution document copied; null after it was discarded or deleted
    source_document_id  UUID        REFERENCES solution_documents (id) ON DELETE SET NULL,
    subject_name        TEXT        CONSTRAINT solution_documents_subject_name
        CHECK (length(subject_name) BETWEEN 1 AND 255),
    subject_metatype_id UUID        REFERENCES metatypes (id) ON DELETE SET NULL,
    CONSTRAINT solution_documents_source_kind
        CHECK (source_kind IN ('repository', 'solution', 'templates')),
    CONSTRAINT solution_documents_source
        CHECK (source_document_id IS NULL OR source_kind = 'solution'),
    CONSTRAINT solution_documents_delta_id_fkey
        FOREIGN KEY (delta_id) REFERENCES entity_deltas (id) ON DELETE SET NULL,
    CONSTRAINT solution_documents_subject
        CHECK (NOT (entity_id IS NOT NULL AND delta_id IS NOT NULL))
);

CREATE UNIQUE INDEX solution_documents_entity_unique ON solution_documents (solution_id, entity_id, collection_id)
    WHERE entity_id IS NOT NULL;
CREATE UNIQUE INDEX solution_documents_delta_unique ON solution_documents (solution_id, delta_id, collection_id)
    WHERE delta_id IS NOT NULL;
-- the notice and the warnings of an entity and collection
CREATE INDEX solution_documents_entity ON solution_documents (entity_id, collection_id) WHERE entity_id IS NOT NULL;
CREATE INDEX solution_documents_delta ON solution_documents (delta_id) WHERE delta_id IS NOT NULL;
-- the count of documented entities of a collection and the check of the foreign key
CREATE INDEX solution_documents_collection ON solution_documents (collection_id);
CREATE INDEX solution_documents_source ON solution_documents (source_document_id) WHERE source_document_id IS NOT NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON solution_documents TO oea_app;

-- A chapter of a solution document: the columns of entity_document_chapters, and where it came from
CREATE TABLE solution_document_chapters (
    id                UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id       UUID        NOT NULL REFERENCES solution_documents (id) ON DELETE CASCADE,
    parent_id         UUID,
    template_id       UUID        REFERENCES document_chapter_templates (id) ON DELETE SET NULL,
    title             TEXT        NOT NULL CONSTRAINT solution_document_chapters_title
        CHECK (length(title) BETWEEN 1 AND 200),
    alias             TEXT        CONSTRAINT solution_document_chapters_alias
        CHECK (length(alias) BETWEEN 1 AND 60 AND alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    content           TEXT        NOT NULL DEFAULT '' CONSTRAINT solution_document_chapters_content
        CHECK (length(content) <= 100000),
    position          INT         NOT NULL CONSTRAINT solution_document_chapters_position CHECK (position BETWEEN 0 AND 499),
    version           BIGINT      NOT NULL DEFAULT 1 CONSTRAINT solution_document_chapters_version CHECK (version >= 1),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by        BIGINT      NOT NULL REFERENCES persons (id),
    -- the repository chapter copied; null for a chapter added in the solution and for a seeded one; no foreign key
    base_chapter_id   UUID,
    -- the version of that chapter at the copy, or the one a resolution merged against; null for a chapter added
    base_version      BIGINT      CONSTRAINT solution_document_chapters_base_version CHECK (base_version >= 1),
    -- the text copied, or the repository text a resolution merged against
    base_title        TEXT        CONSTRAINT solution_document_chapters_base_title
        CHECK (length(base_title) BETWEEN 1 AND 200),
    base_alias        TEXT        CONSTRAINT solution_document_chapters_base_alias
        CHECK (length(base_alias) BETWEEN 1 AND 60 AND base_alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    base_content      TEXT        CONSTRAINT solution_document_chapters_base_content
        CHECK (length(base_content) <= 100000),
    -- title, alias or content differ from the base text; always true for a chapter added in the solution
    changed           BOOLEAN     NOT NULL DEFAULT TRUE,
    -- the chapter itself was moved in the solution
    moved             BOOLEAN     NOT NULL DEFAULT FALSE,
    -- A chapter copied from a solution document: its source, the repository chapter it became at the go-live, and the
    -- repository text the chain of copies started from (used when the source never goes live)
    source_chapter_id UUID,
    live_chapter_id   UUID,
    origin_title      TEXT        CONSTRAINT solution_document_chapters_origin_title
        CHECK (length(origin_title) BETWEEN 1 AND 200),
    origin_alias      TEXT        CONSTRAINT solution_document_chapters_origin_alias
        CHECK (length(origin_alias) BETWEEN 1 AND 60 AND origin_alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    origin_content    TEXT        CONSTRAINT solution_document_chapters_origin_content
        CHECK (length(origin_content) <= 100000),
    -- The ID a chapter reference ({{name#chapter:<id>}} in the text of a chapter) points to. Chapter IDs change with every
    -- copy into a solution, the reference ID is kept by every copy: the ID of the repository chapter, or the ID of the
    -- chapter first created in a solution. The go-live gives a created chapter its reference ID as repository ID.
    reference_id      UUID        NOT NULL,
    CONSTRAINT solution_document_chapters_document_id UNIQUE (document_id, id),
    CONSTRAINT solution_document_chapters_parent FOREIGN KEY (document_id, parent_id)
        REFERENCES solution_document_chapters (document_id, id) ON DELETE CASCADE,
    CONSTRAINT solution_document_chapters_position_unique UNIQUE NULLS NOT DISTINCT (document_id, parent_id, position)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT solution_document_chapters_origin_shape CHECK (
        (origin_title IS NULL) = (origin_content IS NULL) AND (origin_title IS NULL OR source_chapter_id IS NOT NULL)),
    CONSTRAINT solution_document_chapters_base_shape CHECK (
        (base_title IS NULL) = (base_content IS NULL) AND (base_version IS NULL OR base_title IS NOT NULL)),
    CONSTRAINT solution_document_chapters_reference_unique
        UNIQUE (document_id, reference_id)
);

CREATE UNIQUE INDEX solution_document_chapters_alias_unique ON solution_document_chapters (document_id, lower(alias))
    WHERE alias IS NOT NULL;
CREATE UNIQUE INDEX solution_document_chapters_template_unique ON solution_document_chapters (document_id, template_id)
    WHERE template_id IS NOT NULL;
CREATE INDEX solution_document_chapters_template ON solution_document_chapters (template_id)
    WHERE template_id IS NOT NULL;
CREATE INDEX solution_document_chapters_source ON solution_document_chapters (source_chapter_id)
    WHERE source_chapter_id IS NOT NULL;

-- A chapter without a reference ID is its own reference: a chapter added in a solution, and a row inserted by hand
CREATE FUNCTION solution_document_chapters_reference_id() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.reference_id := COALESCE(NEW.reference_id, NEW.id);
    RETURN NEW;
END
$$;

CREATE TRIGGER solution_document_chapters_reference_id BEFORE INSERT ON solution_document_chapters
    FOR EACH ROW EXECUTE FUNCTION solution_document_chapters_reference_id();

GRANT SELECT, INSERT, UPDATE, DELETE ON solution_document_chapters TO oea_app;

-- Every state of a chapter's text, as for the repository; the copy writes version 1
CREATE TABLE solution_document_chapter_versions (
    chapter_id     UUID        NOT NULL REFERENCES solution_document_chapters (id) ON DELETE CASCADE,
    version        BIGINT      NOT NULL CONSTRAINT solution_document_chapter_versions_version CHECK (version >= 1),
    title          TEXT        NOT NULL CONSTRAINT solution_document_chapter_versions_title
        CHECK (length(title) BETWEEN 1 AND 200),
    alias          TEXT        CONSTRAINT solution_document_chapter_versions_alias
        CHECK (length(alias) BETWEEN 1 AND 60 AND alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    content        TEXT        NOT NULL CONSTRAINT solution_document_chapter_versions_content
        CHECK (length(content) <= 100000),
    saved_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    saved_by       BIGINT      NOT NULL REFERENCES persons (id),
    opened_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    closed_at      TIMESTAMPTZ NULL DEFAULT now(),
    idle_minutes   INTEGER     NULL,
    max_minutes    INTEGER     NULL,
    close_reason   TEXT        NULL,
    -- the fields (title, alias, content) changed since the version opened, for the audit event of its close
    changed_fields TEXT[]      NOT NULL DEFAULT '{}',
    PRIMARY KEY (chapter_id, version),
    CONSTRAINT solution_document_chapter_versions_closed CHECK (close_reason IS NULL OR closed_at IS NOT NULL),
    CONSTRAINT solution_document_chapter_versions_reason CHECK (close_reason IN ('idle', 'max', 'left', 'restore',
        'write', 'go-live', 'read-only'))
);

CREATE UNIQUE INDEX solution_document_chapter_versions_open ON solution_document_chapter_versions (chapter_id, saved_by)
    WHERE closed_at IS NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON solution_document_chapter_versions TO oea_app;

-- The copied chapters the solution deleted, also those deleted with their parent
CREATE TABLE solution_document_removed_chapters (
    document_id       UUID    NOT NULL REFERENCES solution_documents (id) ON DELETE CASCADE,
    base_chapter_id   UUID,
    base_version      BIGINT  CONSTRAINT solution_document_removed_chapters_base_version CHECK (base_version >= 1),
    id                UUID    NOT NULL DEFAULT gen_random_uuid(),
    source_chapter_id UUID,
    base_title        TEXT    CONSTRAINT solution_document_removed_chapters_base_title
        CHECK (length(base_title) BETWEEN 1 AND 200),
    base_alias        TEXT    CONSTRAINT solution_document_removed_chapters_base_alias
        CHECK (length(base_alias) BETWEEN 1 AND 60 AND base_alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    base_content      TEXT    CONSTRAINT solution_document_removed_chapters_base_content
        CHECK (length(base_content) <= 100000),
    -- a removal copied from the source's removed chapters; applied only when the source never went live
    inherited         BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT solution_document_removed_chapters_pkey PRIMARY KEY (id),
    CONSTRAINT solution_document_removed_chapters_origin CHECK (base_chapter_id IS NOT NULL OR source_chapter_id IS NOT NULL),
    CONSTRAINT solution_document_removed_chapters_base_shape CHECK (
        (base_title IS NULL) = (base_content IS NULL) AND (base_version IS NOT NULL OR base_title IS NOT NULL))
);

CREATE UNIQUE INDEX solution_document_removed_chapters_base_unique
    ON solution_document_removed_chapters (document_id, base_chapter_id) WHERE base_chapter_id IS NOT NULL;
CREATE UNIQUE INDEX solution_document_removed_chapters_source_unique
    ON solution_document_removed_chapters (document_id, source_chapter_id) WHERE source_chapter_id IS NOT NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON solution_document_removed_chapters TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Versions of the shared mutable resources for optimistic locking (change api-2-if-match-shared-resources D2;
-- ADR-052; docs/data-model.puml).
-- ---------------------------------------------------------------------------------------------------------------------

-- the labels of one language are rows of i18n_entries; this table holds their version
CREATE TABLE metamodel_label_versions (
    locale  TEXT    PRIMARY KEY CHECK (locale IN ('de', 'en', 'fr', 'it')),
    version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1)
);

GRANT SELECT, UPDATE ON metamodel_label_versions TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Spell checking (change us-082-spell-checking D1, D8; docs/data-model.puml, ADR-015, ADR-030).
-- ---------------------------------------------------------------------------------------------------------------------

-- One row: the LanguageTool server URL and the internal hosts it may resolve to (REQ-080 AC6, REQ-178). The URL is not
-- preconfigured. The version serves optimistic locking, like diagram_rendering_settings.
CREATE TABLE spell_checking_settings (
    id                SMALLINT    PRIMARY KEY CHECK (id = 1),
    language_tool_url TEXT        NULL CHECK (char_length(language_tool_url) BETWEEN 1 AND 2000),
    allowed_hosts     TEXT[]      NOT NULL DEFAULT '{}' CHECK (cardinality(allowed_hosts) <= 20),
    version           BIGINT      NOT NULL DEFAULT 1,
    updated_at        TIMESTAMPTZ NULL,
    updated_by        BIGINT      NULL REFERENCES persons (id)
);

GRANT SELECT, UPDATE ON spell_checking_settings TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Continuum model (change us-107-continuum-building-blocks D2; REQ-107, REQ-108, ADR-002;
-- docs/data-model.puml and business-objects/architecture-building-block.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- Which metatypes play ABB, SBB, refines, implements, instance-of and conforms-to, which
-- properties play the continuum level, the industry and the SBB governance status, and which enum
-- values mean the industry level and prohibited; one row like lineage_model, a part is unset
-- (NULL) until set. A deleted metatype, property definition or enum value unsets its part.
CREATE TABLE continuum_model (
    id                                         SMALLINT    PRIMARY KEY CHECK (id = 1),
    abb_metatype_id                            UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    sbb_metatype_id                            UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    refines_metatype_id                        UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    implements_metatype_id                     UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    instance_of_metatype_id                    UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    conforms_to_metatype_id                    UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    continuum_level_property_id                UUID        NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    industry_level_value_id                    UUID        NULL REFERENCES property_enum_values (id) ON DELETE SET NULL,
    industry_property_id                       UUID        NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    governance_status_property_id              UUID        NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    prohibited_status_value_id                 UUID        NULL REFERENCES property_enum_values (id) ON DELETE SET NULL,
    version                                    INTEGER     NOT NULL DEFAULT 1,
    updated_at                                 TIMESTAMPTZ NULL,
    updated_by                                 BIGINT      NULL REFERENCES persons (id),
    -- The metatypes of the architecture pattern and of the
    -- reference architecture, the connection metatypes composed-of and related-to, the property of the
    -- problem of a pattern, the enum property of the architecture governance status and its approved value.
    -- Nullable like the other parts; a deleted metatype, property definition or enum value unsets its part.
    pattern_metatype_id                        UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    reference_architecture_metatype_id         UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    composed_of_metatype_id                    UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    related_to_metatype_id                     UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    problem_property_id                        UUID        NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    architecture_governance_status_property_id UUID        NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    approved_status_value_id                   UUID        NULL REFERENCES property_enum_values (id) ON DELETE SET NULL,
    -- The enum value of the SBB governance status that means
    -- deprecated, which the standards drift of the conformance analysis lists. Nullable like the other parts; a deleted
    -- enum value unsets it.
    deprecated_status_value_id                 UUID        NULL REFERENCES property_enum_values (id) ON DELETE SET NULL,
    -- The element metatype of the TRM
    -- category, the connection metatypes classified-in, preferred standard, accepted alternative and
    -- deprecated option, the property of the evaluation criteria and the date property of the last
    -- review. Nullable like the other parts; a deleted metatype or property definition unsets its part.
    trm_category_metatype_id                   UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    classified_in_metatype_id                  UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    preferred_standard_metatype_id             UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    accepted_alternative_metatype_id           UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    deprecated_option_metatype_id              UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    evaluation_criteria_property_id            UUID        NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    last_reviewed_property_id                  UUID        NULL REFERENCES property_definitions (id) ON DELETE SET NULL
);

GRANT SELECT, UPDATE ON continuum_model TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Imports of continuum content packages (change us-112-continuum-content-import D6; US-112, US-113, US-114;
-- docs/data-model.puml).
-- ---------------------------------------------------------------------------------------------------------------------

-- One row per successful import of a content package: the package, its version and name (the formats of the origin of an entity),
-- where the content came from, the SHA-256 of the imported file, the person, the time and the counts per kind as
-- JSON. The latest row of a package gives its imported version. A rejected import stores no row. The runtime role
-- inserts and reads; a row is never changed or deleted.
CREATE TABLE continuum_package_imports (
    id              BIGSERIAL   PRIMARY KEY,
    package_id      TEXT        NOT NULL,
    package_version TEXT        NOT NULL,
    package_name    TEXT        NOT NULL,
    source          TEXT        NOT NULL,
    sha256          TEXT        NOT NULL,
    imported_by     BIGINT      NOT NULL REFERENCES persons (id),
    imported_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    batch_id        UUID        NOT NULL,
    counts          JSONB       NOT NULL,
    CONSTRAINT continuum_package_imports_package_id_format CHECK (package_id ~ '^[a-z0-9][a-z0-9-]{1,62}$'),
    CONSTRAINT continuum_package_imports_version_length CHECK (char_length(package_version) BETWEEN 1 AND 32),
    CONSTRAINT continuum_package_imports_name_length CHECK (char_length(package_name) BETWEEN 1 AND 200),
    CONSTRAINT continuum_package_imports_source CHECK (source IN ('shipped', 'upload')),
    CONSTRAINT continuum_package_imports_sha256_format CHECK (sha256 ~ '^[0-9a-f]{64}$')
);

CREATE INDEX continuum_package_imports_package_time ON continuum_package_imports (package_id, imported_at DESC);

GRANT SELECT, INSERT ON continuum_package_imports TO oea_app;
GRANT USAGE ON SEQUENCE continuum_package_imports_id_seq TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Four-eyes approval of privileged changes (change us-150-four-eyes-approval D1, D2, D7; US-150, REQ-194;
-- docs/data-model.puml).
-- ---------------------------------------------------------------------------------------------------------------------

-- The requests (D2). A request is never deleted. The target rows (a pending assignment, a pending mapping, pending
-- role permissions) reference it by their natural keys; one pending request per target is enforced below.
CREATE TABLE approval_requests (
    id                        UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    kind                      TEXT        NOT NULL CHECK (kind IN ('role-assignment', 'idp-group-mapping', 'role-permission')),
    status                    TEXT        NOT NULL DEFAULT 'pending'
        CHECK (status IN ('pending', 'approved', 'rejected', 'expired', 'cancelled')),
    role_id                   TEXT        NOT NULL REFERENCES authorization_roles (id),
    person_id                 BIGINT      REFERENCES persons (id),
    assignment_id             UUID        REFERENCES role_assignments (id),
    idp_group_mapping_id      UUID        REFERENCES idp_group_mappings (id),
    proposed_auth_provider_id UUID        REFERENCES auth_providers (id),
    proposed_group_identifier TEXT        CHECK (char_length(proposed_group_identifier) <= 256),
    proposed_role_id          TEXT        REFERENCES authorization_roles (id),
    proposed_active           BOOLEAN,
    permissions               TEXT[]      NOT NULL DEFAULT '{}',
    valid_from                TIMESTAMPTZ,
    valid_to                  TIMESTAMPTZ,
    reason                    TEXT        CHECK (char_length(reason) <= 500),
    sod_conflict              BOOLEAN     NOT NULL DEFAULT false,
    requested_by_person_id    BIGINT      REFERENCES persons (id),
    requested_by_admin_id     UUID        REFERENCES system_admin_accounts (id),
    requested_at              TIMESTAMPTZ NOT NULL,
    expires_at                TIMESTAMPTZ NOT NULL,
    decided_by_person_id      BIGINT      REFERENCES persons (id),
    decided_by_admin_id       UUID        REFERENCES system_admin_accounts (id),
    decided_at                TIMESTAMPTZ,
    decision_reason           TEXT        CHECK (char_length(decision_reason) <= 500),
    -- the cause of a cancellation: setting-off, mapping-changed or mapping-deleted
    cancel_cause              TEXT        CHECK (cancel_cause IN ('setting-off', 'mapping-changed', 'mapping-deleted')),
    withdrawn                 BOOLEAN     NOT NULL DEFAULT false,
    CONSTRAINT approval_requests_one_requester CHECK ((requested_by_person_id IS NULL) <> (requested_by_admin_id IS NULL)),
    CONSTRAINT approval_requests_one_decider CHECK (decided_by_person_id IS NULL OR decided_by_admin_id IS NULL),
    CONSTRAINT approval_requests_expiry CHECK (expires_at > requested_at),
    CONSTRAINT approval_requests_decision CHECK ((status = 'pending') = (decided_at IS NULL)),
    CONSTRAINT approval_requests_kind_assignment CHECK (kind <> 'role-assignment' OR person_id IS NOT NULL),
    CONSTRAINT approval_requests_kind_mapping CHECK (kind <> 'idp-group-mapping'
        OR (idp_group_mapping_id IS NOT NULL AND proposed_auth_provider_id IS NOT NULL
            AND proposed_group_identifier IS NOT NULL AND proposed_role_id IS NOT NULL AND proposed_active IS NOT NULL)),
    CONSTRAINT approval_requests_kind_permission CHECK (kind <> 'role-permission' OR cardinality(permissions) > 0)
);

CREATE INDEX approval_requests_status_expiry ON approval_requests (status, expires_at);
CREATE INDEX approval_requests_listing ON approval_requests (status, requested_at DESC, id);
-- One pending request per target; a concurrent second request violates the index and answers 409
CREATE UNIQUE INDEX approval_requests_pending_assignment ON approval_requests (person_id, role_id)
    WHERE kind = 'role-assignment' AND status = 'pending';
CREATE UNIQUE INDEX approval_requests_pending_mapping ON approval_requests (idp_group_mapping_id)
    WHERE kind = 'idp-group-mapping' AND status = 'pending';
CREATE UNIQUE INDEX approval_requests_pending_permission ON approval_requests (role_id)
    WHERE kind = 'role-permission' AND status = 'pending';

-- Requests are never deleted; notifications are deleted by the retention job (90 days)
GRANT SELECT, INSERT, UPDATE ON approval_requests TO oea_app;

-- In-app notifications (D7). The server stores no text: the client localizes kind and payload.
CREATE TABLE notifications (
    id                  BIGSERIAL   PRIMARY KEY,
    person_id           BIGINT      NOT NULL REFERENCES persons (id),
    kind                TEXT        NOT NULL,
    approval_request_id UUID        REFERENCES approval_requests (id),
    payload             JSONB       NOT NULL DEFAULT '{}'::jsonb,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    read_at             TIMESTAMPTZ,
    CONSTRAINT notifications_kind_check CHECK (kind IN ('approval-requested',
        'approval-approved', 'approval-rejected', 'approval-expired', 'approval-cancelled', 'privileged-change',
        'comment-mentioned', 'comment-replied', 'thread-resolved', 'thread-reopened'))
);

CREATE INDEX notifications_person_created ON notifications (person_id, created_at DESC, id DESC);
CREATE INDEX notifications_person_unread ON notifications (person_id) WHERE read_at IS NULL;
CREATE INDEX notifications_created ON notifications (created_at);

GRANT SELECT, INSERT, UPDATE, DELETE ON notifications TO oea_app;
GRANT USAGE ON SEQUENCE notifications_id_seq TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Co-editing of diagrams (change us-162-diagram-co-editing D4, D7; US-162, REQ-199; docs/data-model.puml,
-- business-objects/diagram.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- The versions per author: the operations of one author on one object (the layout of the diagram, or an entity or a
-- connection changed through it) while the idle and the maximum window allow (design D7). A close is not an operation.
CREATE TABLE diagram_versions (
    id                BIGSERIAL   PRIMARY KEY,
    diagram_id        UUID        NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    person_id         BIGINT      NOT NULL REFERENCES persons (id),
    object_type       TEXT        NOT NULL CONSTRAINT diagram_versions_object_type CHECK (object_type IN ('layout', 'entity')),
    -- the entity or connection; null for the layout
    object_id         INTEGER     NULL REFERENCES entities (id),
    opened_at         TIMESTAMPTZ NOT NULL,
    last_operation_at TIMESTAMPTZ NOT NULL,
    closed_at         TIMESTAMPTZ NULL,
    first_seq         BIGINT      NOT NULL,
    last_seq          BIGINT      NOT NULL,
    operation_count   INTEGER     NOT NULL CONSTRAINT diagram_versions_operation_count CHECK (operation_count >= 1),
    -- the windows when the version opened
    idle_minutes      INTEGER     NOT NULL,
    max_minutes       INTEGER     NOT NULL,
    close_reason      TEXT        NULL,
    CONSTRAINT diagram_versions_object CHECK ((object_type = 'layout') = (object_id IS NULL)),
    CONSTRAINT diagram_versions_closed CHECK ((closed_at IS NULL) = (close_reason IS NULL)),
    CONSTRAINT diagram_versions_close_reason
        CHECK (close_reason IN ('idle', 'max', 'left', 'restore'))
);

-- at most one open version per diagram, person and object
CREATE UNIQUE INDEX diagram_versions_open ON diagram_versions (diagram_id, person_id, COALESCE(object_id, 0))
    WHERE closed_at IS NULL;
CREATE INDEX diagram_versions_list ON diagram_versions (diagram_id, id DESC);

GRANT SELECT, INSERT, UPDATE ON diagram_versions TO oea_app;
GRANT USAGE ON SEQUENCE diagram_versions_id_seq TO oea_app;

-- The operation log: one row per attribute written, with the old and new value. Append-only for the runtime role.
CREATE TABLE diagram_operations (
    id             BIGSERIAL   PRIMARY KEY,
    diagram_id     UUID        NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    server_seq     BIGINT      NOT NULL CONSTRAINT diagram_operations_server_seq CHECK (server_seq >= 1),
    kind           TEXT        NOT NULL,
    target_type    TEXT        NOT NULL,
    target_id      TEXT        NOT NULL,
    attribute      TEXT        NULL,
    old_value      JSONB       NULL,
    new_value      JSONB       NULL,
    -- the entity version an entity operation wrote (grouping of the entity history, design D7)
    entity_version INTEGER     NULL,
    person_id      BIGINT      NOT NULL REFERENCES persons (id),
    applied_at     TIMESTAMPTZ NOT NULL,
    version_id     BIGINT      NOT NULL REFERENCES diagram_versions (id),
    undo_of        BIGINT      NULL,
    CONSTRAINT diagram_operations_target_type
        CHECK (target_type IN ('shape', 'edge', 'line', 'entity', 'connection', 'note'))
);

CREATE UNIQUE INDEX diagram_operations_seq ON diagram_operations (diagram_id, server_seq, COALESCE(attribute, ''), target_id);
CREATE INDEX diagram_operations_target ON diagram_operations (target_type, target_id, entity_version);
CREATE INDEX diagram_operations_version ON diagram_operations (version_id, id);

GRANT SELECT, INSERT ON diagram_operations TO oea_app;
GRANT USAGE ON SEQUENCE diagram_operations_id_seq TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Sticky notes and comment threads of diagrams (change us-165-diagram-notes-and-threads D1, D3, D6; US-165, REQ-200,
-- REQ-201; docs/data-model.puml, business-objects/diagram-note.md, business-objects/comment-thread.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- A sticky note: Markdown text, colour, position and size in pt (as the shapes), the drawing order among the notes.
CREATE TABLE diagram_notes (
    id               UUID         PRIMARY KEY,
    diagram_id       UUID         NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    -- 1 to 4000 characters (code points); the service rejects a text of white space only
    text             TEXT         NOT NULL CONSTRAINT diagram_notes_text_check CHECK (char_length(text) BETWEEN 1 AND 4000),
    color            TEXT         NOT NULL DEFAULT 'yellow'
        CONSTRAINT diagram_notes_color_check CHECK (color IN ('yellow', 'blue', 'green', 'pink', 'grey')),
    hidden_in_export BOOLEAN      NOT NULL DEFAULT false,
    x_pt             NUMERIC(9,2) NOT NULL CONSTRAINT diagram_notes_x_check CHECK (x_pt BETWEEN -100000 AND 100000),
    y_pt             NUMERIC(9,2) NOT NULL CONSTRAINT diagram_notes_y_check CHECK (y_pt BETWEEN -100000 AND 100000),
    width_pt         NUMERIC(7,2) NOT NULL CONSTRAINT diagram_notes_width_check CHECK (width_pt BETWEEN 1 AND 10000),
    height_pt        NUMERIC(7,2) NOT NULL CONSTRAINT diagram_notes_height_check CHECK (height_pt BETWEEN 1 AND 10000),
    z_order          INTEGER      NOT NULL CONSTRAINT diagram_notes_z_check CHECK (z_order BETWEEN 0 AND 100000),
    created_by       BIGINT       NOT NULL REFERENCES persons (id),
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_by       BIGINT       NOT NULL REFERENCES persons (id),
    updated_at       TIMESTAMPTZ  NOT NULL
);

CREATE INDEX diagram_notes_diagram ON diagram_notes (diagram_id, z_order, id);

GRANT SELECT, INSERT, UPDATE, DELETE ON diagram_notes TO oea_app;

-- The visual link of a note to a shape: a line without semantics. A removed shape takes its links with it; the save and
-- the operations delete shapes by ID and update kept shapes in place, so the links of kept shapes survive every write.
CREATE TABLE diagram_note_links (
    note_id  UUID NOT NULL REFERENCES diagram_notes (id) ON DELETE CASCADE,
    shape_id UUID NOT NULL REFERENCES diagram_shapes (id) ON DELETE CASCADE,
    PRIMARY KEY (note_id, shape_id)
);

CREATE INDEX diagram_note_links_shape ON diagram_note_links (shape_id);

GRANT SELECT, INSERT, DELETE ON diagram_note_links TO oea_app;

-- A comment thread: anchored to a shape, an edge or a position. The anchor target has no foreign key, because the thread
-- outlives the element (detached, computed from the diagram). x and y are the place of the anchor, kept at the last
-- position when the element is removed.
CREATE TABLE comment_threads (
    id            UUID         PRIMARY KEY,
    diagram_id    UUID         NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    anchor_kind   TEXT         NOT NULL CONSTRAINT comment_threads_anchor_kind CHECK (anchor_kind IN ('shape', 'edge', 'position')),
    anchor_target UUID         NULL,
    x_pt          NUMERIC(9,2) NOT NULL CONSTRAINT comment_threads_x_check CHECK (x_pt BETWEEN -100000 AND 100000),
    y_pt          NUMERIC(9,2) NOT NULL CONSTRAINT comment_threads_y_check CHECK (y_pt BETWEEN -100000 AND 100000),
    status        TEXT         NOT NULL DEFAULT 'open' CONSTRAINT comment_threads_status CHECK (status IN ('open', 'resolved')),
    resolved_by   BIGINT       NULL REFERENCES persons (id),
    resolved_at   TIMESTAMPTZ  NULL,
    created_by    BIGINT       NOT NULL REFERENCES persons (id),
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    CONSTRAINT comment_threads_anchor_target CHECK ((anchor_kind = 'position') = (anchor_target IS NULL)),
    CONSTRAINT comment_threads_resolved CHECK ((status = 'resolved') = (resolved_by IS NOT NULL)
        AND (status = 'resolved') = (resolved_at IS NOT NULL))
);

CREATE INDEX comment_threads_diagram ON comment_threads (diagram_id, created_at, id);
CREATE INDEX comment_threads_target ON comment_threads (anchor_target) WHERE anchor_target IS NOT NULL;

GRANT SELECT, INSERT, UPDATE ON comment_threads TO oea_app;

-- A comment. A deleted comment keeps its row (it counts toward the 200 of a thread) without text and mentions.
CREATE TABLE thread_comments (
    id         UUID        PRIMARY KEY,
    thread_id  UUID        NOT NULL REFERENCES comment_threads (id) ON DELETE CASCADE,
    sort_id    BIGSERIAL   NOT NULL,
    author_id  BIGINT      NOT NULL REFERENCES persons (id),
    text       TEXT        NULL CONSTRAINT thread_comments_text_check CHECK (text IS NULL OR char_length(text) BETWEEN 1 AND 4000),
    created_at TIMESTAMPTZ NOT NULL,
    edited_at  TIMESTAMPTZ NULL,
    deleted_at TIMESTAMPTZ NULL,
    CONSTRAINT thread_comments_deleted CHECK ((deleted_at IS NULL) = (text IS NOT NULL))
);

CREATE INDEX thread_comments_thread ON thread_comments (thread_id, sort_id);
CREATE INDEX thread_comments_author ON thread_comments (author_id);

GRANT SELECT, INSERT, UPDATE ON thread_comments TO oea_app;
GRANT USAGE ON SEQUENCE thread_comments_sort_id_seq TO oea_app;

CREATE TABLE thread_comment_mentions (
    comment_id UUID   NOT NULL REFERENCES thread_comments (id) ON DELETE CASCADE,
    person_id  BIGINT NOT NULL REFERENCES persons (id),
    PRIMARY KEY (comment_id, person_id)
);

GRANT SELECT, INSERT, DELETE ON thread_comment_mentions TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Checkpoints and restores of diagrams (change us-166-diagram-checkpoints D1, D2, D5, D7; US-166, REQ-204;
-- docs/data-model.puml, business-objects/diagram.md).
-- ---------------------------------------------------------------------------------------------------------------------

-- A named state of a diagram: the position of the operation log after the last applied operation when it was named.
-- A checkpoint is only renamed, never deleted (BR-DG-06); it goes with its diagram.
CREATE TABLE diagram_checkpoints (
    id            UUID        PRIMARY KEY,
    diagram_id    UUID        NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    -- trimmed by the service, 1 to 200 characters (code points)
    name          TEXT        NOT NULL CONSTRAINT diagram_checkpoints_name_check CHECK (char_length(name) BETWEEN 1 AND 200),
    operation_seq BIGINT      NOT NULL CONSTRAINT diagram_checkpoints_seq_check CHECK (operation_seq >= 0),
    -- raised by every rename (ADR-052)
    version       INTEGER     NOT NULL DEFAULT 1 CONSTRAINT diagram_checkpoints_version_check CHECK (version >= 1),
    created_by    BIGINT      NOT NULL REFERENCES persons (id),
    created_at    TIMESTAMPTZ NOT NULL,
    renamed_by    BIGINT      NULL REFERENCES persons (id),
    renamed_at    TIMESTAMPTZ NULL,
    CONSTRAINT diagram_checkpoints_renamed CHECK ((renamed_by IS NULL) = (renamed_at IS NULL))
);

-- the name is unique within the diagram regardless of case
CREATE UNIQUE INDEX diagram_checkpoints_name ON diagram_checkpoints (diagram_id, lower(name));
CREATE INDEX diagram_checkpoints_list ON diagram_checkpoints (diagram_id, operation_seq DESC, id);

GRANT SELECT, INSERT, UPDATE ON diagram_checkpoints TO oea_app;

-- The marker of a restore: the versions of the restore lie between first_seq and last_seq (design D5). The state restored
-- to is a checkpoint (shown with its current name) or the end of a version.
CREATE TABLE diagram_restores (
    id               UUID        PRIMARY KEY,
    diagram_id       UUID        NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    person_id        BIGINT      NOT NULL REFERENCES persons (id),
    restored_at      TIMESTAMPTZ NOT NULL,
    -- the position of the operation log the diagram was restored to
    restored_seq     BIGINT      NOT NULL CONSTRAINT diagram_restores_restored_seq CHECK (restored_seq >= 0),
    checkpoint_id    UUID        NULL REFERENCES diagram_checkpoints (id) ON DELETE CASCADE,
    state_version_id BIGINT      NULL,
    -- the operations the restore wrote; both are the last position when it wrote none
    first_seq        BIGINT      NOT NULL,
    last_seq         BIGINT      NOT NULL,
    operation_count  INTEGER     NOT NULL CONSTRAINT diagram_restores_count CHECK (operation_count BETWEEN 0 AND 20000),
    skipped          JSONB       NOT NULL DEFAULT '[]'::jsonb,
    CONSTRAINT diagram_restores_state CHECK ((checkpoint_id IS NULL) <> (state_version_id IS NULL))
);

CREATE INDEX diagram_restores_diagram ON diagram_restores (diagram_id, last_seq DESC);

GRANT SELECT, INSERT ON diagram_restores TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Deletions and restores of deleted entities for the recent changes of the message log (US-172, REQ-224; design D4 of
-- us-172-message-log). A deletion and an undeletion write no version (ADR-019), so they get a row of their own here:
-- one row per operation, for the entity deleted or restored on its own; what the cascade took along is only counted.
-- Append-only for the runtime role, as the version headers. The audit log is not the source: only auditors read it.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE entity_lifecycle_events (
    id             BIGSERIAL   PRIMARY KEY,
    entity_id      INTEGER     NOT NULL REFERENCES entities (id),
    kind           TEXT        NOT NULL CHECK (kind IN ('deleted', 'undeleted')),
    changed_by     BIGINT      NOT NULL REFERENCES persons (id),
    changed_at     TIMESTAMPTZ NOT NULL,
    cascaded_count INTEGER     NOT NULL DEFAULT 0 CHECK (cascaded_count >= 0)
);

-- The merge with the version headers reads both newest first by (changed_at, id) (design D4)
CREATE INDEX entity_lifecycle_events_recent ON entity_lifecycle_events (changed_at DESC, id DESC);
CREATE INDEX entity_lifecycle_events_entity ON entity_lifecycle_events (entity_id);

GRANT SELECT, INSERT ON entity_lifecycle_events TO oea_app;
GRANT USAGE ON SEQUENCE entity_lifecycle_events_id_seq TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Writing a document together (US-178, design D4 and D6 of change us-178-document-co-editing).
--
-- The shared text of a chapter is stored as Yjs updates the server does not read. A state exists while a chapter
-- has writers and is dropped at the end of its last session; an epoch is one continuous run of updates.
-- ---------------------------------------------------------------------------------------------------------------------

CREATE TABLE documentation_text_states (
    id                  UUID        PRIMARY KEY,
    entity_chapter_id   UUID        REFERENCES entity_document_chapters (id) ON DELETE CASCADE,
    solution_chapter_id UUID        REFERENCES solution_document_chapters (id) ON DELETE CASCADE,
    epoch               UUID        NOT NULL,
    -- the version of the chapter the seed was taken from; null until the first writer seeded the state
    seed_version        BIGINT      NULL,
    snapshot            BYTEA       NULL,
    snapshot_seq        BIGINT      NOT NULL DEFAULT 0 CONSTRAINT documentation_text_states_snapshot_seq CHECK (snapshot_seq >= 0),
    seq                 BIGINT      NOT NULL DEFAULT 0 CONSTRAINT documentation_text_states_seq CHECK (seq >= snapshot_seq),
    -- the highest seq a saved version covers, the chapter version and the text of the last save of the session; a
    -- chapter version beyond it was written from elsewhere and is merged into the shared text (design D7)
    saved_seq           BIGINT      NOT NULL DEFAULT 0 CONSTRAINT documentation_text_states_saved_seq CHECK (saved_seq >= 0),
    saved_version       BIGINT      NOT NULL,
    saved_content       TEXT        NOT NULL CONSTRAINT documentation_text_states_saved_content CHECK (length(saved_content) <= 100000),
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT documentation_text_states_one_chapter CHECK ((entity_chapter_id IS NULL) <> (solution_chapter_id IS NULL))
);

CREATE UNIQUE INDEX documentation_text_states_entity ON documentation_text_states (entity_chapter_id)
    WHERE entity_chapter_id IS NOT NULL;
CREATE UNIQUE INDEX documentation_text_states_solution ON documentation_text_states (solution_chapter_id)
    WHERE solution_chapter_id IS NOT NULL;

GRANT SELECT, INSERT, UPDATE, DELETE ON documentation_text_states TO oea_app;

CREATE TABLE documentation_text_updates (
    state_id  UUID   NOT NULL REFERENCES documentation_text_states (id) ON DELETE CASCADE,
    seq       BIGINT NOT NULL CONSTRAINT documentation_text_updates_seq CHECK (seq >= 1),
    client    BIGINT NOT NULL,
    counter   BIGINT NOT NULL,
    -- empty once a snapshot replaced the update; the row stays to recognize a message sent again
    data      BYTEA  NOT NULL,
    person_id BIGINT NULL REFERENCES persons (id),
    PRIMARY KEY (state_id, seq),
    -- a message is stored once
    CONSTRAINT documentation_text_updates_message UNIQUE (state_id, client, counter)
);

GRANT SELECT, INSERT, UPDATE, DELETE ON documentation_text_updates TO oea_app;

-- ---------------------------------------------------------------------------------------------------------------------
-- Rows every instance starts with
-- ---------------------------------------------------------------------------------------------------------------------

-- Permission catalog and built-in roles, generated from x-oea-permissions and x-oea-builtin-roles
-- of api/openapi.yaml (ADR-032 §3/§4, US-143); a test keeps both in sync.
INSERT INTO permissions (id, category, admin_class, sort_order) VALUES
    ('portal:read', 'portal', false, 0),
    ('entity:read', 'entity', false, 1),
    ('entity:write', 'entity', false, 2),
    ('entity:delete', 'entity', false, 3),
    ('entity:restore', 'entity', false, 4),
    ('catalog:manage', 'catalog', false, 5),
    ('dashboard:manage', 'dashboard', false, 6),
    ('viewpoint:manage', 'viewpoint', false, 7),
    ('plateau:write', 'plateau', false, 8),
    ('plateau:go-live', 'plateau', false, 9),
    ('webhook:manage', 'webhook', false, 10),
    ('analytics:query', 'analytics', false, 11),
    ('audit:read', 'audit', false, 12),
    ('metamodel:write', 'metamodel', true, 13),
    ('solution-metamodel:write', 'solution-metamodel', false, 14),
    ('solution:write', 'solution', false, 15),
    ('visibility:configure', 'visibility', true, 16),
    ('visibility-scope:assign', 'visibility-scope', true, 17),
    ('role:assign', 'role', true, 18),
    ('person:manage', 'person', true, 19),
    ('service-account:manage', 'service-account', true, 20),
    ('auth-config:manage', 'auth-config', true, 21),
    ('settings:manage', 'settings', true, 22);

INSERT INTO authorization_roles (id, name, is_builtin, assignable_to_service_accounts) VALUES
    ('portal-reader', 'Portal Reader', true, false),
    ('viewer', 'Viewer', true, true),
    ('analyst', 'Analyst', true, false),
    ('solution-architect', 'Solution Architect', true, false),
    ('enterprise-architect', 'Enterprise Architect', true, false),
    ('integration-writer', 'Integration Writer', true, true),
    ('auditor', 'Auditor', true, true),
    ('metamodel-admin', 'Metamodel Admin', true, false),
    ('security-admin', 'Security Admin', true, false),
    ('system-admin', 'System Admin', true, false);

INSERT INTO role_permissions (role_id, permission_id) VALUES
    ('portal-reader', 'portal:read'),
    ('viewer', 'portal:read'),
    ('viewer', 'entity:read'),
    ('analyst', 'portal:read'),
    ('analyst', 'entity:read'),
    ('analyst', 'analytics:query'),
    ('solution-architect', 'portal:read'),
    ('solution-architect', 'entity:read'),
    ('solution-architect', 'entity:write'),
    ('solution-architect', 'solution-metamodel:write'),
    ('solution-architect', 'solution:write'),
    ('enterprise-architect', 'portal:read'),
    ('enterprise-architect', 'entity:read'),
    ('enterprise-architect', 'entity:write'),
    ('enterprise-architect', 'entity:delete'),
    ('enterprise-architect', 'entity:restore'),
    ('enterprise-architect', 'catalog:manage'),
    ('enterprise-architect', 'dashboard:manage'),
    ('enterprise-architect', 'viewpoint:manage'),
    ('enterprise-architect', 'plateau:write'),
    ('enterprise-architect', 'plateau:go-live'),
    ('enterprise-architect', 'webhook:manage'),
    ('enterprise-architect', 'solution-metamodel:write'),
    ('enterprise-architect', 'solution:write'),
    ('integration-writer', 'entity:read'),
    ('integration-writer', 'entity:write'),
    ('auditor', 'audit:read'),
    ('metamodel-admin', 'metamodel:write'),
    ('metamodel-admin', 'solution-metamodel:write'),
    ('security-admin', 'visibility:configure'),
    ('security-admin', 'visibility-scope:assign'),
    ('security-admin', 'role:assign'),
    ('security-admin', 'person:manage'),
    ('system-admin', 'role:assign'),
    ('system-admin', 'person:manage'),
    ('system-admin', 'service-account:manage'),
    ('system-admin', 'auth-config:manage'),
    ('system-admin', 'settings:manage');

-- The metamodel of the instance
INSERT INTO metamodel_configurations (id, scope, name) VALUES
    ('00000000-0000-0000-0000-000000000001', 'instance', 'Instance metamodel');

-- The built-in element metatype of structuring aids (US-136). Its UUID is the constant
-- BuiltInMetatypes.STRUCTURING_AID. It is read-only (scope built-in) and has no property mappings.
INSERT INTO metatypes (id, config_id, name, is_connection, sort_order, scope) VALUES
    ('c3f523b8-f07f-5475-9ab0-6f2ea39b537e', '00000000-0000-0000-0000-000000000001', 'Structuring aid', false, 0,
     'built-in');

INSERT INTO metamodel_label_versions (locale) VALUES ('de'), ('en'), ('fr'), ('it');

-- The root of the navigation tree
INSERT INTO tree_nodes (name) VALUES ('Repository');

-- Settings with exactly one row
INSERT INTO visibility_settings (id) VALUES (1);
INSERT INTO diagram_settings (id) VALUES (1);
INSERT INTO diagram_rendering_settings (id) VALUES (1);
INSERT INTO spell_checking_settings (id) VALUES (1);
INSERT INTO person_link_mapping (id) VALUES (1);
INSERT INTO organization_model (id) VALUES (1);
INSERT INTO lineage_model (id) VALUES (1);
INSERT INTO continuum_model (id) VALUES (1);
