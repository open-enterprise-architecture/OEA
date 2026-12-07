package io.oea.app.catalog;

import io.oea.app.catalog.Catalogs.Catalog;
import io.oea.app.catalog.Catalogs.Column;
import io.oea.app.catalog.Catalogs.Join;
import io.oea.app.catalog.Catalogs.JoinInput;
import io.oea.app.metamodel.PackageImporter;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.Sessions;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.catalog.CatalogStore;
import io.oea.core.catalog.CatalogStore.StoredCatalog;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Configuring the joins of a catalog (US-048, design D1, D2 of us-048-catalog-joins). */
@Service
public class CatalogJoins {

	private final CatalogStore store;

	private final AuditWriter audit;

	private final CatalogSupport support;

	private final Clock clock;

	CatalogJoins(CatalogStore store, AuditWriter audit, CatalogSupport support, Clock clock) {
		this.store = store;
		this.audit = audit;
		this.support = support;
		this.clock = clock;
	}

	/**
	 * Adds a join (design D2 of us-048-catalog-joins); permissions as for {@link CatalogColumnSettings#updateColumns}.
	 */
	@Transactional
	public Catalog addJoin(OeaPrincipal principal, UUID id, Long expectedVersion, JoinInput input) {
		long personId = CatalogSupport.person(principal);
		StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		ArrayNode joins = CatalogSupport.array(stored.joinsJson());
		Join checked = validate(stored, input, UUID.randomUUID());
		if (joins.size() >= Catalogs.MAX_JOINS) {
			throw InvalidCatalogException.invalid("joinDefinitions", "A catalog has at most 10 joins.");
		}
		joins.add(joinJson(checked));
		this.store.updateJoins(id, joins.toString(), CatalogSupport.array(stored.savedViewsJson()).toString(),
				CatalogSupport.array(stored.savedFiltersJson()).toString(), personId, this.clock.instant());
		auditJoin(principal, "catalog.join-added", id, checked);
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

	/** Replaces the definition of a join and keeps its ID; 404 for an unknown join. */
	@Transactional
	public Catalog updateJoin(OeaPrincipal principal, UUID id, UUID joinId, Long expectedVersion, JoinInput input) {
		long personId = CatalogSupport.person(principal);
		StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		ArrayNode joins = CatalogSupport.array(stored.joinsJson());
		int index = indexOfJoin(joins, joinId);
		Join checked = validate(stored, input, joinId);
		joins.set(index, joinJson(checked));
		this.store.updateJoins(id, joins.toString(), CatalogSupport.array(stored.savedViewsJson()).toString(),
				CatalogSupport.array(stored.savedFiltersJson()).toString(), personId, this.clock.instant());
		auditJoin(principal, "catalog.join-changed", id, checked);
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

	/**
	 * Removes a join; from the saved views the join mode overrides (US-048 AC6), filters and sort
	 * that refer to it (design D3 of us-053-saved-views); the saved-filter expressions on its
	 * columns, with the saved filters left without expressions (BR-04, design D4 of
	 * us-051-catalog-filters). 404 for an unknown join.
	 */
	@Transactional
	public Catalog removeJoin(OeaPrincipal principal, UUID id, UUID joinId, Long expectedVersion) {
		long personId = CatalogSupport.person(principal);
		StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		ArrayNode joins = CatalogSupport.array(stored.joinsJson());
		int index = indexOfJoin(joins, joinId);
		String name = joins.get(index).path("name").asString("");
		joins.remove(index);
		ArrayNode views = CatalogSupport.array(stored.savedViewsJson());
		String prefix = joinId + ".";
		for (JsonNode view : views) {
			if (view.get("joinModeOverrides") instanceof ArrayNode overrides) {
				for (int i = overrides.size() - 1; i >= 0; i--) {
					if (joinId.toString().equals(overrides.get(i).path("joinDefinitionId").asString(null))) {
						overrides.remove(i);
					}
				}
			}
			if (view.get("filters") instanceof ArrayNode viewFilters) {
				for (int i = viewFilters.size() - 1; i >= 0; i--) {
					if (viewFilters.get(i).path("attributePath").asString("").startsWith(prefix)) {
						viewFilters.remove(i);
					}
				}
			}
			if (view.path("sort").path("column").asString("").startsWith(prefix)) {
				((ObjectNode) view).putNull("sort");
			}
		}
		ArrayNode filters = CatalogSupport.array(stored.savedFiltersJson());
		for (int f = filters.size() - 1; f >= 0; f--) {
			if (filters.get(f).get("expressions") instanceof ArrayNode expressions) {
				for (int i = expressions.size() - 1; i >= 0; i--) {
					if (expressions.get(i).path("attributePath").asString("").startsWith(prefix)) {
						expressions.remove(i);
					}
				}
				if (expressions.isEmpty()) {
					filters.remove(f);
				}
			}
		}
		this.store.updateJoins(id, joins.toString(), views.toString(), filters.toString(), personId,
				this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("joinId", joinId.toString());
		details.put("name", name);
		this.audit.append(new AuditEvent("catalog.join-removed", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "catalog", id.toString(),
				details));
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

	/** Checks a join in the order of design D2 of us-048-catalog-joins. */
	private Join validate(StoredCatalog stored, JoinInput input, UUID id) {
		String name = (input.name() != null) ? input.name().strip() : "";
		if (name.isEmpty() || name.length() > Catalogs.JOIN_NAME_MAX_LENGTH) {
			throw InvalidCatalogException.invalid("name", "The name must have 1 to 100 characters.");
		}
		if (input.connectionMetatypeId() == null || !this.store
			.isConnection(input.connectionMetatypeId(), PackageImporter.INSTANCE_CONFIGURATION)
			.orElse(false)) {
			throw InvalidCatalogException.invalid("connectionMetatypeId", "The entity type is not a connection type.");
		}
		String direction = input.direction();
		if (!"outbound".equals(direction) && !"inbound".equals(direction) && !"both".equals(direction)) {
			throw InvalidCatalogException.invalid("joinDirection", "The direction is outbound, inbound or both.");
		}
		if (input.targetMetatypeId() == null
				|| !this.store.metatypeExists(input.targetMetatypeId(), PackageImporter.INSTANCE_CONFIGURATION)
				|| !this.support.reachable(stored.primaryMetatypeId(), input.connectionMetatypeId(), direction,
						input.targetMetatypeId())) {
			throw InvalidCatalogException.invalid("targetMetatypeId",
					"The entity type is not reachable through the connection type in this direction.");
		}
		List<Column> columns = (input.targetColumns() != null) ? input.targetColumns() : List.of();
		if (columns.isEmpty()) {
			throw InvalidCatalogException.invalid("targetColumns", "A join shows at least one column.");
		}
		List<Column> checked = this.support.validateColumns(input.targetMetatypeId(), columns, "targetColumns", Catalogs.MAX_TARGET_COLUMNS, false,
				false);
		String mode = input.defaultJoinMode();
		if (mode != null && !"rows".equals(mode) && !"aggregate".equals(mode)) {
			throw InvalidCatalogException.invalid("defaultJoinMode", "The join mode is rows or aggregate.");
		}
		return new Join(id, name, input.connectionMetatypeId(), direction, input.targetMetatypeId(), checked, mode,
				true);
	}

	private void auditJoin(OeaPrincipal principal, String action, UUID catalogId, Join join) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("joinId", join.id().toString());
		details.put("name", join.name());
		details.put("connectionMetatypeId", join.connectionMetatypeId().toString());
		details.put("joinDirection", join.direction());
		details.put("targetMetatypeId", join.targetMetatypeId().toString());
		this.audit.append(new AuditEvent(action, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "catalog",
				catalogId.toString(), details));
	}

	private static int indexOfJoin(ArrayNode joins, UUID joinId) {
		for (int i = 0; i < joins.size(); i++) {
			if (joinId.toString().equals(joins.get(i).path("id").asString(null))) {
				return i;
			}
		}
		throw new NoSuchElementException("join " + joinId);
	}

	private static ObjectNode joinJson(Join join) {
		ObjectNode node = JsonMapper.shared().createObjectNode();
		node.put("id", join.id().toString());
		node.put("name", join.name());
		node.put("connectionMetatypeId", join.connectionMetatypeId().toString());
		node.put("joinDirection", join.direction());
		node.put("targetMetatypeId", join.targetMetatypeId().toString());
		node.set("targetColumns", CatalogSupport.columnsJson(join.targetColumns()));
		node.put("defaultJoinMode", join.defaultJoinMode());
		return node;
	}

}
