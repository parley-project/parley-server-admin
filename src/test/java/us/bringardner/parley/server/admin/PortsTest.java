package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

public class PortsTest {

	private static Map<String, String> port(String... kv) {
		Map<String, String> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put(kv[i], kv[i + 1]);
		}
		return m;
	}

	@Test
	void portsAreWrittenInTheNamedFormInTheOrderOfTheFields() {
		assertEquals("name=a,port=1,address=10.0.0.1,secure=true,maxConnections=5,required=false,retryInterval=30s;name=b,port=2",
				Ports.format(List.of(
						port("retryInterval", "30s", "required", "false", "maxConnections", "5", "secure", "true", "address", "10.0.0.1", "port", "1", "name", "a"),
						port("name", "b", "port", "2", "address", " ", "secure", ""))));
		assertEquals("", Ports.format(List.of()));
	}

	@Test
	void whatIsWrittenIsReadBack() {
		List<Map<String, String>> ports = List.of(port("name", "a", "port", "1", "secure", "true"), port("name", "b", "port", "0", "maxConnections", "3"));
		assertEquals(ports, Ports.parse(Ports.format(ports)));
	}

	@Test
	void theOlderFormIsRead() {
		List<Map<String, String>> ports = Ports.parse("tls,8883,,true,lan,2121,10.0.0.5,false");
		assertEquals(2, ports.size());
		assertEquals("tls", ports.get(0).get("name"));
		assertEquals("", ports.get(0).get("address"));
		assertEquals("true", ports.get(0).get("secure"));
		assertEquals("10.0.0.5", ports.get(1).get("address"));
	}

	@Test
	void nothingOrNonsenseGivesNoPorts() {
		assertTrue(Ports.parse(null).isEmpty());
		assertTrue(Ports.parse("  ").isEmpty());
		assertTrue(Ports.parse("name=a,oops").isEmpty());
	}
}
