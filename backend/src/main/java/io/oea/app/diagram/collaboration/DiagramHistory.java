package io.oea.app.diagram.collaboration;

import io.oea.app.diagram.Diagrams;
import io.oea.app.metamodel.HistoryVisibility;
import io.oea.app.metamodel.PropertyAccess;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.core.diagram.DiagramOperationStore;
import io.oea.core.diagram.DiagramRestoreStore;
import io.oea.core.diagram.DiagramVersionStore;
import io.oea.core.entity.EntityStore;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** The diagram history (design D7, D8 of us-162-diagram-co-editing): the versions per author and their operations. */
@Service
public class DiagramHistory {

	/** The most operations of a version page. */
	public static final int MAX_OPERATIONS = 1000;

	private static final Pattern VALUE = Pattern.compile("value:([0-9a-fA-F-]{36})");

	private final Diagrams diagrams;

	private final DiagramVersionStore versions;

	private final DiagramOperationStore log;

	private final PropertyAccess access;

	private final PermissionResolver permissions;

	private final HistoryVisibility visibility;

	private final EntityStore entities;

	private final Clock clock;

	private final DiagramRestoreStore restores;

	public DiagramHistory(Diagrams diagrams, DiagramVersionStore versions, DiagramOperationStore log, PropertyAccess access,
			PermissionResolver permissions, HistoryVisibility visibility, EntityStore entities, Clock clock,
			DiagramRestoreStore restores) {
		this.restores = restores;
		this.diagrams = diagrams;
		this.versions = versions;
		this.log = log;
		this.access = access;
		this.permissions = permissions;
		this.visibility = visibility;
		this.entities = entities;
		this.clock = clock;
	}

	/** A version of the history; {@code open} is false once its window ended, even before the sweep closed it. */
	public record Version(long id, long personId, String personName, String objectType, Integer objectId, String objectName,
			Instant openedAt, Instant lastOperationAt, Instant closedAt, long firstSeq, long lastSeq, int operationCount,
			boolean open, RestoreMark restore) {
	}

	/** The state a version of a restore restored to: the checkpoint name, or the version ({@code null} otherwise). */
	public record RestoreMark(String checkpointName, Long versionId) {
	}

	public record VersionPage(List<Version> versions, String nextCursor) {
	}

	/** An operation of a version with the values the reader may see ({@code oldValue} and {@code newValue} are JSON). */
	public record Operation(long serverSeq, String kind, String targetType, String targetId, String attribute,
			JsonNode oldValue, JsonNode newValue, Instant appliedAt, Long undoOf) {
	}

	public record VersionDetail(Version version, List<Operation> operations, String nextCursor) {
	}

	@Transactional(readOnly = true)
	public VersionPage list(UUID diagramId, int limit, String cursor) {
		this.diagrams.get(diagramId);
		long before = cursor(cursor, Long.MAX_VALUE);
		List<DiagramVersionStore.Version> found = this.versions.list(diagramId, before, limit + 1);
		boolean more = found.size() > limit;
		List<DiagramVersionStore.Version> page = more ? found.subList(0, limit) : found;
		List<DiagramRestoreStore.Restore> marks = page.isEmpty() ? List.of()
				: this.restores.inRange(diagramId, page.stream().mapToLong(DiagramVersionStore.Version::firstSeq).min().getAsLong(),
						page.stream().mapToLong(DiagramVersionStore.Version::lastSeq).max().getAsLong());
		return new VersionPage(page.stream().map((version) -> view(version, marks)).toList(),
				more ? Long.toString(page.get(page.size() - 1).id()) : null);
	}

	@Transactional(readOnly = true)
	public VersionDetail version(OeaPrincipal principal, UUID diagramId, long versionId, String cursor) {
		this.diagrams.get(diagramId);
		DiagramVersionStore.Version version = this.versions.find(diagramId, versionId)
			.orElseThrow(() -> new NoSuchElementException("version " + versionId));
		long after = cursor(cursor, 0);
		List<DiagramOperationStore.RowWithId> rows = this.log.ofVersion(versionId, after, MAX_OPERATIONS + 1);
		boolean more = rows.size() > MAX_OPERATIONS;
		List<DiagramOperationStore.RowWithId> page = more ? rows.subList(0, MAX_OPERATIONS) : rows;
		PropertyAccess.Snapshot snapshot = this.access.of(principal);
		java.util.Set<String> roles = new HashSet<>(this.permissions.roles(principal));
		Map<Integer, Boolean> hidden = new HashMap<>();
		List<Operation> operations = new ArrayList<>();
		for (DiagramOperationStore.RowWithId entry : page) {
			DiagramOperationStore.Row row = entry.row();
			JsonNode oldValue = json(row.oldValue());
			JsonNode newValue = json(row.newValue());
			Matcher matcher = (row.attribute() == null) ? null : VALUE.matcher(row.attribute());
			if (matcher != null && matcher.matches()) {
				UUID property = UUID.fromString(matcher.group(1));
				int entityId = Integer.parseInt(row.targetId());
				if (!snapshot.readableFor(property, entityId)) {
					boolean hide = hidden.computeIfAbsent(entityId, (id) -> this.entities.find(id)
						.map((entity) -> this.visibility.hidden(roles, entity.metatypeId()))
						.orElse(false));
					if (hide) {
						continue;
					}
					JsonNode restricted = DiagramOperations.MAPPER.createObjectNode().put("restricted", true);
					oldValue = (oldValue == null) ? null : restricted;
					newValue = (newValue == null) ? null : restricted;
				}
			}
			operations.add(new Operation(row.serverSeq(), row.kind(), row.targetType(), row.targetId(), row.attribute(),
					oldValue, newValue, row.appliedAt(), row.undoOf()));
		}
		return new VersionDetail(view(version, this.restores.inRange(diagramId, version.firstSeq(), version.lastSeq())), operations, more ? Long.toString(page.get(page.size() - 1).id()) : null);
	}

	private Version view(DiagramVersionStore.Version version, List<DiagramRestoreStore.Restore> marks) {
		RestoreMark mark = marks.stream()
			.filter((restore) -> restore.personId() == version.personId() && version.firstSeq() >= restore.firstSeq()
					&& version.lastSeq() <= restore.lastSeq())
			.findFirst()
			.map((restore) -> new RestoreMark(restore.checkpointName(), restore.stateVersionId()))
			.orElse(null);
		Instant now = this.clock.instant();
		boolean open = version.open()
				&& now.isBefore(version.lastOperationAt().plus(Duration.ofMinutes(version.idleMinutes())))
				&& now.isBefore(version.openedAt().plus(Duration.ofMinutes(version.maxMinutes())));
		return new Version(version.id(), version.personId(), version.personName(), version.objectType(), version.objectId(),
				version.objectName(), version.openedAt(), version.lastOperationAt(), version.closedAt(), version.firstSeq(),
				version.lastSeq(), version.operationCount(), open, mark);
	}

	private static long cursor(String cursor, long none) {
		if (cursor == null || cursor.isEmpty()) {
			return none;
		}
		try {
			return Long.parseLong(cursor);
		}
		catch (NumberFormatException ex) {
			throw new InvalidRequestFieldException("cursor", "The cursor is not valid.");
		}
	}

	private static JsonNode json(String text) {
		return (text == null) ? null : DiagramOperations.MAPPER.readTree(text);
	}

}
