package io.oea.app.access;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Moves the pending requests whose expiry is due to {@code expired} once a minute (US-150 AC5, REQ-194 AC6; design
 * D5 of us-150-four-eyes-approval). The clock is the injected one, so tests control it; a decision on a request past
 * its expiry expires it as well, so a delayed run never extends a request.
 */
@Component
public class ApprovalExpiry {

	private final ApprovalRequests requests;

	public ApprovalExpiry(ApprovalRequests requests) {
		this.requests = requests;
	}

	/** @return the number of requests expired in this run */
	@Scheduled(fixedDelayString = "${oea.approval.expiry-check-interval:PT1M}",
			initialDelayString = "${oea.approval.expiry-check-interval:PT1M}")
	public int expire() {
		return this.requests.expireDue();
	}

}
