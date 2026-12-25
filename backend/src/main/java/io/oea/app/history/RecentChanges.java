package io.oea.app.history;

import io.oea.app.access.LanguagePreferences;
import io.oea.app.catalog.CatalogCursors;
import io.oea.app.metamodel.HistoryVisibility;
import io.oea.app.metamodel.MetamodelLabels;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.core.catalog.CatalogQueryStore.KeyType;
import io.oea.core.entity.EntityHistoryStore;
import io.oea.core.entity.EntityHistoryStore.ChangedField;
import io.oea.core.entity.EntityHistoryStore.RecentHeader;
import io.oea.core.entity.EntityHistoryStore.RecentPosition;
import io.oea.core.entity.EntityHistoryStore.VersionKey;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The latest versions of all entities for the message log (US-172, REQ-224; design D4 of us-172-message-log): newest
 * first in the total order (time, source, ID), the deletions and restores of deleted entities as rows of their own,
 * with the changed fields by the rule of {@link EntityHistory} (a field the reader may not read is restricted, a hidden
 * one is left out, the version stays) and without values. Paging by cursor, no total number.
 */
@Service
public class RecentChanges {

	private static final List<KeyType> KEY_TYPES = List.of(KeyType.TIMESTAMP, KeyType.INTEGER, KeyType.BIGINT);

	private final EntityHistoryStore store;

	private final PropertyAccess access;

	private final PermissionResolver permissions;

	private final HistoryVisibility visibility;

	private final MetamodelLabels labels;

	private final LanguagePreferences languages;

	private final CatalogCursors cursors;

	public RecentChanges(EntityHistoryStore store, PropertyAccess access, PermissionResolver permissions,
			HistoryVisibility visibility, MetamodelLabels labels, LanguagePreferences languages, CatalogCursors cursors) {
		this.store = store;
		this.access = access;
		this.permissions = permissions;
		this.visibility = visibility;
		this.labels = labels;
		this.languages = languages;
		this.cursors = cursors;
	}

	/** A version of an entity with the entity as it is now. */
	public record Item(Kind kind, int entityId, String entityName, UUID metatypeId, String metatypeName, boolean deleted,
			Integer version, Instant changedAt, EntityHistory.Actor changedBy, Integer restoredFromVersion,
			int cascadedCount, List<EntityHistory.Change> changes) {
	}

	/** What the row says; a deletion and a restore write no version. */
	public enum Kind {

		CREATED, UPDATED, RESTORED_VERSION, DELETED, UNDELETED

	}

	/** One page; {@code nextCursor} is {@code null} on the last page. */
	public record Page(List<Item> items, String nextCursor) {
	}

	/**
	 * One page of the latest versions.
	 *
	 * @throws InvalidHistoryQueryException naming {@code cursor} for a cursor of another query or a damaged one
	 */
	@Transactional(readOnly = true)
	public Page read(OeaPrincipal principal, int pageSize, String cursor) {
		String fingerprint = CatalogCursors.fingerprint(List.of("recent-changes", Integer.toString(pageSize)));
		RecentPosition after = null;
		if (cursor != null && !cursor.isEmpty()) {
			List<Object> keys = this.cursors.decode(cursor, fingerprint, 0, KEY_TYPES)
				.orElseThrow(() -> new InvalidHistoryQueryException("cursor"));
			after = new RecentPosition(((OffsetDateTime) keys.get(0)).toInstant(), (Integer) keys.get(1), (Long) keys.get(2));
		}
		List<RecentHeader> headers = this.store.recent(after, pageSize + 1);
		boolean more = headers.size() > pageSize;
		List<RecentHeader> shown = more ? headers.subList(0, pageSize) : headers;
		Map<VersionKey, List<ChangedField>> changed = this.store
			.changesOf(shown.stream().filter((header) -> header.version() != null)
			.map((header) -> new VersionKey(header.entityId(), header.version()))
			.toList());
		Set<UUID> properties = new HashSet<>();
		changed.values()
			.forEach((fields) -> fields.stream()
				.map(ChangedField::propertyDefId)
				.filter(Objects::nonNull)
				.forEach(properties::add));
		PropertyAccess.Snapshot readable = this.access.of(principal);
		readable.prefetch(shown.stream().map(RecentHeader::entityId).distinct().toList());
		Map<UUID, String> propertyLabels = this.labels.propertyLabels(this.languages.language(principal), properties);
		Set<String> roles = new HashSet<>(this.permissions.roles(principal));
		Map<UUID, Boolean> hidden = new HashMap<>();
		List<Item> items = new ArrayList<>(shown.size());
		for (RecentHeader header : shown) {
			List<ChangedField> fields = (header.version() == null) ? List.<ChangedField>of()
					: changed.getOrDefault(new VersionKey(header.entityId(), header.version()), List.of());
			boolean hasProperty = fields.stream().anyMatch((field) -> field.propertyDefId() != null);
			boolean hide = hasProperty && hidden.computeIfAbsent(header.metatypeId(),
					(metatype) -> this.visibility.hidden(roles, metatype));
			items.add(new Item(kindOf(header), header.entityId(), header.entityName(), header.metatypeId(), header.metatypeName(),
					header.deleted(), header.version(), header.changedAt(),
					new EntityHistory.Actor(header.changedBy().id(), header.changedBy().name()),
					header.restoredFromVersion(), header.cascadedCount(),
					EntityHistory.changes(fields, new HistoryAccess(readable, hide), header.entityId(), propertyLabels)));
		}
		RecentHeader last = shown.isEmpty() ? null : shown.get(shown.size() - 1);
		String next = more ? this.cursors.encode(fingerprint, 0,
				List.of(last.changedAt().toString(), last.source(), last.headerId())) : null;
		return new Page(List.copyOf(items), next);
	}

	private static Kind kindOf(RecentHeader header) {
		if (header.kind() != null) {
			return "deleted".equals(header.kind()) ? Kind.DELETED : Kind.UNDELETED;
		}
		if (header.restoredFromVersion() != null) {
			return Kind.RESTORED_VERSION;
		}
		return (header.version() == 1) ? Kind.CREATED : Kind.UPDATED;
	}

}
