package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class ServiceServerListTest {

	@Test
	void theServersTheJarsListAreOffered() {
		List<ServerEntry> servers = new ServiceServerList().list();
		ServerEntry sample = null;
		for (ServerEntry e : servers) {
			if (e.getId().equals("SampleServer")) {
				sample = e;
			}
		}
		assertTrue(sample != null, "SampleServer is listed in the test's META-INF/services: " + servers.size() + " servers");
		assertEquals("SampleServer", sample.getLabel());
		assertEquals("", sample.getDescription());
	}

	@Test
	void theIdIsTheLastPartOfTheClassNameAsItIsWritten() {
		assertEquals("SampleServer", ServiceServerList.idOf(SampleServer.class));
		assertEquals("Inner", ServiceServerList.idOf(SampleServer.Inner.class));
		assertEquals("ParleyServer", ServiceServerList.idOf(us.bringardner.parley.net.server.ParleyServer.class));
	}

	@Test
	void listingDoesNotMakeTheServers() {
		SampleServer.made = 0;
		new ServiceServerList().list();
		assertEquals(0, SampleServer.made, "only the classes are read");
	}
}
