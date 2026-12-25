package io.oea.app.entity;

import io.oea.core.entity.MetatypeRuleStore;
import io.oea.core.metamodel.BuiltInMetatypes;
import io.oea.core.solution.SnapshotStore;
import io.oea.core.entity.TypedValue;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * The metamodel rules for writing entities, loaded once per batch (design D2): metatypes with
 * their active property mappings (latest {@code valid_from} not after the reference date,
 * ADR-022), including those inherited from their base types, and the property definitions with
 * their constraints and enum values.
 */
public final class MetatypeRules {

	/** The instance configuration (V5); its metatypes are the ones entities can have. */
	private static final UUID INSTANCE_CONFIGURATION = UUID.fromString("00000000-0000-0000-0000-000000000001");

	/** A property definition with the constraints of its data type. */
	public record Definition(UUID id, String name, String dataType, Integer maxLength, BigDecimal minValue,
			BigDecimal maxValue, String pattern, String visibilityMode, UUID refMetatypeId, Set<String> enumValues) {
	}

	/** The active mapping of a property definition to a metatype. */
	public record Mapping(Definition definition, String necessity, TypedValue defaultValue) {
	}

	/**
	 * A metatype with its active mappings in display order; a connection metatype with its allowed
	 * sources and targets, empty for every metatype (us-036-connection-metatypes D2).
	 */
	public record Metatype(UUID id, String name, boolean connection, Map<UUID, Mapping> mappings,
			Set<UUID> allowedSources, Set<UUID> allowedTargets, boolean composition) {

		public Metatype(UUID id, String name, boolean connection, Map<UUID, Mapping> mappings) {
			this(id, name, connection, mappings, Set.of(), Set.of(), false);
		}

		public Metatype(UUID id, String name, boolean connection, Map<UUID, Mapping> mappings,
				Set<UUID> allowedSources, Set<UUID> allowedTargets) {
			this(id, name, connection, mappings, allowedSources, allowedTargets, false);
		}

	}

	private final Map<UUID, Metatype> metatypes;

	private final Map<UUID, UUID> bases;

	/**
	 * Which restricted properties the writer may write, per property and existing entity
	 * ({@code null} for a new one); none unless given (design D3 of us-126, D6 of us-127).
	 */
	private final BiPredicate<UUID, Integer> restrictedWritable;

	/** All property definitions, also unmapped ones, for snapshots (design D10 of us-153-open-issues). */
	private final Map<UUID, Definition> definitions;

	/** The industry rule of the continuum model, or {@code null} while a part of it is unset. */
	private final IndustryRule industryRule;

	/** The problem rule of the continuum model, or {@code null} while a part of it is unset. */
	private final ProblemRule problemRule;

	/** The properties of which a mapping entry of the package is on the metatype, per metatype (ADR-049). */
	private final Map<UUID, Set<UUID>> packageMappings;

	/**
	 * The industry rule of the continuum model (design D4 of us-107-continuum-building-blocks): an entity of
	 * the ABB metatype or a subtype whose continuum level is the industry level needs a value of the
	 * industry property; design D5 of us-109-patterns-reference-architectures extends it to the reference
	 * architecture metatype ({@code abb} and {@code referenceArchitecture} are each {@code null} while unset,
	 * at least one is set).
	 */
	public record IndustryRule(UUID abb, UUID referenceArchitecture, UUID continuumLevel, String industryLevel,
			UUID industry) {

		/** The metatype of the entity if it is one the rule covers (the metatype or a subtype), or {@code null}. */
		UUID coveredBy(MetatypeRules rules, UUID metatype) {
			if (rules.isA(metatype, this.abb)) {
				return this.abb;
			}
			return rules.isA(metatype, this.referenceArchitecture) ? this.referenceArchitecture : null;
		}

	}

	/**
	 * The problem rule of the continuum model (design D4 of us-109-patterns-reference-architectures): an
	 * entity of the pattern metatype or a subtype needs a value of the problem property.
	 */
	public record ProblemRule(UUID pattern, UUID problem) {
	}

	private MetatypeRules(Map<UUID, Metatype> metatypes, Map<UUID, UUID> bases) {
		this(metatypes, bases, (id, entity) -> false, Map.of(), null, null, Map.of());
	}

	private MetatypeRules(Map<UUID, Metatype> metatypes, Map<UUID, UUID> bases,
			BiPredicate<UUID, Integer> restrictedWritable, Map<UUID, Definition> definitions,
			IndustryRule industryRule, ProblemRule problemRule, Map<UUID, Set<UUID>> packageMappings) {
		this.problemRule = problemRule;
		this.packageMappings = packageMappings;
		this.metatypes = metatypes;
		this.bases = bases;
		this.restrictedWritable = restrictedWritable;
		this.definitions = definitions;
		this.industryRule = industryRule;
	}

	/** The industry rule, or {@code null} while a part of the continuum model it needs is unset. */
	public IndustryRule industryRule() {
		return this.industryRule;
	}

	/** The problem rule, or {@code null} while a part of the continuum model it needs is unset. */
	public ProblemRule problemRule() {
		return this.problemRule;
	}

	/** Whether the metatype is the base type or one of its subtypes. */
	public boolean isA(UUID metatype, UUID base) {
		return metatype != null && base != null && chain(metatype, this.bases).contains(base);
	}

	/** The metatype and all metatypes below it. */
	public Set<UUID> withSubtypes(UUID base) {
		Set<UUID> family = new HashSet<>();
		for (UUID id : this.metatypes.keySet()) {
			if (isA(id, base)) {
				family.add(id);
			}
		}
		return family;
	}

	/**
	 * The rules with the snapshots of a solution (design D10 of us-153-open-issues, US-154 AC3): a
	 * kept property is an optional mapping of its metatype, a kept enumeration value is a value of
	 * the definition again. Only the checks of the deltas of that solution use them.
	 */
	public MetatypeRules withSnapshots(List<SnapshotStore.SnapshotRow> snapshots) {
		if (snapshots.isEmpty()) {
			return this;
		}
		Map<UUID, Metatype> changed = new HashMap<>(this.metatypes);
		for (SnapshotStore.SnapshotRow snapshot : snapshots) {
			Metatype metatype = changed.get(snapshot.metatypeId());
			Definition definition = this.definitions.get(snapshot.propertyDefId());
			if (metatype == null || definition == null) {
				continue;
			}
			Map<UUID, Mapping> mappings = new LinkedHashMap<>(metatype.mappings());
			Mapping mapping = mappings.get(definition.id());
			if (mapping == null) {
				mapping = new Mapping(definition, "optional", null);
			}
			if (snapshot.enumValue() != null && !mapping.definition().enumValues().contains(snapshot.enumValue())) {
				Definition kept = mapping.definition();
				Set<String> values = new java.util.LinkedHashSet<>(kept.enumValues());
				values.add(snapshot.enumValue());
				mapping = new Mapping(new Definition(kept.id(), kept.name(), kept.dataType(), kept.maxLength(),
						kept.minValue(), kept.maxValue(), kept.pattern(), kept.visibilityMode(), kept.refMetatypeId(),
						Set.copyOf(values)), mapping.necessity(), mapping.defaultValue());
			}
			mappings.put(definition.id(), mapping);
			changed.put(metatype.id(), new Metatype(metatype.id(), metatype.name(), metatype.connection(), mappings,
					metatype.allowedSources(), metatype.allowedTargets(), metatype.composition()));
		}
		return new MetatypeRules(changed, this.bases, this.restrictedWritable, this.definitions, this.industryRule,
				this.problemRule, this.packageMappings);
	}

	/**
	 * The rules for a writer who may write the role-restricted properties for which
	 * {@code writable} holds (design D3 of us-126-role-restricted-enforcement).
	 */
	public MetatypeRules forWriter(BiPredicate<UUID, Integer> writable) {
		return new MetatypeRules(this.metatypes, this.bases, writable, this.definitions, this.industryRule,
				this.problemRule, this.packageMappings);
	}

	/**
	 * Whether the writer can change the property of the entity ({@code null} for a new one): a
	 * {@code public} one always, a {@code role-restricted} one with a write role, a
	 * {@code connection-scoped} one for an existing entity in the writer's scope.
	 */
	public boolean writable(Definition definition, Integer entityId) {
		return switch (definition.visibilityMode()) {
			case "public" -> true;
			case "role-restricted" -> this.restrictedWritable.test(definition.id(), entityId);
			case "connection-scoped" -> entityId != null && this.restrictedWritable.test(definition.id(), entityId);
			default -> false;
		};
	}

	/** Loads the rules that apply on the given date from the store of core (ADR-051). */
	public static MetatypeRules load(MetatypeRuleStore store, LocalDate date) {
		Map<UUID, Definition> definitions = new HashMap<>();
		store.definitions()
			.forEach((id, row) -> definitions.put(id, new Definition(id, row.name(), row.dataType(), row.maxLength(),
					row.minValue(), row.maxValue(), row.pattern(), row.visibilityMode(), row.refMetatypeId(),
					row.enumValues())));
		Map<UUID, Metatype> own = new HashMap<>();
		Map<UUID, UUID> bases = new HashMap<>();
		// only the instance metamodel: metatypes of solution extensions get no entities until solutions
		// exist (design D4 of us-037-solution-extensions-and-lock-mode)
		for (MetatypeRuleStore.MetatypeRow row : store.metatypes(INSTANCE_CONFIGURATION)) {
			own.put(row.id(), new Metatype(row.id(), row.name(), row.connection(), new LinkedHashMap<>(), Set.of(),
					Set.of(), row.composition()));
			if (row.baseId() != null) {
				bases.put(row.id(), row.baseId());
			}
		}
		for (MetatypeRuleStore.MappingRow row : store.mappings(date)) {
			Metatype metatype = own.get(row.metatypeId());
			if (metatype == null) {
				continue;
			}
			Definition definition = definitions.get(row.propertyDefId());
			metatype.mappings().put(definition.id(), new Mapping(definition, row.necessity(), row.defaultValue()));
		}
		Map<UUID, Set<UUID>> sources = new HashMap<>();
		Map<UUID, Set<UUID>> targets = new HashMap<>();
		for (MetatypeRuleStore.ConstraintRow row : store.constraints()) {
			(row.source() ? sources : targets).computeIfAbsent(row.metatypeId(), (k) -> new HashSet<>())
				.add(row.allowedMetatypeId());
		}
		// a metatype inherits the mappings of all its base types (us-032-metatype-editing D4)
		Map<UUID, Metatype> metatypes = new HashMap<>();
		own.forEach((id, metatype) -> {
			Map<UUID, Mapping> mappings = new LinkedHashMap<>();
			for (UUID type : chain(id, bases).reversed()) {
				mappings.putAll(own.get(type).mappings());
			}
			metatypes.put(id, new Metatype(id, metatype.name(), metatype.connection(), mappings,
					Set.copyOf(sources.getOrDefault(id, Set.of())), Set.copyOf(targets.getOrDefault(id, Set.of())),
					metatype.composition()));
		});
		MetatypeRuleStore.IndustryRow industry = store.industry();
		IndustryRule industryRule = ((industry.abb() != null || industry.referenceArchitecture() != null)
				&& industry.continuumLevel() != null && industry.industryLevel() != null && industry.industry() != null)
						? new IndustryRule(industry.abb(), industry.referenceArchitecture(), industry.continuumLevel(),
								industry.industryLevel(), industry.industry())
						: null;
		MetatypeRuleStore.ProblemRow problem = store.problem();
		ProblemRule problemRule = (problem.pattern() != null && problem.problem() != null)
				? new ProblemRule(problem.pattern(), problem.problem()) : null;
		Map<UUID, Set<UUID>> packageMappings = new HashMap<>();
		for (MetatypeRuleStore.PackageMappingRow row : store.packageMappings()) {
			packageMappings.computeIfAbsent(row.metatypeId(), (k) -> new HashSet<>()).add(row.propertyDefId());
		}
		return new MetatypeRules(metatypes, bases, (id, entity) -> false, Map.copyOf(definitions), industryRule,
				problemRule, Map.copyOf(packageMappings));
	}

	/** The metatype and its base types, nearest first; stops at a cycle. */
	private static List<UUID> chain(UUID id, Map<UUID, UUID> bases) {
		List<UUID> chain = new ArrayList<>();
		for (UUID type = id; type != null && !chain.contains(type); type = bases.get(type)) {
			chain.add(type);
		}
		return chain;
	}

	/** Rules from the given metatypes (tests). */
	static MetatypeRules of(Metatype... metatypes) {
		Map<UUID, Metatype> byId = new HashMap<>();
		for (Metatype metatype : metatypes) {
			byId.put(metatype.id(), metatype);
		}
		return new MetatypeRules(byId, Map.of());
	}

	/** Rules from the given metatypes and base types (tests). */
	static MetatypeRules of(Map<UUID, UUID> bases, Metatype... metatypes) {
		Map<UUID, Metatype> byId = new HashMap<>();
		for (Metatype metatype : metatypes) {
			byId.put(metatype.id(), metatype);
		}
		return new MetatypeRules(byId, Map.copyOf(bases));
	}

	/**
	 * Whether the connection metatype allows an endpoint of this metatype as source or target: the
	 * metatype or one of its base types is listed, or nothing is listed (us-036-connection-metatypes D2).
	 */
	public boolean allows(Metatype connection, boolean source, UUID endpointMetatype) {
		if (BuiltInMetatypes.STRUCTURING_AID.equals(endpointMetatype)) {
			// a structuring aid has no semantic connections (US-136)
			return false;
		}
		Set<UUID> allowed = source ? connection.allowedSources() : connection.allowedTargets();
		return allowed.isEmpty() || chain(endpointMetatype, this.bases).stream().anyMatch(allowed::contains);
	}

	/** The connection metatype marked as composition (US-135, REQ-142), or {@code null} without one. */
	public Metatype composition() {
		return this.metatypes.values().stream().filter(Metatype::composition).findFirst().orElse(null);
	}

	/**
	 * Whether the property is package content on the metatype: a mapping entry with a scope other than
	 * {@code organization} exists on the metatype or one of its base types, so the value of an imported
	 * entity is locked (design D5 of us-108-sbb-governance-protection; ADR-049). A property of which every entry is the
	 * organization's own is writable on an imported entity.
	 */
	public boolean packageProperty(UUID metatypeId, UUID propertyDefId) {
		for (UUID type : chain(metatypeId, this.bases)) {
			if (this.packageMappings.getOrDefault(type, Set.of()).contains(propertyDefId)) {
				return true;
			}
		}
		return false;
	}

	/** The IDs of all metatypes of the rules. */
	public Set<UUID> metatypeIds() {
		return Set.copyOf(this.metatypes.keySet());
	}

	/** The metatype with this ID, or {@code null}. */
	public Metatype metatype(UUID id) {
		return this.metatypes.get(id);
	}

	/** The property definition with this ID, mapped or not, or {@code null} (only for loaded rules). */
	public Definition definition(UUID id) {
		return this.definitions.get(id);
	}

}
