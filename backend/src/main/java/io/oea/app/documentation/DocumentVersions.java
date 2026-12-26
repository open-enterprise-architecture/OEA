package io.oea.app.documentation;

import io.oea.audit.AuditEvent;
import io.oea.audit.AuditWriter;
import io.oea.core.documentation.DocumentTextStore.Kind;
import io.oea.core.documentation.DocumentVersionStore;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The open versions of the chapters (US-178, design D6 of us-178-document-co-editing): a person who writes a chapter
 * together with others has one version open that changes with every save and closes with its window, when the
 * person leaves, or before a write from elsewhere. Opening a version audits {@code documentation.chapter-updated},
 * closing it {@code documentation.chapter-version-closed}; neither carries text.
 */
@Service
public class DocumentVersions {

	/** The reasons a version closes. */
	public static final String IDLE = "idle";

	public static final String MAX = "max";

	public static final String LEFT = "left";

	public static final String RESTORE = "restore";

	public static final String WRITE = "write";

	public static final String GO_LIVE = "go-live";

	public static final String READ_ONLY = "read-only";

	/** The windows (in minutes) in force when a version opens. */
	public record Windows(int idleMinutes, int maxMinutes) {
	}

	private final DocumentVersionStore store;

	private final AuditWriter audit;

	public DocumentVersions(DocumentVersionStore store, AuditWriter audit) {
		this.store = store;
		this.audit = audit;
	}

	/**
	 * Saves the text of a chapter into the open version of the person: a version past its window is closed first, then
	 * the open version takes the new number, or one is opened.
	 *
	 * @param target the audit target type of the document
	 * @param details the details of the document (ids)
	 */
	public void save(Kind kind, String target, UUID documentId, Map<String, Object> details, UUID chapterId, long personId,
			long version, String title, String alias, String content, List<String> changed, Instant now, Windows windows) {
		var open = this.store.open(kind, chapterId, personId);
		if (open.isPresent()) {
			String reason = dueReason(open.get(), now);
			if (reason != null) {
				close(kind, target, documentId, details, chapterId, personId, reason, now);
				open = Optional.empty();
			}
		}
		Map<String, Object> event = new LinkedHashMap<>(details);
		event.put("chapterId", chapterId.toString());
		event.put("changedFields", changed);
		event.put("version", version);
		if (open.isPresent()) {
			this.store.updateOpen(kind, chapterId, personId, version, title, alias, content, now, changed);
			return;
		}
		this.store.insertOpen(kind, chapterId, version, title, alias, content, personId, now, windows.idleMinutes(),
				windows.maxMinutes(), changed);
		audit("documentation.chapter-updated", personId, target, documentId, event);
	}

	/** The reason an open version is due to close, or {@code null}. */
	public static String dueReason(DocumentVersionStore.Open open, Instant now) {
		if (open.maxMinutes() != null && !open.openedAt().plus(Duration.ofMinutes(open.maxMinutes())).isAfter(now)) {
			return MAX;
		}
		if (open.idleMinutes() != null && !open.savedAt().plus(Duration.ofMinutes(open.idleMinutes())).isAfter(now)) {
			return IDLE;
		}
		return null;
	}

	/** Closes the open version of a person and audits it. */
	public void close(Kind kind, String target, UUID documentId, Map<String, Object> details, UUID chapterId,
			long personId, String reason, Instant now) {
		audit(kind, target, documentId, details, this.store.close(kind, chapterId, personId, reason, now), reason);
	}

	/** Closes the open versions of all persons of the chapter, before a write from elsewhere. */
	public void closeAll(Kind kind, String target, UUID documentId, Map<String, Object> details, UUID chapterId,
			String reason, Instant now) {
		audit(kind, target, documentId, details, this.store.close(kind, chapterId, null, reason, now), reason);
	}

	/**
	 * Closes the open version of a person in a chapter whose document is not known to the caller (the sweep after a
	 * restart); the document is resolved from the chapter.
	 */
	public void closeByChapter(Kind kind, UUID chapterId, long personId, String reason, Instant now) {
		this.store.documentOf(kind, chapterId)
			.ifPresent((documentId) -> close(kind, (kind == Kind.ENTITY) ? "entity-document" : "solution-document",
					documentId, Map.of(), chapterId, personId, reason, now));
	}

	private void audit(Kind kind, String target, UUID documentId, Map<String, Object> details,
			List<DocumentVersionStore.Closed> closed, String reason) {
		for (DocumentVersionStore.Closed version : closed) {
			Map<String, Object> event = new LinkedHashMap<>(details);
			event.put("chapterId", version.chapterId().toString());
			event.put("openedAt", version.openedAt().toString());
			event.put("closedAt", version.closedAt().toString());
			event.put("reason", reason);
			event.put("version", version.version());
			event.put("changedFields", version.changedFields());
			audit("documentation.chapter-version-closed", version.personId(), target, documentId, event);
		}
	}

	private void audit(String eventType, long personId, String target, UUID documentId, Map<String, Object> details) {
		this.audit.append(new AuditEvent(eventType, AuditEvent.Category.CHANGE, AuditEvent.Severity.INFO,
				AuditEvent.Outcome.SUCCESS, AuditEvent.Source.UI, new AuditEvent.Actor("person", personId, null), target,
				documentId.toString(), details));
	}

}
