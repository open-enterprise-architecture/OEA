package io.oea.app.live;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the event stream (design D4 of us-167-live-views).
 *
 * @param enabled whether the endpoint answers; when false it answers 404 and the views work without live updates
 * @param maxStreams streams per instance, from 1 to 10,000
 */
@ConfigurationProperties("oea.sse")
public record LiveProperties(@DefaultValue("true") boolean enabled, @DefaultValue("1000") int maxStreams) {

	/** Smallest and largest value of {@code maxStreams}. */
	public static final int MIN_STREAMS = 1;

	public static final int MAX_STREAMS = 10_000;

	public LiveProperties {
		if (maxStreams < MIN_STREAMS || maxStreams > MAX_STREAMS) {
			throw new IllegalArgumentException("oea.sse.max-streams must be from " + MIN_STREAMS + " to " + MAX_STREAMS);
		}
	}

}
