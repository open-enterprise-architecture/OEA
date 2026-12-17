package io.oea.app.notification;

import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.core.notification.NotificationStore;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The in-app notifications of persons (design D7 of us-150-four-eyes-approval). Recipients are persons; the local
 * system admin account and service accounts have none. Reading and marking are not audited.
 */
@Service
public class Notifications {

	/** The page size of a list. */
	public static final int PAGE_SIZE = 50;

	/** The longest list of IDs of one marking. */
	public static final int MAX_MARKED = 100;

	private static final int RETENTION_DAYS = 90;

	private final NotificationStore store;

	private final Clock clock;

	private final JsonMapper json = JsonMapper.shared();

	public Notifications(NotificationStore store, Clock clock) {
		this.store = store;
		this.clock = clock;
	}

	/** A notification as shown to its recipient. */
	public record Notification(long id, String kind, UUID approvalRequestId, Instant createdAt, boolean read,
			Map<String, Object> payload) {
	}

	/** A page of notifications with the number of unread ones. */
	public record Page(List<Notification> items, int unreadCount, String nextCursor) {
	}

	/** Notifies the persons; the same person is notified once. */
	@Transactional
	public void send(Collection<Long> personIds, String kind, UUID approvalRequestId, Map<String, Object> payload) {
		if (personIds.isEmpty()) {
			return;
		}
		this.store.insert(new LinkedHashSet<>(personIds), kind, approvalRequestId, this.json.writeValueAsString(payload),
				this.clock.instant());
	}

	/** The notifications of the person, newest first, 50 per page; a cursor of an earlier page continues. */
	@Transactional(readOnly = true)
	public Page list(long personId, boolean unreadOnly, String cursor) {
		Instant afterAt = null;
		Long afterId = null;
		if (cursor != null) {
			try {
				String[] parts = cursor.split("-", 2);
				afterAt = Instant.EPOCH.plus(Long.parseLong(parts[0]), ChronoUnit.MICROS);
				afterId = Long.parseLong(parts[1]);
			}
			catch (RuntimeException ex) {
				throw new InvalidRequestFieldException("cursor", "The cursor is not valid.");
			}
		}
		List<NotificationStore.Row> rows = this.store.list(personId, unreadOnly, afterAt, afterId, PAGE_SIZE + 1);
		boolean more = rows.size() > PAGE_SIZE;
		List<NotificationStore.Row> shown = more ? rows.subList(0, PAGE_SIZE) : rows;
		String next = null;
		if (more) {
			NotificationStore.Row last = shown.get(shown.size() - 1);
			next = ChronoUnit.MICROS.between(Instant.EPOCH, last.createdAt()) + "-" + last.id();
		}
		return new Page(shown.stream().map(this::notification).toList(), this.store.unreadCount(personId), next);
	}

	/**
	 * Marks the own notifications among the IDs as read; foreign and unknown IDs change nothing and are not told
	 * apart from own ones.
	 */
	@Transactional
	public void markRead(long personId, List<Long> ids) {
		this.store.markRead(personId, ids, this.clock.instant());
	}

	/** Marks every own notification as read. */
	@Transactional
	public void markAllRead(long personId) {
		this.store.markAllRead(personId, this.clock.instant());
	}

	/** Deletes the notifications of 90 days and older; returns their number. */
	@Transactional
	public int deleteExpired() {
		return this.store.deleteCreatedAtOrBefore(
				this.clock.instant().truncatedTo(ChronoUnit.MICROS).minus(RETENTION_DAYS, ChronoUnit.DAYS));
	}

	private Notification notification(NotificationStore.Row row) {
		Map<String, Object> payload = this.json.readValue(row.payload(), new TypeReference<Map<String, Object>>() {
		});
		return new Notification(row.id(), row.kind(), row.approvalRequestId(), row.createdAt(), row.read(), payload);
	}

}
