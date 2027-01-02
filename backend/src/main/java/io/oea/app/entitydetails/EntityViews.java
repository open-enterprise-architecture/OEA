package io.oea.app.entitydetails;

import io.oea.app.entity.ContinuumNotices;
import io.oea.app.entity.ImportedEntities;
import io.oea.app.entity.MandatoryConnections;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.app.metamodel.MandatoryConnectionRules;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.core.entity.EntityStore;
import io.oea.core.entity.EntityViewStore;
import io.oea.core.metamodel.MetatypeStore;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The details of one entity (design D1 of us-066-lineage-view): the head with its values, the
 * counts of its connections per connection metatype and direction and the number of diagrams that
 * show it, the pages of its connections of one metatype and direction and of its diagram usages, and
 * the search of the active element entities by name. A deleted entity is read only by holders of
 * {@code entity:restore} and answers 404 to everyone else; the permission {@code entity:read} is
 * checked from the contract.
 */
@Service
public class EntityViews {

	/** The channel of the override audit of {@link #details}. */
	public static final String CHANNEL = "entity-details";

	/** The channel of the override audit of the details in the web portal. */
	public static final String PORTAL_CHANNEL = "portal-entity-details";

	/** The channel of the override audit of the details in the state of a solution. */
	public static final String SOLUTION_CHANNEL = "solution-entity-details";

	private final EntityViewStore store;

	private final EntityStore entities;

	private final MetatypeStore metatypes;

	private final EntityValueRead valueRead;

	private final PropertyAccess access;

	private final PermissionResolver permissions;

	private final ContinuumNotices notices;

	private final ImportedEntities imported;

	private final EntityFieldAccess fieldAccess;

	private final MandatoryConnections mandatory;

	private final MandatoryConnectionRules mandatoryRules;

	EntityViews(EntityViewStore store, EntityStore entities, MetatypeStore metatypes, EntityValueRead valueRead,
			PropertyAccess access, PermissionResolver permissions, ContinuumNotices notices,
			ImportedEntities imported, EntityFieldAccess fieldAccess, MandatoryConnections mandatory,
			MandatoryConnectionRules mandatoryRules) {
		this.mandatory = mandatory;
		this.mandatoryRules = mandatoryRules;
		this.fieldAccess = fieldAccess;
		this.notices = notices;
		this.imported = imported;
		this.store = store;
		this.entities = entities;
		this.metatypes = metatypes;
		this.valueRead = valueRead;
		this.access = access;
		this.permissions = permissions;
	}

	/** The IDs among {@code ids} of entities and connections that are not deleted, in one query (presence of an object). */
	@org.springframework.transaction.annotation.Transactional(readOnly = true)
	public java.util.Set<Integer> active(java.util.Collection<Integer> ids) {
		return this.store.existingActive(ids);
	}

	/**
	 * Who reads: the work area, where holders of {@code entity:restore} also read a deleted entity, or the web
	 * portal, which shows the current state only and answers 404 for a deleted entity to everyone.
	 */
	public enum Reach {

		WORK_AREA, PORTAL

	}

	/** A metatype with its name and abbreviation. */
	public record Type(UUID id, String name, String abbreviation) {
	}

	/** An end of a connection. */
	public record End(int id, String name, Type metatype) {
	}

	/** The number of connections of a metatype at an entity in one direction. */
	public record ConnectionCount(Type metatype, boolean outgoing, int count) {
	}

	/** The details of an entity. */
	public record Details(int id, String name, String description, Type metatype, boolean connection, int version,
			Instant changedAt, List<EntityValueRead.Value> properties, List<String> missingMandatory, List<UUID> missingConnections, boolean deleted, Instant deletedAt,
			End source, End target, List<ConnectionCount> connectionCounts, int diagramCount,
			io.oea.app.entity.SourcePackage sourcePackage, List<End> prohibitedProducts, int prohibitedProductCount,
			boolean withoutAbbReference, boolean withoutComposition, Deviation trmDeviation, boolean nameWritable,
			List<EntityFieldAccess.Field> fields) {
	}

	/** The TRM categories in which an entity deviates from the standard: the first ones and their number. */
	public record Deviation(List<End> categories, int categoryCount) {
	}

	/** A connection of an entity with its other end; {@code retiring} marks an end that retires in a solution. */
	public record Connection(int id, String name, int version, Type metatype, boolean retiring, int otherId,
			String otherName, Type otherMetatype, boolean otherConnection, boolean otherRetiring) {
	}

	/** One page of connections; {@code nextCursor} is {@code null} on the last page. */
	public record ConnectionPage(List<Connection> items, int page, int pageSize, long totalElements, int totalPages,
			String nextCursor) {
	}

	/** A diagram that shows the entity. */
	public record Usage(UUID diagramId, String name, UUID viewpointId, String viewpointName, String viewpointNotation,
			int count, Instant updatedAt) {
	}

	/** One page of diagram usages. */
	public record UsagePage(List<Usage> items, int page, int pageSize, long totalElements, int totalPages,
			String nextCursor) {
	}

	/** A found entity. */
	public record Found(int id, String name, Type metatype, int childCount, Integer parentEntityId) {
	}

	/** One page of found entities. */
	public record EntityPage(List<Found> items, int page, int pageSize, long totalElements, int totalPages) {
	}

	/**
	 * The details of the entity.
	 *
	 * @throws NoSuchElementException for an unknown entity, and a deleted one without {@code entity:restore} (404)
	 */
	@Transactional(readOnly = true)
	public Details details(OeaPrincipal principal, int id) {
		return details(principal, id, Reach.WORK_AREA);
	}

	/** As {@link #details(OeaPrincipal, int)}; with {@link Reach#PORTAL} a deleted entity answers 404 to everyone. */
	@Transactional(readOnly = true)
	public Details details(OeaPrincipal principal, int id, Reach reach) {
		EntityViewStore.Head head = visible(principal, id, reach);
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		EntityValueRead.Read read = this.valueRead.read(snapshot, id);
		List<String> missing = this.valueRead.missingMandatory(Map.of(id, head.metatypeId()))
			.getOrDefault(id, List.of());
		this.valueRead.audit(principal, (reach == Reach.PORTAL) ? PORTAL_CHANNEL : CHANNEL, "entity", Integer.toString(id), read, id);
		End source = null;
		End target = null;
		if (head.connection()) {
			EntityStore.ConnectionRow row = this.entities.connection(id).orElse(null);
			if (row != null) {
				source = end(row.source());
				target = end(row.target());
			}
		}
		// the notices of the continuum are derived when read (design D1 to D3 of us-108-sbb-governance-protection)
		boolean active = head.deletedAt() == null && !head.connection();
		ContinuumNotices.Prohibited prohibited = active
				? this.notices.prohibited(principal, List.of(id)).getOrDefault(id, ContinuumNotices.Prohibited.NONE)
				: ContinuumNotices.Prohibited.NONE;
		boolean withoutAbb = active && reach == Reach.WORK_AREA && this.notices.withoutAbbReference(List.of(id)).contains(id);
		boolean withoutComposition = active && reach == Reach.WORK_AREA
				&& this.notices.withoutComposition(List.of(id)).contains(id);
		ContinuumNotices.Deviation deviation = active
				? this.notices.trmDeviation(List.of(id)).get(id) : null;
		io.oea.app.entity.SourcePackage origin = this.imported.sourcePackages(List.of(id)).get(id);
		// the web portal marks nothing as changeable (design D2 of us-174-edit-in-properties-panel)
		EntityFieldAccess.Access fieldAccess = this.fieldAccess.of(snapshot, id, head.metatypeId(),
				reach == Reach.WORK_AREA && this.fieldAccess.mayWrite(principal, EntityFieldAccess.Mode.REPOSITORY),
				head.deletedAt() == null, origin != null);
		return new Details(head.id(), head.name(), head.description(), type(head), head.connection(), head.version(),
				head.changedAt(), read.values(), missing, this.mandatory.missing(id), head.deletedAt() != null, head.deletedAt(), source, target, counts(id),
				diagramCount(id, head.connection()), origin,
				prohibited.items().stream()
					.map((use) -> new End(use.targetId(), use.targetName(),
							new Type(use.metatypeId(), use.metatypeName(), nonNull(use.abbreviation()))))
					.toList(),
				prohibited.count(), withoutAbb, withoutComposition,
				(deviation != null) ? new Deviation(deviation.items().stream()
					.map((use) -> new End(use.targetId(), use.targetName(),
							new Type(use.metatypeId(), use.metatypeName(), nonNull(use.abbreviation()))))
					.toList(), deviation.count()) : null,
				fieldAccess.nameWritable(), fieldAccess.fields());
	}

	/** The counts of the active connections of the entity per connection metatype and direction. */
	public List<ConnectionCount> counts(int id) {
		return this.store.counts(id)
			.stream()
			.map((count) -> new ConnectionCount(
					new Type(count.metatypeId(), count.metatypeName(), nonNull(count.metatypeAbbreviation())),
					count.outgoing(), count.count()))
			.toList();
	}

	/** The number of diagrams that are not deleted and show the entity. */
	public int diagramCount(int id, boolean connection) {
		return this.store.diagramCount(id, connection);
	}

	/**
	 * One page of the active connections of the metatype at the entity in the direction.
	 *
	 * @throws NoSuchElementException for an unknown entity, and a deleted one without {@code entity:restore} (404)
	 * @throws EntityViewException naming {@code metatypeId} for an unknown or element metatype (422), and
	 *         {@code cursor} for a cursor of another query (400)
	 */
	@Transactional(readOnly = true)
	public ConnectionPage connections(OeaPrincipal principal, int id, UUID metatypeId, boolean outgoing, int page,
			int pageSize, String cursor) {
		return connections(principal, id, metatypeId, outgoing, page, pageSize, cursor, Reach.WORK_AREA);
	}

	/** As above; with {@link Reach#PORTAL} a deleted entity answers 404 to everyone. */
	@Transactional(readOnly = true)
	public ConnectionPage connections(OeaPrincipal principal, int id, UUID metatypeId, boolean outgoing, int page,
			int pageSize, String cursor, Reach reach) {
		visible(principal, id, reach);
		requireConnectionMetatype(metatypeId);
		String fingerprint = fingerprint("entity-connections", id, metatypeId, outgoing, pageSize, null);
		EntityCursors.Position after = EntityCursors.position(cursor, fingerprint, page);
		long total = this.store.countConnections(id, metatypeId, outgoing);
		List<EntityViewStore.ConnectionRow> rows = this.store.connections(id, metatypeId, outgoing,
				(after != null) ? after.sortName() : null, (after != null) ? Integer.valueOf(after.key()) : null,
				pageSize, (long) page * pageSize);
		String next = null;
		if (!rows.isEmpty() && (long) (page + 1) * pageSize < total) {
			EntityViewStore.ConnectionRow last = rows.get(rows.size() - 1);
			next = EntityCursors.encode(fingerprint, page + 1,
					new EntityCursors.Position(last.sortName(), Integer.toString(last.id())));
		}
		return new ConnectionPage(rows.stream().map(EntityViews::connection).toList(), page, pageSize, total,
				totalPages(total, pageSize), next);
	}

	/** The fingerprint of a connection query, for the solution variant too. */
	public static String fingerprint(String kind, int id, UUID metatypeId, boolean outgoing, int pageSize,
			UUID solutionId) {
		return EntityCursors.fingerprint(List.of(kind, Integer.toString(id), metatypeId.toString(),
				Boolean.toString(outgoing), Integer.toString(pageSize), (solutionId != null) ? solutionId.toString() : ""));
	}

	/** Checks that the metatype is a connection metatype. */
	public void requireConnectionMetatype(UUID metatypeId) {
		if (!this.store.isConnection(metatypeId).orElse(false)) {
			throw EntityViewException.invalid("metatypeId", "NOT_A_CONNECTION_METATYPE",
					"The metatype is unknown or no connection metatype.");
		}
	}

	/**
	 * One page of the diagrams that show the entity.
	 *
	 * @throws NoSuchElementException for an unknown entity, and a deleted one without {@code entity:restore} (404)
	 * @throws EntityViewException naming {@code cursor} for a cursor of another query (400)
	 */
	@Transactional(readOnly = true)
	public UsagePage usages(OeaPrincipal principal, int id, int page, int pageSize, String cursor) {
		EntityViewStore.Head head = visible(principal, id);
		String fingerprint = EntityCursors.fingerprint(List.of("entity-usages", Integer.toString(id), Integer.toString(pageSize)));
		EntityCursors.Position after = EntityCursors.position(cursor, fingerprint, page);
		long total = this.store.diagramCount(id, head.connection());
		List<EntityViewStore.UsageRow> rows = this.store.usages(id, head.connection(),
				(after != null) ? after.sortName() : null, (after != null) ? UUID.fromString(after.key()) : null,
				pageSize, (long) page * pageSize);
		String next = null;
		if (!rows.isEmpty() && (long) (page + 1) * pageSize < total) {
			EntityViewStore.UsageRow last = rows.get(rows.size() - 1);
			next = EntityCursors.encode(fingerprint, page + 1,
					new EntityCursors.Position(last.sortName(), last.diagramId().toString()));
		}
		return new UsagePage(rows.stream()
			.map((row) -> new Usage(row.diagramId(), row.name(), row.viewpointId(), row.viewpointName(),
					row.viewpointNotation(), row.count(), row.updatedAt()))
			.toList(), page, pageSize, total, totalPages(total, pageSize), next);
	}

	/**
	 * What {@link #search} looks for: the text {@code q} in the name, or the whole name with {@code exact}, both ignoring
	 * case and with wildcards literal; of the metatype, or of those that can fulfil the mandatory connection, if given.
	 */
	public record Search(String q, boolean exact, UUID metatypeId, UUID mandatoryConnectionId) {
	}

	/**
	 * One page of the active entities, without connections unless the mandatory connection asks for one, by name ignoring
	 * case, then ID.
	 *
	 * @throws EntityViewException naming {@code metatypeId} for an unknown or connection metatype, or
	 *     {@code mandatoryConnectionId} for an unknown rule or both together (422)
	 */
	@Transactional(readOnly = true)
	public EntityPage search(Search search, int page, int pageSize) {
		UUID metatypeId = search.metatypeId();
		if (metatypeId != null && this.store.isConnection(metatypeId).orElse(true)) {
			throw EntityViewException.invalid("metatypeId", "NOT_AN_ELEMENT_METATYPE",
					"The metatype is unknown or a connection metatype.");
		}
		java.util.Set<UUID> types = (metatypeId != null) ? java.util.Set.of(metatypeId) : null;
		if (search.mandatoryConnectionId() != null) {
			if (metatypeId != null) {
				throw EntityViewException.invalid("mandatoryConnectionId", "NOT_TOGETHER",
						"Name either a metatype or a mandatory connection.");
			}
			types = this.mandatoryRules.otherEnd(search.mandatoryConnectionId())
				.orElseThrow(() -> EntityViewException.invalid("mandatoryConnectionId", "RULE_NOT_FOUND",
						"The mandatory connection does not exist."))
				.metatypes();
		}
		String q = search.q();
		String like = (q == null || q.isBlank()) ? null : search.exact() ? escape(q.strip()) : "%" + escape(q) + "%";
		long total = this.store.countElements(types, like);
		List<Found> items = this.store.elements(types, like, pageSize, (long) page * pageSize)
			.stream()
			.map((found) -> new Found(found.id(), found.name(),
					new Type(found.metatypeId(), found.metatypeName(), nonNull(found.metatypeAbbreviation())),
					found.childCount(), found.parentEntityId()))
			.toList();
		return new EntityPage(items, page, pageSize, total, totalPages(total, pageSize));
	}

	/**
	 * The head of an entity the principal may read.
	 *
	 * @throws NoSuchElementException for an unknown entity, and a deleted one without {@code entity:restore} (404)
	 */
	public EntityViewStore.Head visible(OeaPrincipal principal, int id) {
		return visible(principal, id, Reach.WORK_AREA);
	}

	/** As {@link #visible(OeaPrincipal, int)}; the portal reads no deleted entity, whatever the permissions. */
	public EntityViewStore.Head visible(OeaPrincipal principal, int id, Reach reach) {
		EntityViewStore.Head head = this.store.head(id).orElseThrow(() -> new NoSuchElementException("entity " + id));
		if (head.deletedAt() != null && (reach == Reach.PORTAL
				|| !this.permissions.permissions(principal).contains("entity:restore"))) {
			throw new NoSuchElementException("entity " + id);
		}
		return head;
	}

	private Type type(EntityViewStore.Head head) {
		return new Type(head.metatypeId(), head.metatypeName(), nonNull(head.metatypeAbbreviation()));
	}

	private End end(EntityStore.Endpoint endpoint) {
		MetatypeStore.NameRow name = this.metatypes.nameAndAbbreviation(endpoint.metatypeId());
		return new End(endpoint.id(), endpoint.name(),
				new Type(endpoint.metatypeId(), name.name(), nonNull(name.abbreviation())));
	}

	private static Connection connection(EntityViewStore.ConnectionRow row) {
		return new Connection(row.id(), row.name(), row.version(),
				new Type(row.metatypeId(), row.metatypeName(), nonNull(row.metatypeAbbreviation())), row.retiring(),
				row.otherId(), row.otherName(),
				new Type(row.otherMetatypeId(), row.otherMetatypeName(), nonNull(row.otherMetatypeAbbreviation())),
				row.otherConnection(), row.otherRetiring());
	}

	private static String nonNull(String text) {
		return (text != null) ? text : "";
	}

	/** The number of pages of {@code total} entries. */
	public static int totalPages(long total, int pageSize) {
		return Math.toIntExact((total + pageSize - 1) / pageSize);
	}

	/** The pattern with {@code \}, {@code %} and {@code _} escaped, so that they match literally. */
	public static String escape(String search) {
		return search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

}
