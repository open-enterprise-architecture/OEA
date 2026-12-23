package io.oea.app.live;

import io.oea.app.live.EventStreams.Reservation;
import io.oea.app.security.OeaPrincipal;
import io.oea.app.security.PermissionResolver;
import java.io.IOException;
import org.springframework.stereotype.Component;

/**
 * What the controller of the event stream needs of the live views: the output of a stream and the
 * attachment of a reserved place to it, with the permissions of the principal at the time it opened.
 */
@Component
public class StreamAccess {

	/** Where a stream writes; the servlet response in production. */
	public interface Output extends StreamOutput {

		@Override
		void write(String text) throws IOException;

		@Override
		void close();

	}

	/** A stream the controller can close, for the listener of the asynchronous context. */
	public interface Handle {

		void close();

	}

	private final EventStreams streams;

	private final PermissionResolver permissions;

	public StreamAccess(EventStreams streams, PermissionResolver permissions) {
		this.streams = streams;
		this.permissions = permissions;
	}

	public Handle attach(Reservation reservation, OeaPrincipal principal, Output output) {
		EventStream stream = this.streams.attach(reservation, principal, this.permissions.permissions(principal),
				output);
		return stream::close;
	}

}
