package io.oea.app.entity;

/**
 * The package an imported entity or connection came from (design D4 of us-108-sbb-governance-protection): its ID, its
 * version and its display name at the import.
 */
public record SourcePackage(String packageId, String version, String name) {
}
