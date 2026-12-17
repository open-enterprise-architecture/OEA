package io.oea.app.notification;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes the notifications of 90 days and older once a day (design D7 of us-150-four-eyes-approval). */
@Component
public class NotificationRetention {

	private final Notifications notifications;

	public NotificationRetention(Notifications notifications) {
		this.notifications = notifications;
	}

	/** @return the number of deleted notifications */
	@Scheduled(fixedDelayString = "${oea.notifications.retention-interval:P1D}",
			initialDelayString = "${oea.notifications.retention-interval:P1D}")
	public int deleteExpired() {
		return this.notifications.deleteExpired();
	}

}
