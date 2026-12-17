package io.oea.api.notification;

import io.oea.api.generated.NotificationsApi;
import io.oea.api.generated.model.Notification;
import io.oea.api.generated.model.NotificationPage;
import io.oea.api.generated.model.NotificationsRead;
import io.oea.app.notification.Notifications;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.shared.InvalidRequestFieldException;
import io.oea.config.security.OeaAuthentication;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RestController;

/**
 * The own notifications (US-150, design D7 of us-150-four-eyes-approval): the scope "own" is the person of the
 * principal, never a parameter. The system admin account and service accounts have none.
 */
@RestController
public class NotificationController implements NotificationsApi {

	private final Notifications notifications;

	public NotificationController(Notifications notifications) {
		this.notifications = notifications;
	}

	@Override
	public ResponseEntity<NotificationPage> listOwnNotifications(Boolean unreadOnly, String cursor) {
		OeaPrincipal principal = principal();
		if (principal.type() != OeaPrincipal.Type.PERSON || principal.personId() == null) {
			return ResponseEntity.ok(new NotificationPage(List.of(), 0, null));
		}
		Notifications.Page page = this.notifications.list(principal.personId(), Boolean.TRUE.equals(unreadOnly), cursor);
		return ResponseEntity.ok(new NotificationPage(page.items().stream().map(NotificationController::notification).toList(),
				page.unreadCount(), page.nextCursor()));
	}

	@Override
	public ResponseEntity<Void> markOwnNotificationsRead(NotificationsRead request) {
		boolean all = Boolean.TRUE.equals(request.getAll());
		boolean ids = request.getIds() != null && !request.getIds().isEmpty();
		if (all == ids) {
			throw new InvalidRequestFieldException("ids", "Give either ids or all, not both and not neither.");
		}
		OeaPrincipal principal = principal();
		if (principal.type() == OeaPrincipal.Type.PERSON && principal.personId() != null) {
			if (all) {
				this.notifications.markAllRead(principal.personId());
			}
			else {
				this.notifications.markRead(principal.personId(), List.copyOf(request.getIds()));
			}
		}
		return ResponseEntity.noContent().build();
	}

	private static Notification notification(Notifications.Notification n) {
		return new Notification(n.id(), Notification.KindEnum.fromValue(n.kind()),
				n.createdAt().atOffset(ZoneOffset.UTC), n.read(), n.payload())
			.approvalRequestId(n.approvalRequestId());
	}

	private static OeaPrincipal principal() {
		return ((OeaAuthentication) SecurityContextHolder.getContext().getAuthentication()).getPrincipal();
	}

}
