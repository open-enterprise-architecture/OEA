package io.oea.app.live;

import java.io.IOException;

/** Where a stream writes: the servlet response in production, a fake in tests. */
interface StreamOutput {

	/** Writes and flushes the text; may block while the consumer is slow. */
	void write(String text) throws IOException;

	/** Ends the response; never throws. */
	void close();

}
