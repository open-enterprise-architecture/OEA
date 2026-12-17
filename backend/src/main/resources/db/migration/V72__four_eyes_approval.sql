-- Four-eyes approval of privileged changes (change us-150-four-eyes-approval D1, D2, D7; US-150, REQ-194;
-- docs/data-model.puml). Runs as oea_owner.

-- The setting (D1): the switch is system_settings.privileged_assignment_approval (V2); the timeout of new
-- requests and the version column of the resource /admin/settings/privileged-change-approval (ADR-052) are new.
ALTER TABLE system_settings
    ADD COLUMN approval_timeout_days INTEGER NOT NULL DEFAULT 7
        CONSTRAINT system_settings_approval_timeout_days CHECK (approval_timeout_days BETWEEN 1 AND 30),
    ADD COLUMN privileged_change_approval_version INTEGER NOT NULL DEFAULT 1
        CONSTRAINT system_settings_privileged_change_approval_version CHECK (privileged_change_approval_version >= 1);

-- The requests (D2). A request is never deleted. The target rows (a pending assignment, a pending mapping, pending
-- role permissions) reference it by their natural keys; one pending request per target is enforced below.
CREATE TABLE approval_requests (
    id                       UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    kind                     TEXT        NOT NULL CHECK (kind IN ('role-assignment', 'idp-group-mapping', 'role-permission')),
    status                   TEXT        NOT NULL DEFAULT 'pending'
                                         CHECK (status IN ('pending', 'approved', 'rejected', 'expired', 'cancelled')),
    role_id                  TEXT        NOT NULL REFERENCES authorization_roles (id),
    person_id                BIGINT      REFERENCES persons (id),
    assignment_id            UUID        REFERENCES role_assignments (id),
    idp_group_mapping_id     UUID        REFERENCES idp_group_mappings (id),
    proposed_auth_provider_id UUID       REFERENCES auth_providers (id),
    proposed_group_identifier TEXT       CHECK (char_length(proposed_group_identifier) <= 256),
    proposed_role_id         TEXT        REFERENCES authorization_roles (id),
    proposed_active          BOOLEAN,
    permissions              TEXT[]      NOT NULL DEFAULT '{}',
    valid_from               TIMESTAMPTZ,
    valid_to                 TIMESTAMPTZ,
    reason                   TEXT        CHECK (char_length(reason) <= 500),
    sod_conflict             BOOLEAN     NOT NULL DEFAULT false,
    requested_by_person_id   BIGINT      REFERENCES persons (id),
    requested_by_admin_id    UUID        REFERENCES system_admin_accounts (id),
    requested_at             TIMESTAMPTZ NOT NULL,
    expires_at               TIMESTAMPTZ NOT NULL,
    decided_by_person_id     BIGINT      REFERENCES persons (id),
    decided_by_admin_id      UUID        REFERENCES system_admin_accounts (id),
    decided_at               TIMESTAMPTZ,
    decision_reason          TEXT        CHECK (char_length(decision_reason) <= 500),
    -- the cause of a cancellation: setting-off, mapping-changed or mapping-deleted
    cancel_cause             TEXT        CHECK (cancel_cause IN ('setting-off', 'mapping-changed', 'mapping-deleted')),
    withdrawn                BOOLEAN     NOT NULL DEFAULT false,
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

-- In-app notifications (D7). The server stores no text: the client localizes kind and payload.
CREATE TABLE notifications (
    id                  BIGSERIAL   PRIMARY KEY,
    person_id           BIGINT      NOT NULL REFERENCES persons (id),
    kind                TEXT        NOT NULL CHECK (kind IN ('approval-requested', 'approval-approved',
                                    'approval-rejected', 'approval-expired', 'approval-cancelled', 'privileged-change')),
    approval_request_id UUID        REFERENCES approval_requests (id),
    payload             JSONB       NOT NULL DEFAULT '{}'::jsonb,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    read_at             TIMESTAMPTZ
);

CREATE INDEX notifications_person_created ON notifications (person_id, created_at DESC, id DESC);
CREATE INDEX notifications_person_unread ON notifications (person_id) WHERE read_at IS NULL;
CREATE INDEX notifications_created ON notifications (created_at);

REVOKE ALL ON approval_requests, notifications FROM PUBLIC;
-- Requests are never deleted; notifications are deleted by the retention job (90 days)
GRANT SELECT, INSERT, UPDATE ON approval_requests TO oea_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON notifications TO oea_app;
GRANT USAGE ON SEQUENCE notifications_id_seq TO oea_app;
-- The pending permissions of a rejected, expired or cancelled request are deleted (D5), so the role can
-- request them again later
GRANT DELETE ON role_permissions TO oea_app;
