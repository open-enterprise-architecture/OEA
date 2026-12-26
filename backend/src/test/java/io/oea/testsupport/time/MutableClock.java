package io.oea.testsupport.time;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/** A clock tests can move forward (throttling, timeouts). */
public final class MutableClock extends Clock {

	// microseconds, as PostgreSQL stores them: a time read back from the database equals the clock's time
	private Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

	public synchronized void advance(Duration duration) {
		this.now = this.now.plus(duration);
	}

	/** Sets the time back (a test that moved it far restores it for the tests after it). */
	public synchronized void set(Instant instant) {
		this.now = instant;
	}

	@Override
	public synchronized Instant instant() {
		return this.now;
	}

	@Override
	public ZoneId getZone() {
		return ZoneOffset.UTC;
	}

	@Override
	public Clock withZone(ZoneId zone) {
		return this;
	}

}
