package us.bringardner.parley.server.admin;

import us.bringardner.parley.net.server.ParleyServer;

/** A server the tests list in META-INF/services, as a server module does. */
public class SampleServer extends ParleyServer {

	/** how many were made, to see that listing makes none */
	static volatile int made;

	public SampleServer() {
		made++;
	}

	public static class Inner extends ParleyServer {
	}
}
