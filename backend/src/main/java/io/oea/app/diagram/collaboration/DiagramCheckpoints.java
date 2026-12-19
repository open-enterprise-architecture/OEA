package io.oea.app.diagram.collaboration;

import io.oea.app.diagram.Diagrams;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionDeniedException;
import io.oea.app.security.Sessions;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.app.shared.StaleVersionException;
import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.diagram.DiagramCheckpointStore;
import io.oea.core.diagram.DiagramCheckpointStore.Checkpoint;
import io.oea.core.diagram.DiagramRestoreStore;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The named checkpoints of a diagram (design D1 of us-166-diagram-checkpoints): naming the current state, renaming with the
 * version of the checkpoint (ADR-052), the list. A checkpoint is never deleted (BR-DG-06).
 */
@Service
public class DiagramCheckpoints {

	/** The most characters (code points) of a name. */
	public static final int NAME_MAX = 200;

	/** The most checkpoints of a diagram. */
	public static final int MAX_COUNT = 1000;

	private final Diagrams diagrams;

	private final DiagramCheckpointStore store;

	private final DiagramRestoreStore restores;

	private final AuditWriter audit;

	private final Clock clock;

	public DiagramCheckpoints(Diagrams diagrams, DiagramCheckpointStore store, DiagramRestoreStore restores, AuditWriter audit,
			Clock clock) {
		this.diagrams = diagrams;
		this.store = store;
		this.restores = restores;
		this.audit = audit;
		this.clock = clock;
	}

	/** The checkpoints, newest position first, with the position from which the log of the diagram is complete. */
	/** A checkpoint as the API shows it. */
	public record Item(UUID id, String name, long operationSeq, int version, long createdBy, String createdByName, java.time.Instant createdAt,
			Long renamedBy, String renamedByName, java.time.Instant renamedAt) {

		static Item of(Checkpoint c) {
			return new Item(c.id(), c.name(), c.operationSeq(), c.version(), c.createdBy(), c.createdByName(), c.createdAt(), c.renamedBy(),
					c.renamedByName(), c.renamedAt());
		}
	}

	public record Listing(List<Item> items, long reconstructableFromSeq) {
	}

	@Transactional(readOnly = true)
	public Listing list(UUID diagramId) {
		this.diagrams.get(diagramId);
		return new Listing(this.store.list(diagramId).stream().map(Item::of).toList(), this.restores.reconstructableFrom(diagramId));
	}

	/**
	 * Names the state after the last applied operation of the diagram.
	 *
	 * @throws PermissionDeniedException for a principal that is no person (403)
	 * @throws InvalidRequestFieldException for a name of no or more than 200 characters after trimming (400)
	 * @throws DiagramStateException with {@code NAME_TAKEN} (409) or {@code LIMIT_REACHED} (422)
	 */
	@Transactional
	public Item create(OeaPrincipal principal, UUID diagramId, String name) {
		requirePerson(principal);
		String trimmed = validName(name);
		// the row lock of the diagram serializes with the operations: the checkpoint is the state after the last of them
		this.diagrams.lockCurrent(diagramId);
		if (this.store.count(diagramId) >= MAX_COUNT) {
			throw new DiagramStateException(DiagramStateException.Reason.LIMIT_REACHED,
					"A diagram has at most " + MAX_COUNT + " checkpoints.");
		}
		if (this.store.nameTaken(diagramId, trimmed, null)) {
			throw nameTaken();
		}
		UUID id = UUID.randomUUID();
		long seq = this.restores.operationSeq(diagramId);
		this.store.insert(id, diagramId, trimmed, seq, principal.personId(), this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("diagramId", diagramId.toString());
		details.put("checkpointId", id.toString());
		details.put("name", trimmed);
		details.put("operationSeq", seq);
		audit("diagram.checkpoint-created", principal, diagramId, details);
		return Item.of(this.store.find(diagramId, id).orElseThrow());
	}

	/**
	 * Renames the checkpoint.
	 *
	 * @param expectedVersion the version named by {@code If-Match}
	 * @throws NoSuchElementException for an unknown checkpoint, one of another diagram or a deleted diagram (404)
	 * @throws StaleVersionException when the checkpoint is at another version (412)
	 */
	@Transactional
	public Item rename(OeaPrincipal principal, UUID diagramId, UUID checkpointId, long expectedVersion, String name) {
		requirePerson(principal);
		this.diagrams.lockCurrent(diagramId);
		Checkpoint current = this.store.lock(diagramId, checkpointId)
			.orElseThrow(() -> new NoSuchElementException("checkpoint " + checkpointId));
		if (current.version() != expectedVersion) {
			throw new StaleVersionException("checkpoint", current.version());
		}
		String trimmed = validName(name);
		if (trimmed.equals(current.name())) {
			return Item.of(current);
		}
		if (this.store.nameTaken(diagramId, trimmed, checkpointId)) {
			throw nameTaken();
		}
		this.store.rename(checkpointId, trimmed, principal.personId(), this.clock.instant());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("diagramId", diagramId.toString());
		details.put("checkpointId", checkpointId.toString());
		details.put("oldName", current.name());
		details.put("newName", trimmed);
		audit("diagram.checkpoint-renamed", principal, diagramId, details);
		return Item.of(this.store.find(diagramId, checkpointId).orElseThrow());
	}

	private static void requirePerson(OeaPrincipal principal) {
		// only persons: the local system admin account and service accounts are refused
		if (principal.type() != OeaPrincipal.Type.PERSON || principal.personId() == null) {
			throw new PermissionDeniedException();
		}
	}

	private static DiagramStateException nameTaken() {
		return new DiagramStateException(DiagramStateException.Reason.NAME_TAKEN, "This name is already used in this diagram.");
	}

	/** The name trimmed: 1 to 200 characters (code points), not white space only. */
	static String validName(String name) {
		String trimmed = (name == null) ? "" : name.replaceAll("^[\\s\\p{Z}]+|[\\s\\p{Z}]+$", "");
		int length = trimmed.codePointCount(0, trimmed.length());
		if (length < 1 || length > NAME_MAX) {
			throw new InvalidRequestFieldException("name", "The name has 1 to " + NAME_MAX + " characters.");
		}
		return trimmed;
	}

	private void audit(String type, OeaPrincipal principal, UUID diagramId, Map<String, Object> details) {
		this.audit.append(new AuditEvent(type, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO, AuditEvent.Outcome.SUCCESS,
				AuditEvent.Source.API, Sessions.actor(principal), "diagram", diagramId.toString(), details));
	}

}
