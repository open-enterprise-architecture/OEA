package io.oea.app.continuum;

import io.oea.app.metamodel.ContinuumModels;
import io.oea.core.metamodel.ContinuumModelStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The content package after the schema check (design D1 of us-112-continuum-content-import): the typed members with
 * their position in the file. IDs are canonical lower-case UUIDs, the text under which the entities store them as
 * external IDs.
 */
public final class ContinuumContent {

	private ContinuumContent() {
	}

	/** The ID of a part of the continuum model in the stored parts, or {@code null} while it is unset. */
	public static UUID id(ContinuumModels.Part part, ContinuumModelStore.Parts parts) {
		return switch (part) {
			case ABB -> parts.abb();
			case SBB -> parts.sbb();
			case REFINES -> parts.refines();
			case IMPLEMENTS -> parts.implementsType();
			case INSTANCE_OF -> parts.instanceOf();
			case CONFORMS_TO -> parts.conformsTo();
			case CONTINUUM_LEVEL -> parts.continuumLevel();
			case INDUSTRY_LEVEL -> parts.industryLevel();
			case INDUSTRY -> parts.industry();
			case GOVERNANCE_STATUS -> parts.governanceStatus();
			case PROHIBITED_STATUS -> parts.prohibitedStatus();
			case PATTERN -> parts.pattern();
			case REFERENCE_ARCHITECTURE -> parts.referenceArchitecture();
			case COMPOSED_OF -> parts.composedOf();
			case RELATED_TO -> parts.relatedTo();
			case PROBLEM -> parts.problem();
			case ARCHITECTURE_GOVERNANCE_STATUS -> parts.architectureGovernanceStatus();
			case APPROVED_STATUS -> parts.approvedStatus();
			case DEPRECATED_STATUS -> parts.deprecatedStatus();
			case TRM_CATEGORY -> parts.trmCategory();
			case CLASSIFIED_IN -> parts.classifiedIn();
			case PREFERRED_STANDARD -> parts.preferredStandard();
			case ACCEPTED_ALTERNATIVE -> parts.acceptedAlternative();
			case DEPRECATED_OPTION -> parts.deprecatedOption();
			case EVALUATION_CRITERIA -> parts.evaluationCriteria();
			case LAST_REVIEWED -> parts.lastReviewed();
		};
	}

	/** The part of the continuum model an element names. */
	public enum ElementPart {

		ABB("abb", ContinuumModels.Part.ABB, "abb"), SBB("sbb", ContinuumModels.Part.SBB, "sbb"),
		PATTERN("pattern", ContinuumModels.Part.PATTERN, "pattern"),
		REFERENCE_ARCHITECTURE("referenceArchitecture", ContinuumModels.Part.REFERENCE_ARCHITECTURE,
				"referenceArchitecture"),
		TRM_CATEGORY("trmCategory", ContinuumModels.Part.TRM_CATEGORY, "trmCategory");

		private final String field;

		private final ContinuumModels.Part part;

		private final String kind;

		ElementPart(String field, ContinuumModels.Part part, String kind) {
			this.field = field;
			this.part = part;
			this.kind = kind;
		}

		/** The name in the package. */
		public String field() {
			return this.field;
		}

		/** The part of the continuum model. */
		public ContinuumModels.Part part() {
			return this.part;
		}

		/** The kind named in the preview and the log. */
		public String kind() {
			return this.kind;
		}

		static ElementPart of(String field) {
			for (ElementPart candidate : values()) {
				if (candidate.field.equals(field)) {
					return candidate;
				}
			}
			return null;
		}

	}

	/** The part of the continuum model a connection names. */
	public enum ConnectionPart {

		REFINES("refines", ContinuumModels.Part.REFINES), IMPLEMENTS("implements", ContinuumModels.Part.IMPLEMENTS),
		COMPOSED_OF("composedOf", ContinuumModels.Part.COMPOSED_OF),
		RELATED_TO("relatedTo", ContinuumModels.Part.RELATED_TO),
		CLASSIFIED_IN("classifiedIn", ContinuumModels.Part.CLASSIFIED_IN),
		PREFERRED_STANDARD("preferredStandard", ContinuumModels.Part.PREFERRED_STANDARD),
		ACCEPTED_ALTERNATIVE("acceptedAlternative", ContinuumModels.Part.ACCEPTED_ALTERNATIVE),
		DEPRECATED_OPTION("deprecatedOption", ContinuumModels.Part.DEPRECATED_OPTION);

		private final String field;

		private final ContinuumModels.Part part;

		ConnectionPart(String field, ContinuumModels.Part part) {
			this.field = field;
			this.part = part;
		}

		public String field() {
			return this.field;
		}

		public ContinuumModels.Part part() {
			return this.part;
		}

		static ConnectionPart of(String field) {
			for (ConnectionPart candidate : values()) {
				if (candidate.field.equals(field)) {
					return candidate;
				}
			}
			return null;
		}

	}

	/** The value parts a package may name in {@code values}, each a property of the continuum model. */
	public static final Map<String, ContinuumModels.Part> VALUE_PARTS = Map.of("continuumLevel",
			ContinuumModels.Part.CONTINUUM_LEVEL, "industry", ContinuumModels.Part.INDUSTRY, "governanceStatus",
			ContinuumModels.Part.GOVERNANCE_STATUS, "architectureGovernanceStatus",
			ContinuumModels.Part.ARCHITECTURE_GOVERNANCE_STATUS, "problem", ContinuumModels.Part.PROBLEM,
			"evaluationCriteria", ContinuumModels.Part.EVALUATION_CRITERIA);

	/** An element of the package at {@code /elements/<index>}. */
	public record Element(int index, String id, ElementPart part, String name, String description, String parentId,
			Map<String, String> values) {
	}

	/** A connection of the package at {@code /connections/<index>}. */
	public record Connection(int index, String id, ConnectionPart part, String sourceId, String targetId,
			String description, Map<String, String> values) {
	}

	/** The content package. */
	public record Content(String packageId, String version, String name, String publisher, String description,
			String source, List<Element> elements, List<Connection> connections) {
	}

}
