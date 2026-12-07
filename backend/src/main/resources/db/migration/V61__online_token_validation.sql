-- Optional online token validation per OIDC provider (change us-001-online-token-validation D1; US-001 AC4;
-- docs/data-model.puml). Existing providers keep the current behavior (off). Runs as oea_owner.

ALTER TABLE auth_providers ADD COLUMN online_token_validation BOOLEAN NOT NULL DEFAULT false;
