package us.bringardner.parley.server.admin;

import us.bringardner.parley.net.server.AbstractEventProcessor;
import us.bringardner.parley.net.server.ParleyServer;
import us.bringardner.parley.net.server.WebInterface;

/** A server the tests run in the manager, as a server module's would be: it accepts connections and does nothing with them. */
public class SampleServer extends ParleyServer {

	public SampleServer() {
		super(0);
		setProcessorFactory(() -> new AbstractEventProcessor() {
			private static final long serialVersionUID = 1L;
		});
	}

	/** a page of one script, which answers with what it was asked */
	@Override
	public WebInterface getWebInterface() {
		return new WebInterface() {
			@Override
			public byte[] resource(String name) {
				return SCRIPT.equals(name) ? "export function mount() {}".getBytes(java.nio.charset.StandardCharsets.UTF_8) : null;
			}

			@Override
			public String call(String method, String path, String body, String user) {
				if (path.equals("/no")) {
					throw new IllegalStateException("not now");
				}
				if (!path.equals("/echo")) {
					throw new IllegalArgumentException("nothing at " + path);
				}
				return "{\"method\":\"" + method + "\",\"body\":" + body + "}";
			}
		};
	}
}
