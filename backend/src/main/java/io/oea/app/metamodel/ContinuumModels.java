package io.oea.app.metamodel;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.metamodel.ContinuumModelStore;
import io.oea.core.metamodel.ContinuumModelStore.Row;
import io.oea.core.metamodel.MetatypeStore;
import io.oea.core.metamodel.PropertyDefinitionStore;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The continuum model of the instance (design D2, D3 of us-107-continuum-building-blocks): which
 * metatypes play ABB, SBB, pattern, reference architecture, refines, implements, instance-of,
 * conforms-to, composed-of and related-to, which properties play the continuum level, the industry,
 * the SBB governance status, the problem of a pattern and the architecture governance status, and
 * which values mean the industry level, prohibited, deprecated and approved (changes
 * us-109-patterns-reference-architectures D2, us-118-abb-coverage D5 and us-115-trm-categories D1: twenty-six parts). A metamodel administrator sets the parts with {@code If-Match}; a
 * package import fills the parts that are unset. The permissions are checked from the contract;
 * the metamodel lock mode applies to the write.
 */
@Service
public class ContinuumModels {

	/** What a part names. */
	public enum Kind {

		ELEMENT_METATYPE, CONNECTION_METATYPE, ENUM_PROPERTY, TEXT_PROPERTY, DATE_PROPERTY, ENUM_VALUE

	}

	/** The parts, with their API names. */
	public enum Part {

		ABB("abb", Kind.ELEMENT_METATYPE), SBB("sbb", Kind.ELEMENT_METATYPE),
		REFINES("refines", Kind.CONNECTION_METATYPE), IMPLEMENTS("implements", Kind.CONNECTION_METATYPE),
		INSTANCE_OF("instanceOf", Kind.CONNECTION_METATYPE), CONFORMS_TO("conformsTo", Kind.CONNECTION_METATYPE),
		CONTINUUM_LEVEL("continuumLevel", Kind.ENUM_PROPERTY), INDUSTRY_LEVEL("industryLevel", Kind.ENUM_VALUE),
		INDUSTRY("industry", Kind.TEXT_PROPERTY), GOVERNANCE_STATUS("governanceStatus", Kind.ENUM_PROPERTY),
		PROHIBITED_STATUS("prohibitedStatus", Kind.ENUM_VALUE), PATTERN("pattern", Kind.ELEMENT_METATYPE),
		REFERENCE_ARCHITECTURE("referenceArchitecture", Kind.ELEMENT_METATYPE),
		COMPOSED_OF("composedOf", Kind.CONNECTION_METATYPE), RELATED_TO("relatedTo", Kind.CONNECTION_METATYPE),
		PROBLEM("problem", Kind.TEXT_PROPERTY),
		ARCHITECTURE_GOVERNANCE_STATUS("architectureGovernanceStatus", Kind.ENUM_PROPERTY),
		APPROVED_STATUS("approvedStatus", Kind.ENUM_VALUE), DEPRECATED_STATUS("deprecatedStatus", Kind.ENUM_VALUE),
		TRM_CATEGORY("trmCategory", Kind.ELEMENT_METATYPE), CLASSIFIED_IN("classifiedIn", Kind.CONNECTION_METATYPE),
		PREFERRED_STANDARD("preferredStandard", Kind.CONNECTION_METATYPE),
		ACCEPTED_ALTERNATIVE("acceptedAlternative", Kind.CONNECTION_METATYPE),
		DEPRECATED_OPTION("deprecatedOption", Kind.CONNECTION_METATYPE),
		EVALUATION_CRITERIA("evaluationCriteria", Kind.TEXT_PROPERTY), LAST_REVIEWED("lastReviewed", Kind.DATE_PROPERTY);

		private final String field;

		private final Kind kind;

		Part(String field, Kind kind) {
			this.field = field;
			this.kind = kind;
		}

		/** The name in the API. */
		public String field() {
			return this.field;
		}

		/** What the part names. */
		public Kind kind() {
			return this.kind;
		}

		/** The property part a value part belongs to, or {@code null}. */
		public Part property() {
			return switch (this) {
				case INDUSTRY_LEVEL -> CONTINUUM_LEVEL;
				case PROHIBITED_STATUS, DEPRECATED_STATUS -> GOVERNANCE_STATUS;
				case APPROVED_STATUS -> ARCHITECTURE_GOVERNANCE_STATUS;
				default -> null;
			};
		}

		/** The ID of this part in the given parts, or {@code null}. */
		public UUID of(Parts parts) {
			return switch (this) {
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

	}

	private final ContinuumModelStore store;

	private final MetatypeStore metatypes;

	private final PropertyDefinitionStore properties;

	private final MetamodelEffects effects;

	private final MetamodelConfigurations configurations;

	private final AuditWriter audit;

	private final Clock clock;

	ContinuumModels(ContinuumModelStore store, MetatypeStore metatypes, PropertyDefinitionStore properties,
			MetamodelEffects effects, MetamodelConfigurations configurations, AuditWriter audit, Clock clock) {
		this.store = store;
		this.metatypes = metatypes;
		this.properties = properties;
		this.effects = effects;
		this.configurations = configurations;
		this.audit = audit;
		this.clock = clock;
	}

	/** The IDs of the parts, each {@code null} while unset. */
	public record Parts(UUID abb, UUID sbb, UUID refines, UUID implementsType, UUID instanceOf, UUID conformsTo,
			UUID continuumLevel, UUID industryLevel, UUID industry, UUID governanceStatus, UUID prohibitedStatus,
			UUID pattern, UUID referenceArchitecture, UUID composedOf, UUID relatedTo, UUID problem,
			UUID architectureGovernanceStatus, UUID approvedStatus, UUID deprecatedStatus, UUID trmCategory,
			UUID classifiedIn, UUID preferredStandard, UUID acceptedAlternative, UUID deprecatedOption,
			UUID evaluationCriteria, UUID lastReviewed) {

		static Parts of(ContinuumModelStore.Parts parts) {
			return new Parts(parts.abb(), parts.sbb(), parts.refines(), parts.implementsType(), parts.instanceOf(),
					parts.conformsTo(), parts.continuumLevel(), parts.industryLevel(), parts.industry(),
					parts.governanceStatus(), parts.prohibitedStatus(), parts.pattern(), parts.referenceArchitecture(),
					parts.composedOf(), parts.relatedTo(), parts.problem(), parts.architectureGovernanceStatus(),
					parts.approvedStatus(), parts.deprecatedStatus(), parts.trmCategory(), parts.classifiedIn(),
					parts.preferredStandard(), parts.acceptedAlternative(), parts.deprecatedOption(),
					parts.evaluationCriteria(), parts.lastReviewed());
		}

		ContinuumModelStore.Parts toStore() {
			return new ContinuumModelStore.Parts(this.abb, this.sbb, this.refines, this.implementsType,
					this.instanceOf, this.conformsTo, this.continuumLevel, this.industryLevel, this.industry,
					this.governanceStatus, this.prohibitedStatus, this.pattern, this.referenceArchitecture,
					this.composedOf, this.relatedTo, this.problem, this.architectureGovernanceStatus,
					this.approvedStatus, this.deprecatedStatus, this.trmCategory, this.classifiedIn,
					this.preferredStandard, this.acceptedAlternative, this.deprecatedOption,
					this.evaluationCriteria, this.lastReviewed);
		}

		/** The parts with the given part replaced. */
		Parts with(Part part, UUID id) {
			UUID[] values = new UUID[Part.values().length];
			for (Part each : Part.values()) {
				values[each.ordinal()] = (each == part) ? id : each.of(this);
			}
			return new Parts(values[0], values[1], values[2], values[3], values[4], values[5], values[6], values[7],
					values[8], values[9], values[10], values[11], values[12], values[13], values[14], values[15],
					values[16], values[17], values[18], values[19], values[20], values[21], values[22], values[23],
					values[24], values[25]);
		}

	}

	/** The names of the parts, each {@code null} while unset. */
	public record Names(String abb, String sbb, String refines, String implementsType, String instanceOf,
			String conformsTo, String continuumLevel, String industryLevel, String industry, String governanceStatus,
			String prohibitedStatus, String pattern, String referenceArchitecture, String composedOf,
			String relatedTo, String problem, String architectureGovernanceStatus, String approvedStatus,
			String deprecatedStatus, String trmCategory, String classifiedIn, String preferredStandard,
			String acceptedAlternative, String deprecatedOption, String evaluationCriteria, String lastReviewed) {

		static Names of(ContinuumModelStore.Names names) {
			return new Names(names.abb(), names.sbb(), names.refines(), names.implementsType(), names.instanceOf(),
					names.conformsTo(), names.continuumLevel(), names.industryLevel(), names.industry(),
					names.governanceStatus(), names.prohibitedStatus(), names.pattern(), names.referenceArchitecture(),
					names.composedOf(), names.relatedTo(), names.problem(), names.architectureGovernanceStatus(),
					names.approvedStatus(), names.deprecatedStatus(), names.trmCategory(), names.classifiedIn(),
					names.preferredStandard(), names.acceptedAlternative(), names.deprecatedOption(),
					names.evaluationCriteria(), names.lastReviewed());
		}

	}

	/** The parts with their names and the version. */
	public record View(Parts parts, Names names, int version) {

		static View of(Row row) {
			return new View(Parts.of(row.parts()), Names.of(row.names()), row.version());
		}

	}

	/** The continuum model. */
	@Transactional(readOnly = true)
	public View get() {
		return View.of(this.store.get());
	}

	/**
	 * Sets the parts with the expected version.
	 *
	 * @throws MetamodelChangeException in {@code import-only} (403), without the expected version
	 *     (428), with a stale one (412), for a part of the wrong kind, a value part without or outside
	 *     its property, or the same metatype for ABB and SBB (422, naming the part)
	 * @throws PermissionDeniedException for a principal without a person (403)
	 */
	@Transactional
	public View update(OeaPrincipal principal, Parts requested, Long expectedVersion) {
		Long person = principal.personId();
		if (person == null) {
			throw new PermissionDeniedException();
		}
		this.effects.lock();
		this.configurations.requireWritable(principal, PackageImporter.INSTANCE_CONFIGURATION);
		Row current = this.store.lock();
		if (expectedVersion == null) {
			throw MetamodelChangeException.preconditionRequired("continuum model");
		}
		if (expectedVersion != current.version()) {
			throw MetamodelChangeException.staleVersion("continuum model", current.version());
		}
		check(requested);
		Map<String, Object> changed = changes(Parts.of(current.parts()), requested);
		if (changed.isEmpty()) {
			return View.of(current);
		}
		Row updated = this.store.update(requested.toStore(), person, this.clock.instant());
		audit(principal, changed, updated.version(), null);
		return View.of(updated);
	}

	/**
	 * Fills the parts of the package that are unset and leaves the others; audits the filled parts
	 * with {@code cause: package-import}. The package validator checked the kind of the elements. A
	 * value part is filled only when its property part names the property of the value afterwards.
	 *
	 * @return the filled parts in the order of {@link Part}
	 */
	@Transactional
	public List<Part> fillUnset(OeaPrincipal principal, Parts fromPackage, String packageId) {
		Row current = this.store.lock();
		Parts now = Parts.of(current.parts());
		List<Part> filled = new ArrayList<>();
		Parts merged = now;
		// property and metatype parts first, so that the value parts see the property that is set afterwards
		for (Part part : Part.values()) {
			if (part.kind() == Kind.ENUM_VALUE) {
				continue;
			}
			if (part.of(now) == null && part.of(fromPackage) != null) {
				merged = merged.with(part, part.of(fromPackage));
				filled.add(part);
			}
		}
		for (Part part : Part.values()) {
			if (part.kind() != Kind.ENUM_VALUE || part.of(now) != null || part.of(fromPackage) == null) {
				continue;
			}
			UUID property = part.property().of(merged);
			if (part == Part.DEPRECATED_STATUS && part.of(fromPackage).equals(merged.prohibitedStatus())) {
				// the deprecated value must differ from the prohibited one the organization set
				continue;
			}
			if (property != null && this.properties.enumValue(part.of(fromPackage), property).isPresent()) {
				merged = merged.with(part, part.of(fromPackage));
				filled.add(part);
			}
		}
		if (filled.isEmpty()) {
			return filled;
		}
		filled.sort(java.util.Comparator.comparingInt(Part::ordinal));
		Row updated = this.store.updateBySystem(merged.toStore(), this.clock.instant());
		audit(principal, changes(now, merged), updated.version(), packageId);
		return filled;
	}

	/**
	 * Sets the parts that the metamodel file names and keeps the others (design D5 of us-033-metamodel-file-import):
	 * the lock mode and the version of the screen do not apply, the merged parts are checked like an edit and the change
	 * is audited with the batch of the import.
	 *
	 * @return the parts that changed
	 * @throws PermissionDeniedException for a principal without a person (403)
	 * @throws MetamodelChangeException naming the part when the merged parts violate a rule (422)
	 */
	@Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
	public List<Part> setByImport(OeaPrincipal principal, Parts fromFile, UUID batchId) {
		Long person = principal.personId();
		if (person == null) {
			throw new PermissionDeniedException();
		}
		Row current = this.store.lock();
		Parts now = Parts.of(current.parts());
		Parts merged = now;
		for (Part part : Part.values()) {
			if (part.of(fromFile) != null) {
				merged = merged.with(part, part.of(fromFile));
			}
		}
		check(merged);
		List<Part> changed = new ArrayList<>();
		for (Part part : Part.values()) {
			if (!Objects.equals(part.of(now), part.of(merged))) {
				changed.add(part);
			}
		}
		if (changed.isEmpty()) {
			return changed;
		}
		Row updated = this.store.update(merged.toStore(), person, this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("parts", changes(now, merged));
		details.put("version", updated.version());
		details.put("cause", "file-import");
		details.put("batchId", batchId.toString());
		this.audit.append(new AuditEvent("metamodel.continuum-model-updated", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "continuum-model", "1", details));
		return changed;
	}

	private void check(Parts requested) {
		for (Part part : Part.values()) {
			UUID id = part.of(requested);
			if (id == null) {
				continue;
			}
			switch (part.kind()) {
				case ELEMENT_METATYPE, CONNECTION_METATYPE -> {
					Optional<Boolean> connection = this.metatypes.isConnection(id);
					boolean wantsConnection = part.kind() == Kind.CONNECTION_METATYPE;
					if (connection.isEmpty() || connection.get() != wantsConnection) {
						throw MetamodelChangeException.invalid(part.field(), "The part " + part.field()
								+ " must be an existing " + (wantsConnection ? "connection" : "element") + " metatype.");
					}
				}
				case ENUM_PROPERTY -> {
					if (!propertyOfType(id, Set.of("enum"))) {
						throw MetamodelChangeException.invalid(part.field(),
								"The part " + part.field() + " must be an existing enum property.");
					}
				}
				case TEXT_PROPERTY -> {
					if (!propertyOfType(id, Set.of("string", "text"))) {
						throw MetamodelChangeException.invalid(part.field(),
								"The part " + part.field() + " must be an existing string or text property.");
					}
				}
				case DATE_PROPERTY -> {
					if (!propertyOfType(id, Set.of("date"))) {
						throw MetamodelChangeException.invalid(part.field(),
								"The part " + part.field() + " must be an existing date property.");
					}
				}
				case ENUM_VALUE -> {
					UUID property = part.property().of(requested);
					if (property == null) {
						throw MetamodelChangeException.invalid(part.field(), "The part " + part.field()
								+ " needs the part " + part.property().field() + ".");
					}
					if (this.properties.enumValue(id, property).isEmpty()) {
						throw MetamodelChangeException.invalid(part.field(), "The part " + part.field()
								+ " must be a value of the property of " + part.property().field() + ".");
					}
				}
			}
		}
		if (requested.deprecatedStatus() != null && requested.deprecatedStatus().equals(requested.prohibitedStatus())) {
			throw MetamodelChangeException.invalid(Part.DEPRECATED_STATUS.field(),
					"The deprecated and the prohibited value must differ.");
		}
		// five distinct element metatypes and three distinct assignment connection metatypes; a repeated
		// one is named at the later part in this order
		distinct(requested, Part.ABB, Part.SBB, Part.PATTERN, Part.REFERENCE_ARCHITECTURE, Part.TRM_CATEGORY);
		distinct(requested, Part.PREFERRED_STANDARD, Part.ACCEPTED_ALTERNATIVE, Part.DEPRECATED_OPTION);
	}

	private static void distinct(Parts requested, Part... group) {
		for (int later = 1; later < group.length; later++) {
			UUID id = group[later].of(requested);
			for (int earlier = 0; id != null && earlier < later; earlier++) {
				if (id.equals(group[earlier].of(requested))) {
					throw MetamodelChangeException.invalid(group[later].field(), "The part " + group[later].field()
							+ " must not be the metatype of the part " + group[earlier].field() + ".");
				}
			}
		}
	}

	private boolean propertyOfType(UUID id, Set<String> types) {
		return this.properties.stored(id).map((row) -> types.contains(row.dataType())).orElse(false);
	}

	private static Map<String, Object> changes(Parts before, Parts after) {
		Map<String, Object> changed = new LinkedHashMap<>();
		for (Part part : Part.values()) {
			UUID old = part.of(before);
			UUID now = part.of(after);
			if (!Objects.equals(old, now)) {
				Map<String, Object> detail = new LinkedHashMap<>();
				detail.put("old", (old != null) ? old.toString() : "");
				detail.put("new", (now != null) ? now.toString() : "");
				changed.put(part.field(), detail);
			}
		}
		return changed;
	}

	private void audit(OeaPrincipal principal, Map<String, Object> changed, int version, String packageId) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("parts", changed);
		details.put("version", version);
		if (packageId != null) {
			details.put("cause", "package-import");
			details.put("packageId", packageId);
		}
		this.audit.append(new AuditEvent("metamodel.continuum-model-updated", AuditEvent.Category.CHANGE,
				AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal),
				"continuum-model", "1", details));
	}

}
