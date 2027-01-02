package io.oea.app.metamodel;

import java.util.List;
import java.util.Map;

/**
 * What an import of a metamodel file would do (change us-033-metamodel-file-import, design D2 to D6): the entries with
 * their status, the fingerprint of the comparison and, for the import, what to write per entry.
 *
 * @param operations what to write per key of an entry, for the importer
 */
public record MetamodelFilePlan(MetamodelFile file, List<Entry> entries, String fingerprint,
		Map<String, Object> operations) {

	/** The kinds of entries, in the order in which the import writes them. */
	public static final List<String> KINDS = List.of("package", "architectureLayer", "propertyCategory",
			"propertyDefinition", "metatype", "packageAddition", "mandatoryConnection", "viewpoint", "documentCollection", "organizationModel",
			"lineageModel", "continuumModel", "packageLabels");

	/** What bringing an installed package to the version of the file deletes (design D6). */
	public record Losses(int entitiesWithRemovedValues, int viewpointsDeleted, int diagramsDeleted,
			int organizationMappingsRemoved, int layerAssignmentsCleared) {

		/** Whether the import deletes data that a person has to confirm. */
		public boolean any() {
			return this.entitiesWithRemovedValues + this.viewpointsDeleted + this.diagramsDeleted
					+ this.organizationMappingsRemoved + this.layerAssignmentsCleared > 0;
		}

	}

	/** One entry of the preview; {@code id} is the ID in the file, {@code null} for a package and the single entries. */
	public record Entry(String key, String kind, java.util.UUID id, String name, String status, String reason,
			String message, List<String> changedFields, List<String> requires, boolean selected, String version,
			String installedVersion, Losses losses) {

		/** Whether the entry can be chosen. */
		public boolean choosable() {
			return "new".equals(this.status) || "changed".equals(this.status);
		}

	}

	/** The entry with the key, or {@code null}. */
	public Entry entry(String key) {
		return this.entries.stream().filter((entry) -> entry.key().equals(key)).findFirst().orElse(null);
	}

}
