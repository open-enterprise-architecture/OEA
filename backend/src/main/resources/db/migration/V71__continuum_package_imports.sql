-- Imports of continuum content packages (change us-112-continuum-content-import D6; US-112, US-113, US-114;
-- docs/data-model.puml). Runs as oea_owner.

-- One row per successful import of a content package: the package, its version and name (the formats of V67),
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

REVOKE ALL ON continuum_package_imports FROM PUBLIC;
GRANT SELECT, INSERT ON continuum_package_imports TO oea_app;
GRANT USAGE ON SEQUENCE continuum_package_imports_id_seq TO oea_app;
