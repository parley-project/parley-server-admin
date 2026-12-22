package us.bringardner.parley.server.admin;

import us.bringardner.parley.net.server.AbstractEventProcessor;
import us.bringardner.parley.net.server.ParleyServer;

/** A server the tests run in the manager, as a server module's would be: it accepts connections and does nothing with them. */
public class SampleServer extends ParleyServer {

	public SampleServer() {
		super(0);
		setProcessorFactory(() -> new AbstractEventProcessor() {
			private static final long serialVersionUID = 1L;
		});
	}
}
