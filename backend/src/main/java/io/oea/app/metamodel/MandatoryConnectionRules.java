package io.oea.app.metamodel;

import io.oea.app.security.OeaPrincipal;
import io.oea.core.entity.MandatoryConnectionStore;
import io.oea.core.metamodel.BuiltInMetatypes;
import io.oea.core.metamodel.ConnectionConstraintStore;
import io.oea.core.metamodel.MandatoryConnectionRuleStore;
import io.oea.core.metamodel.MandatoryConnectionRuleStore.RuleRow;
import io.oea.core.metamodel.MetatypeStore;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The mandatory connections of element metatypes (US-189, REQ-243; design D1, D2 of
 * us-189-mandatory-connections): defining and removing them, and the check that the connection metatype
 * allows what a rule asks for. A rule counts as part of the metatype and its version.
 */
@Service
public class MandatoryConnectionRules {

	/** The most rules a metatype has itself. */
	public static final int MAXIMUM_RULES = 20;

	private final MandatoryConnectionRuleStore store;

	private final MandatoryConnectionStore entities;

	private final MetatypeStore metatypes;

	private final ConnectionConstraintStore constraints;

	private final MetamodelEffects effects;

	private final MetamodelConfigurations configurations;

	private final MetamodelVersions versions;

	private final MetamodelAudit audit;

	public MandatoryConnectionRules(MandatoryConnectionRuleStore store, MandatoryConnectionStore entities,
			MetatypeStore metatypes, ConnectionConstraintStore constraints, MetamodelEffects effects,
			MetamodelConfigurations configurations, MetamodelVersions versions, MetamodelAudit audit) {
		this.store = store;
		this.entities = entities;
		this.metatypes = metatypes;
		this.constraints = constraints;
		this.effects = effects;
		this.configurations = configurations;
		this.versions = versions;
		this.audit = audit;
	}

	/** {@code direction} is seen from the entity; {@code otherMetatypeId} is {@code null} for any metatype. */
	public record Input(UUID connectionMetatypeId, String direction, UUID otherMetatypeId) {
	}

	/** A rule with the subtypes that it covers and that fulfil it. */
	public record Active(UUID id, String label, MandatoryConnectionStore.Search search) {

		public boolean appliesTo(UUID metatypeId) {
			return this.search.metatypes().contains(metatypeId);
		}

	}

	/**
	 * The metatypes, subtypes included, that can stand at the other end of a rule: those of the rule that the connection
	 * metatype allows there (design D2 of us-069-capture-entity-in-catalog); {@code metatypes} is {@code null} when the
	 * rule and the connection metatype accept any.
	 */
	public record OtherEnd(Set<UUID> metatypes) {
	}

	/** What can stand at the other end of the rule; empty for an unknown rule. */
	public Optional<OtherEnd> otherEnd(UUID ruleId) {
		Map<UUID, UUID> bases = this.effects.bases();
		return this.store.all().stream().filter((rule) -> rule.id().equals(ruleId)).findFirst().map((rule) -> {
			Set<UUID> allowed = allowed().getOrDefault(rule.connectionMetatypeId(), Map.of())
				.get(rule.outgoing() ? ConnectionConstraintStore.TARGET : ConnectionConstraintStore.SOURCE);
			Set<UUID> types = (rule.otherMetatypeId() != null) ? new HashSet<>(MetamodelEffects.subtree(rule.otherMetatypeId(), bases)) : null;
			if (allowed != null) {
				Set<UUID> ends = new HashSet<>();
				allowed.forEach((type) -> ends.addAll(MetamodelEffects.subtree(type, bases)));
				if (types == null) {
					return new OtherEnd(ends);
				}
				types.retainAll(ends);
			}
			return new OtherEnd(types);
		});
	}

	/** The rules with their subtypes, in the order in which they are shown. */
	public List<Active> active() {
		List<RuleRow> rules = this.store.all();
		if (rules.isEmpty()) {
			return List.of();
		}
		Map<UUID, UUID> bases = this.effects.bases();
		return rules.stream().map((rule) -> active(rule, bases)).toList();
	}

	private static Active active(RuleRow rule, Map<UUID, UUID> bases) {
		return new Active(rule.id(), rule.label(),
				new MandatoryConnectionStore.Search(MetamodelEffects.subtree(rule.metatypeId(), bases),
						MetamodelEffects.subtree(rule.connectionMetatypeId(), bases), rule.outgoing(),
						(rule.otherMetatypeId() != null) ? MetamodelEffects.subtree(rule.otherMetatypeId(), bases) : null));
	}

	/**
	 * Defines a rule; no entity changes.
	 *
	 * @throws NoSuchElementException for an unknown metatype (404)
	 * @throws MetamodelChangeException for a wrong type, a rule that the connection metatype does not allow or one too
	 *     many (422), the same rule in the chain of the base types (409), a stale version (412)
	 */
	@Transactional
	public UUID create(OeaPrincipal principal, UUID metatypeId, Input input, Long expectedVersion) {
		this.effects.lock();
		this.configurations.requireWritable(principal, PackageImporter.INSTANCE_CONFIGURATION);
		this.versions.check(MetamodelVersions.Element.METATYPE, metatypeId, expectedVersion);
		if (BuiltInMetatypes.STRUCTURING_AID.equals(metatypeId) || !inInstance(metatypeId, false)) {
			throw MetamodelChangeException.invalid("metatypeId",
					"Only element metatypes of the instance metamodel have mandatory connections.");
		}
		if (!inInstance(input.connectionMetatypeId(), true)) {
			throw MetamodelChangeException.invalid("connectionMetatypeId",
					"The connection metatype does not exist in the instance metamodel.");
		}
		UUID other = input.otherMetatypeId();
		if (other != null && (BuiltInMetatypes.STRUCTURING_AID.equals(other)
				|| (!inInstance(other, false) && !inInstance(other, true)))) {
			throw MetamodelChangeException.invalid("otherMetatypeId",
					"The metatype does not exist in the instance metamodel.");
		}
		List<RuleRow> rules = this.store.all();
		if (rules.stream().filter((rule) -> rule.metatypeId().equals(metatypeId)).count() >= MAXIMUM_RULES) {
			throw MetamodelChangeException.invalid("metatypeId",
					"A metatype has at most " + MAXIMUM_RULES + " mandatory connections.");
		}
		List<UUID> chain = MetamodelEffects.chain(metatypeId, this.effects.bases());
		if (rules.stream()
			.anyMatch((rule) -> chain.contains(rule.metatypeId())
					&& rule.connectionMetatypeId().equals(input.connectionMetatypeId())
					&& rule.direction().equals(input.direction()) && Objects.equals(rule.otherMetatypeId(), other))) {
			throw MetamodelChangeException.conflict("The connection is mandatory for the metatype already.");
		}
		UUID id = UUID.randomUUID();
		this.store.insert(id, metatypeId, input.connectionMetatypeId(), input.direction(), other, principal.personId());
		RuleRow rule = this.store.find(id, metatypeId).orElseThrow();
		Refusal refusal = refusal(rule, this.effects.bases(), allowed()).orElse(null);
		if (refusal != null) {
			throw MetamodelChangeException.invalid(refusal.otherEnd() ? "otherMetatypeId" : "connectionMetatypeId",
					refusal.message());
		}
		this.versions.increment(MetamodelVersions.Element.METATYPE, metatypeId);
		Map<String, Object> details = details(rule);
		details.put("entitiesIncomplete",
				this.entities.lacking(active(rule, this.effects.bases()).search(), null, List.of()).size());
		this.audit.changed("metamodel.mandatory-connection-created", principal, "metatype", metatypeId, details);
		return id;
	}

	/**
	 * Removes a rule of the metatype itself; no entity changes.
	 *
	 * @throws NoSuchElementException for an unknown rule or one of a base type (404)
	 */
	@Transactional
	public void delete(OeaPrincipal principal, UUID metatypeId, UUID ruleId, Long expectedVersion) {
		this.effects.lock();
		this.configurations.requireWritable(principal, PackageImporter.INSTANCE_CONFIGURATION);
		this.versions.check(MetamodelVersions.Element.METATYPE, metatypeId, expectedVersion);
		RuleRow rule = this.store.find(ruleId, metatypeId)
			.orElseThrow(() -> new NoSuchElementException("no mandatory connection " + ruleId));
		this.store.delete(ruleId);
		this.versions.increment(MetamodelVersions.Element.METATYPE, metatypeId);
		this.audit.changed("metamodel.mandatory-connection-deleted", principal, "metatype", metatypeId, details(rule));
	}

	private static Map<String, Object> details(RuleRow rule) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("ruleId", rule.id().toString());
		details.put("rule", rule.label());
		details.put("connectionMetatypeId", rule.connectionMetatypeId().toString());
		details.put("direction", rule.direction());
		if (rule.otherMetatypeId() != null) {
			details.put("otherMetatypeId", rule.otherMetatypeId().toString());
		}
		return details;
	}

	/** Why the connection metatypes do not allow a rule, e.g. after a change of their ends; empty when they allow every rule. */
	public Optional<String> firstRefusal() {
		List<RuleRow> rules = this.store.all();
		if (rules.isEmpty()) {
			return Optional.empty();
		}
		Map<UUID, UUID> bases = this.effects.bases();
		Map<UUID, Map<String, Set<UUID>>> allowed = allowed();
		return rules.stream()
			.map((rule) -> refusal(rule, bases, allowed))
			.flatMap(Optional::stream)
			.map(Refusal::message)
			.findFirst();
	}

	/** A rule no entity could fulfil; {@code otherEnd} when the type at the other end is not allowed. */
	private record Refusal(String message, boolean otherEnd) {
	}

	private Optional<Refusal> refusal(RuleRow rule, Map<UUID, UUID> bases, Map<UUID, Map<String, Set<UUID>>> allowed) {
		Map<String, Set<UUID>> ends = allowed.getOrDefault(rule.connectionMetatypeId(), Map.of());
		String own = rule.outgoing() ? ConnectionConstraintStore.SOURCE : ConnectionConstraintStore.TARGET;
		String other = rule.outgoing() ? ConnectionConstraintStore.TARGET : ConnectionConstraintStore.SOURCE;
		String what = "The mandatory connection \"" + rule.label() + "\" of \""
				+ this.metatypes.nameAndAbbreviation(rule.metatypeId()).name() + "\" could not be fulfilled: \""
				+ rule.connectionName() + "\" does not allow ";
		if (!allows(ends.get(own), rule.metatypeId(), bases)) {
			return Optional.of(new Refusal(what + "this metatype as " + own + ".", false));
		}
		if (rule.otherMetatypeId() != null && !allows(ends.get(other), rule.otherMetatypeId(), bases)) {
			return Optional.of(new Refusal(what + "\"" + rule.otherName() + "\" as " + other + ".", true));
		}
		return Optional.empty();
	}

	private Map<UUID, Map<String, Set<UUID>>> allowed() {
		Map<UUID, Map<String, Set<UUID>>> allowed = new HashMap<>();
		for (ConnectionConstraintStore.ConstraintRow row : this.constraints.all()) {
			allowed.computeIfAbsent(row.metatypeId(), (key) -> new HashMap<>())
				.computeIfAbsent(row.direction(), (key) -> new HashSet<>())
				.add(row.allowedMetatypeId());
		}
		return allowed;
	}

	/** No list allows every metatype; an allowed metatype allows its subtypes. */
	private static boolean allows(Set<UUID> allowed, UUID metatype, Map<UUID, UUID> bases) {
		return allowed == null || MetamodelEffects.chain(metatype, bases).stream().anyMatch(allowed::contains);
	}

	private boolean inInstance(UUID metatype, boolean connection) {
		return this.metatypes.existsOfKind(metatype, connection, PackageImporter.INSTANCE_CONFIGURATION,
				PackageImporter.INSTANCE_CONFIGURATION);
	}

}
