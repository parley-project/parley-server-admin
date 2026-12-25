package us.bringardner.parley.server.admin;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import us.bringardner.parley.net.server.AdminRequest;
import us.bringardner.parley.net.server.AdminRequestConsumer;
import us.bringardner.parley.net.server.AdminRequestProducer;

/** A made up producer and consumer of admin requests, run in the manager's own Java virtual machine. */
final class RequestServers {

	/** what the consumers were given; a test clears it */
	static final List<String> CONSUMED = new CopyOnWriteArrayList<>();

	/** true: the producer has not yet seen that what was consumed is done; a test clears it */
	static volatile boolean notSeen;

	private RequestServers() {
	}

	/** hands over one record until it has been consumed, and one thing no server consumes */
	public static class Producer extends SampleServer {
		@Override
		public AdminRequestProducer getAdminRequestProducer() {
			AdminRequest note = new AdminRequest("by hand", "test.fingerprint", "Register this fingerprint",
					"fingerprint=ABC123");
			AdminRequest record = new AdminRequest("record 1", "test.record", "Publish the mail key", "mx1._domainkey TXT x");
			return () -> CONSUMED.isEmpty() || notSeen ? List.of(record, note) : List.of(note);
		}
	}

	public static class Consumer extends SampleServer {
		@Override
		public AdminRequestConsumer getAdminRequestConsumer() {
			return new AdminRequestConsumer() {
				@Override
				public Set<String> getConsumedLabels() {
					return Set.of("test.record");
				}

				@Override
				public void consume(String label, String details, String user) {
					CONSUMED.add(label + " " + details);
				}
			};
		}
	}
}
