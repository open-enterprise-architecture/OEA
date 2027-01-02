package io.oea.app.entity;

import io.oea.app.security.OeaPrincipal;
import io.oea.app.shared.StaleVersionException;
import io.oea.audit.AuditEvent;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.MetatypeRuleStore;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Changing the sent fields of one entity or connection by its ID (design D1 of us-174-edit-in-properties-panel): the
 * write path of a diagram save with one update, so that the checks, the version, the history and the audit are those of
 * every other write. The order of the answers is the one of {@link EntityBatch#updateInTransaction}: 403 for a
 * property the caller may not write, 404 for an unknown or deleted entity, 422 {@code IMPORTED_READ_ONLY}, 412, 409,
 * 422 for the values.
 */
@Service
public class EntityPatches {

	private static final String PREFIX = "entityUpdates[0].";

	private final EntityBatch batch;

	private final EntityStore store;

	private final MetatypeRuleStore ruleStore;

	private final Clock clock;

	EntityPatches(EntityBatch batch, EntityStore store, MetatypeRuleStore ruleStore, Clock clock) {
		this.batch = batch;
		this.store = store;
		this.ruleStore = ruleStore;
		this.clock = clock;
	}

	/** The fields to change; a {@code null} field stays, an empty property value removes the value. */
	public record Patch(String name, String description, List<EntityInput.PropertyInput> properties) {

		public Patch {
			properties = (properties != null) ? List.copyOf(properties) : List.of();
		}

	}

	/** The version after the write, whether anything changed, and the warnings of the values. */
	public record Result(int id, int version, boolean changed, List<Issue> warnings) {
	}

	/**
	 * Changes the entity.
	 *
	 * @param expectedVersion the version named by {@code If-Match}; {@link io.oea.api.IfMatch#NO_VERSION} matches none
	 * @throws io.oea.app.security.PermissionDeniedException for a property the caller may not write (403)
	 * @throws NoSuchElementException for an unknown or deleted entity (404)
	 * @throws StaleVersionException when the entity is at another version (412)
	 * @throws EntityBlockedException for an open issue of a solution (409)
	 * @throws AtomicBatchFailedException for an imported entity or invalid values (422)
	 */
	@Transactional
	public Result patch(OeaPrincipal principal, int entityId, Patch patch, long expectedVersion,
			AuditEvent.Agent agent) {
		EntityBatch.Result result;
		try {
			result = this.batch.updateInTransaction(principal, List.of(new EntityBatch.EntityUpdate(entityId,
					(int) expectedVersion, patch.name(), patch.description(), patch.properties())), agent);
			this.batch.requireMandatoryConnections(java.util.Map.of(entityId, "connections"));
		}
		catch (EntityVersionConflictException ex) {
			throw new StaleVersionException("entity", ex.getConflicts().get(0).currentVersion());
		}
		catch (AtomicBatchFailedException ex) {
			throw rewritten(ex, patch);
		}
		EntityBatch.ItemResult item = result.items().get(0);
		int version = this.store.find(entityId).orElseThrow().version();
		return new Result(entityId, version, item.status() == EntityBatch.ItemStatus.UPDATED, item.warnings());
	}

	/**
	 * The issues without the prefix of the update, so that the client finds the field; an entity that does not exist
	 * is a 404; a mandatory value that the request cleared names the index of that value.
	 */
	private AtomicBatchFailedException rewritten(AtomicBatchFailedException ex, Patch patch) {
		if (ex.getErrors().stream().anyMatch((issue) -> "ENTITY_NOT_FOUND".equals(issue.code()))) {
			throw new NoSuchElementException("entity");
		}
		MetatypeRules rules = null;
		List<Issue> issues = new ArrayList<>();
		for (Issue issue : ex.getErrors()) {
			String field = issue.field().startsWith(PREFIX) ? issue.field().substring(PREFIX.length()) : issue.field();
			if ("MANDATORY_MISSING".equals(issue.code()) && "properties".equals(field)) {
				if (rules == null) {
					rules = MetatypeRules.load(this.ruleStore, LocalDate.now(this.clock));
				}
				field = clearedIndex(rules, patch, issue.message(), field);
			}
			issues.add(new Issue(field, issue.code(), issue.message()));
		}
		return new AtomicBatchFailedException(issues);
	}

	private static String clearedIndex(MetatypeRules rules, Patch patch, String message, String fallback) {
		for (int i = 0; i < patch.properties().size(); i++) {
			EntityInput.PropertyInput property = patch.properties().get(i);
			MetatypeRules.Definition definition = rules.definition(property.propertyDefId());
			if ((property.value() == null || property.value().isEmpty()) && definition != null
					&& message.equals(EntityValidator.mandatoryMessage(definition.name()))) {
				return "properties[" + i + "]";
			}
		}
		return fallback;
	}

}
