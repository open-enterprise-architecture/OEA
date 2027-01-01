package io.oea.app.catalog;

import io.oea.app.metamodel.PackageImporter;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.PermissionResolver;
import io.oea.app.security.Sessions;
import io.oea.app.shared.StaleVersionException;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.catalog.CatalogStore;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creating and reading catalogs (US-046, REQ-043; design D3–D6 of us-046-create-catalog). A
 * catalog with scope {@code instance} needs {@code catalog:manage}; a personal catalog is visible
 * only to its creator and answered as not existing for everybody else.
 */
@Service
public class Catalogs {

	/** Permission to see deleted rows, the contract condition of {@code includeDeleted} of the query (ADR-019). */
	public static final String RESTORE_PERMISSION = "entity:restore";

	/** Permission for shared catalogs, the contract condition of {@code createCatalog}. */
	public static final String MANAGE_PERMISSION = "catalog:manage";

	static final int NAME_MAX_LENGTH = 255;

	static final int DESCRIPTION_MAX_LENGTH = 1000;

	static final int LABEL_MAX_LENGTH = 100;

	static final int MAX_COLUMNS = 100;

	static final int MAX_JOINS = 10;

	static final int MAX_TARGET_COLUMNS = 20;

	static final int JOIN_NAME_MAX_LENGTH = 100;

	static final int MAX_SAVED_FILTERS = 50;

	static final int FILTER_NAME_MAX_LENGTH = 100;

	static final int MAX_SAVED_VIEWS = 20;

	static final int MAX_VIEW_COLUMNS = 100;

	private final CatalogStore store;

	private final PermissionResolver permissions;

	private final AuditWriter audit;

	private final CatalogSupport support;

	private final CatalogDashboards dashboards;

	private final Clock clock;

	Catalogs(CatalogStore store, PermissionResolver permissions, AuditWriter audit, CatalogSupport support,
			CatalogDashboards dashboards, Clock clock) {
		this.dashboards = dashboards;
		this.store = store;
		this.permissions = permissions;
		this.audit = audit;
		this.support = support;
		this.clock = clock;
	}

	/** Visibility of a catalog. */
	public enum Scope {

		INSTANCE, PERSONAL;

		String dbValue() {
			return name().toLowerCase(Locale.ROOT);
		}

	}

	/** Join mode of a catalog. */
	public enum JoinMode {

		AGGREGATE, ROWS;

		String dbValue() {
			return name().toLowerCase(Locale.ROOT);
		}

	}

	/**
	 * A catalog with the current name of its primary metatype, its creator, its columns, joins and
	 * saved filters.
	 */
	public record Catalog(UUID id, String name, String description, UUID primaryMetatypeId, String primaryMetatypeName,
			String defaultJoinMode, String scope, long createdById, String createdByName, Instant createdAt,
			Instant lastModifiedAt, List<Column> columns, List<Join> joins, List<SavedFilter> savedFilters,
			List<SavedView> savedViews, int version) {
	}

	/**
	 * A saved view (US-053, design D2 of us-053-saved-views), a snapshot of the view state:
	 * {@code columnOrder} holds column keys of the primary columns, {@code filterMode} is
	 * {@code and} or {@code or}, {@code sort} may be {@code null}; {@code available} is false if
	 * the view names a column, a join or a sort column the catalog no longer has.
	 */
	public record SavedView(UUID id, String name, String description, List<String> columnOrder,
			List<FilterExpression> filters, String filterMode, List<JoinModeOverride> joinModeOverrides, ViewSort sort,
			boolean isDefault, boolean available) {
	}

	/** Input of a saved view, as {@link SavedView} without ID and availability. */
	public record SavedViewInput(String name, String description, List<String> columnOrder,
			List<FilterExpression> filters, String filterMode, List<JoinModeOverride> joinModeOverrides, ViewSort sort,
			boolean isDefault) {
	}

	/** The mode of a join in a view: {@code rows} or {@code aggregate}. */
	public record JoinModeOverride(UUID joinDefinitionId, String joinMode) {
	}

	/** The sort of a view: a column key and {@code asc} or {@code desc}. */
	public record ViewSort(String column, String direction) {
	}

	/**
	 * A saved filter (US-052, design D4 of us-051-catalog-filters): {@code logicalOperator} is
	 * {@code and} or {@code or}; {@code available} is false if an expression names a column the
	 * query no longer returns.
	 */
	public record SavedFilter(UUID id, String name, String description, String logicalOperator,
			List<FilterExpression> expressions, boolean available) {
	}

	/**
	 * An expression of a saved filter: a column key of the query result, an operator key such as
	 * {@code startsWith} and the value, a {@link String}, a list of strings for {@code in} and
	 * {@code notIn}, or {@code null} for {@code isNull} and {@code isNotNull}.
	 */
	public record FilterExpression(String attributePath, String operator, Object value) {
	}

	/** Input of a saved filter, as {@link SavedFilter} without ID and availability. */
	public record SavedFilterInput(String name, String description, String logicalOperator,
			List<FilterExpression> expressions) {
	}

	/**
	 * A join (US-048, design D1 of us-048-catalog-joins): {@code direction} is {@code outbound},
	 * {@code inbound} or {@code both}; {@code defaultJoinMode} is {@code rows}, {@code aggregate} or
	 * {@code null} for the catalog's; {@code available} is false if the catalog can no longer show it.
	 */
	public record Join(UUID id, String name, UUID connectionMetatypeId, String direction, UUID targetMetatypeId,
			List<Column> targetColumns, String defaultJoinMode, boolean available) {
	}

	/** Input of a join, as {@link Join} without ID and availability. */
	public record JoinInput(String name, UUID connectionMetatypeId, String direction, UUID targetMetatypeId,
			List<Column> targetColumns, String defaultJoinMode) {
	}

	/**
	 * A configured column (US-047, design D1 of us-047-configure-columns): exactly one of
	 * {@code field} and {@code propertyDefId}; {@code defaultSortDirection} is {@code asc},
	 * {@code desc} or {@code null}; {@code available} is false for a property the catalog can no
	 * longer show; {@code endpoint} is {@code null} for the primary entity, else the side of the
	 * connection whose attribute the column shows (US-080, design D2 of us-080-connection-catalogs).
	 */
	public record Column(SystemField field, UUID propertyDefId, String displayLabel, boolean visible, boolean sortable,
			String defaultSortDirection, boolean available, Endpoint endpoint) {

		public Column(SystemField field, UUID propertyDefId, String displayLabel, boolean visible, boolean sortable,
				String defaultSortDirection, boolean available) {
			this(field, propertyDefId, displayLabel, visible, sortable, defaultSortDirection, available, null);
		}

	}

	/** The side of a connection whose attribute a column shows, with its key and label (US-080). */
	public enum Endpoint {

		SOURCE("source", "Source"), TARGET("target", "Target");

		private final String key;

		private final String label;

		Endpoint(String key, String label) {
			this.key = key;
			this.label = label;
		}

		public String key() {
			return this.key;
		}

		public String label() {
			return this.label;
		}

		public static Endpoint ofKey(String key) {
			for (Endpoint endpoint : values()) {
				if (endpoint.key.equals(key)) {
					return endpoint;
				}
			}
			return null;
		}

	}

	/** The system fields of a column with their keys in the contract and the query. */
	public enum SystemField {

		NAME("name", "Name"), DESCRIPTION("description", "Description"), EXTERNAL_ID("externalId", "External ID"),
		CREATED_AT("createdAt", "Created"), UPDATED_AT("updatedAt", "Updated"),
		ENTITY_VERSION("entityVersion", "Version");

		private final String key;

		private final String label;

		SystemField(String key, String label) {
			this.key = key;
			this.label = label;
		}

		public String key() {
			return this.key;
		}

		public String label() {
			return this.label;
		}

		public static SystemField ofKey(String key) {
			for (SystemField field : values()) {
				if (field.key.equals(key)) {
					return field;
				}
			}
			return null;
		}

	}

	/**
	 * Checks the permission of a query with {@code includeDeleted}: it needs {@code entity:restore}.
	 *
	 * @throws PermissionDeniedException without it (403)
	 */
	public void requireRestore(OeaPrincipal principal) {
		if (!this.permissions.permissions(principal).contains(RESTORE_PERMISSION)) {
			throw new PermissionDeniedException();
		}
	}

	/** Input of a new catalog; a {@code null} join mode means {@code aggregate}. */
	public record NewCatalog(String name, String description, UUID primaryMetatypeId, Scope scope,
			JoinMode defaultJoinMode) {
	}

	/**
	 * Creates the catalog and audits it. Order: scope permission, fields, primary metatype, name
	 * (by the unique index, so concurrent creations cannot both succeed).
	 */
	@Transactional
	public Catalog create(OeaPrincipal principal, NewCatalog input) {
		long personId = CatalogSupport.person(principal);
		if (input.scope() == Scope.INSTANCE && !this.permissions.permissions(principal).contains(MANAGE_PERMISSION)) {
			throw new PermissionDeniedException();
		}
		String name = (input.name() != null) ? input.name().strip() : "";
		if (name.isEmpty() || name.length() > NAME_MAX_LENGTH) {
			throw InvalidCatalogException.invalid("name", "The name must have 1 to 255 characters.");
		}
		String description = (input.description() != null) ? input.description() : "";
		if (description.length() > DESCRIPTION_MAX_LENGTH) {
			throw InvalidCatalogException.invalid("description", "The description must have at most 1000 characters.");
		}
		if (input.primaryMetatypeId() == null
				|| !this.store.metatypeExists(input.primaryMetatypeId(), PackageImporter.INSTANCE_CONFIGURATION)) {
			throw InvalidCatalogException.invalid("primaryMetatypeId",
					"The primary entity type is not defined in the metamodel.");
		}
		JoinMode joinMode = (input.defaultJoinMode() != null) ? input.defaultJoinMode() : JoinMode.AGGREGATE;
		UUID id;
		try {
			id = this.store.create(new CatalogStore.NewCatalog(name, description, input.primaryMetatypeId(),
					joinMode.dbValue(), input.scope().dbValue()), personId, this.clock.instant());
		}
		catch (DuplicateKeyException ex) {
			if (ex.getMessage() != null && ex.getMessage().contains(CatalogStore.NAME_INDEX)) {
				throw InvalidCatalogException.nameTaken();
			}
			throw ex;
		}
		this.audit.append(new AuditEvent("catalog.created", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "catalog", id.toString(),
				Map.of("name", name, "primaryMetatypeId", input.primaryMetatypeId().toString(), "scope",
						input.scope().dbValue())));
		return this.support.catalog(this.store.findVisible(id, personId).orElseThrow());
	}

	/**
	 * Replaces name, description and scope (US-174, design D3 of us-174-edit-in-properties-panel; US-184, design D4 of
	 * us-184-delete-catalog: only personal to shared, with {@code catalog:manage}). Permissions, locking and
	 * the version check are those of the configuration ({@link CatalogSupport#writable}); then the fields and the
	 * name as at creation, the name compared with the other catalogs only. A write without a difference keeps the
	 * version and writes no event.
	 */
	@Transactional
	public Catalog update(OeaPrincipal principal, UUID id, Long expectedVersion, String newName,
			String newDescription, Scope newScope) {
		long personId = CatalogSupport.person(principal);
		CatalogStore.StoredCatalog stored = this.support.writable(principal, id, expectedVersion);
		boolean scopeChanged = !newScope.dbValue().equals(stored.scope());
		if (scopeChanged && newScope == Scope.INSTANCE
				&& !this.permissions.permissions(principal).contains(MANAGE_PERMISSION)) {
			throw new PermissionDeniedException();
		}
		String name = (newName != null) ? newName.strip() : "";
		if (name.isEmpty() || name.length() > NAME_MAX_LENGTH) {
			throw InvalidCatalogException.invalid("name", "The name must have 1 to 255 characters.");
		}
		String description = (newDescription != null) ? newDescription : "";
		if (description.length() > DESCRIPTION_MAX_LENGTH) {
			throw InvalidCatalogException.invalid("description", "The description must have at most 1000 characters.");
		}
		if (scopeChanged && newScope == Scope.PERSONAL) {
			throw InvalidCatalogException.invalid("scope", "A shared catalog cannot become personal.");
		}
		boolean nameChanged = !name.equals(stored.name());
		boolean descriptionChanged = !description.equals(stored.description());
		if (nameChanged || descriptionChanged || scopeChanged) {
			try {
				this.store.update(id, name, description, newScope.dbValue(), personId, this.clock.instant());
			}
			catch (DuplicateKeyException ex) {
				if (ex.getMessage() != null && ex.getMessage().contains(CatalogStore.NAME_INDEX)) {
					throw InvalidCatalogException.nameTaken();
				}
				throw ex;
			}
			Map<String, Object> details = new java.util.LinkedHashMap<>();
			List<String> changed = new java.util.ArrayList<>();
			if (nameChanged) {
				changed.add("name");
				details.put("oldName", stored.name());
				details.put("name", name);
			}
			if (descriptionChanged) {
				changed.add("description");
			}
			if (scopeChanged) {
				changed.add("scope");
				details.put("scope", newScope.dbValue());
			}
			details.put("changed", changed);
			this.audit.append(new AuditEvent("catalog.updated", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
					AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "catalog",
					id.toString(), details));
		}
		return this.support.catalog(this.store.find(id).orElseThrow());
	}

	/**
	 * Deletes the catalog for good (US-184, REQ-239; design D1 to D3 of us-184-delete-catalog). While a dashboard shows
	 * it, the deletion is rejected, unless {@code withDashboards} names every one of them and the caller may delete
	 * them: then they are deleted together. The dashboards are locked before the catalog, in the order in which a
	 * change of a widget locks them.
	 * @throws NoSuchElementException for an unknown catalog and the personal one of another person (404)
	 * @throws PermissionDeniedException for a shared catalog without {@code catalog:manage}, and for a named dashboard
	 * the caller sees but may not delete (403)
	 * @throws CatalogInUseException if a dashboard that shows the catalog is not named or not visible (409)
	 */
	@Transactional
	public void delete(OeaPrincipal principal, UUID id, long expectedVersion, Set<UUID> withDashboards) {
		deletable(principal, this.store.find(id));
		Set<UUID> locked = new HashSet<>();
		for (CatalogDashboards.ShownBy dashboard : this.dashboards.of(principal, id).dashboards()) {
			if (withDashboards.contains(dashboard.id())) {
				locked.add(dashboard.id());
			}
		}
		this.dashboards.lock(locked);
		CatalogStore.StoredCatalog stored = deletable(principal, this.store.findForUpdate(id));
		if (stored.version() != expectedVersion) {
			throw new StaleVersionException("catalog", stored.version());
		}
		CatalogDashboards.Use use = this.dashboards.of(principal, id);
		if (use.dashboards().stream().anyMatch((shown) -> locked.contains(shown.id()) && !shown.canDelete())) {
			throw new PermissionDeniedException();
		}
		Set<UUID> showing = new HashSet<>();
		use.dashboards().forEach((shown) -> showing.add(shown.id()));
		if (use.otherPersonal() > 0 || !locked.containsAll(showing)) {
			throw new CatalogInUseException(use);
		}
		// a dashboard whose widget was removed meanwhile no longer shows the catalog and stays
		this.dashboards.delete(principal, showing);
		this.store.delete(id);
		this.audit.append(new AuditEvent("catalog.deleted", AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.API, Sessions.actor(principal), "catalog", id.toString(),
				Map.of("name", stored.name(), "scope", stored.scope(), "dashboards", showing.size())));
	}

	/** The catalog if the caller sees it (404) and may delete it: a personal one is one's own (403). */
	private CatalogStore.StoredCatalog deletable(OeaPrincipal principal, Optional<CatalogStore.StoredCatalog> found) {
		long personId = CatalogSupport.person(principal);
		CatalogStore.StoredCatalog stored = found
			.filter((catalog) -> new Access(catalog.scope(), catalog.createdById()).readable(personId, false))
			.orElseThrow(() -> new NoSuchElementException("catalog"));
		if ("instance".equals(stored.scope()) && !this.permissions.permissions(principal).contains(MANAGE_PERMISSION)) {
			throw new PermissionDeniedException();
		}
		return stored;
	}

	/** Instance catalogs and the caller's personal catalogs, ordered by name. */
	@Transactional(readOnly = true)
	public List<Catalog> list(OeaPrincipal principal) {
		return this.store.visibleTo(CatalogSupport.person(principal)).stream().map(this.support::catalog).toList();
	}

	/** The catalogs with scope {@code instance}, ordered by name (portal, s9-portal-catalogs D1). */
	@Transactional(readOnly = true)
	public List<Catalog> listShared() {
		return this.store.shared().stream().map(this.support::catalog).toList();
	}

	/** As {@link #get}; the catalog is not deleted before the transaction of the caller ends. */
	@Transactional
	public Catalog getAndKeep(OeaPrincipal principal, UUID id) {
		this.store.keep(id);
		return get(principal, id);
	}

	/** The catalog; not existing and another person's personal catalog are answered alike. */
	@Transactional(readOnly = true)
	public Catalog get(OeaPrincipal principal, UUID id) {
		long person = CatalogSupport.person(principal);
		return this.store.find(id)
			.filter((stored) -> new Access(stored.scope(), stored.createdById()).readable(person, false))
			.map(this.support::catalog)
			.orElseThrow(() -> new NoSuchElementException("catalog " + id));
	}

	/**
	 * Scope and owner of a catalog, and the rule that says who reads it: an instance catalog everybody, a personal
	 * one its creator, and not in the web portal, which shows instance catalogs only. The read {@link #get} and the
	 * presence of a catalog use this rule.
	 */
	public record Access(String scope, long ownerId) {

		/** Whether the person reads the catalog; {@code portal} is the web portal, {@code person} {@code null} for a non-person. */
		public boolean readable(Long person, boolean portal) {
			// catalogs belong to persons; other principals get no access (ADR-032)
			return person != null && ("instance".equals(this.scope) || !portal && this.ownerId == person);
		}

	}

	/** The scope and owner of the catalogs with these IDs that exist, in one query, for {@link Access#readable}. */
	@Transactional(readOnly = true)
	public Map<UUID, Access> access(java.util.Collection<UUID> ids) {
		Map<UUID, Access> found = new java.util.HashMap<>();
		this.store.findAll(ids).forEach((stored) -> found.put(stored.id(), new Access(stored.scope(), stored.createdById())));
		return found;
	}

}