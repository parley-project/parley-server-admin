package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceFactory;

/** The web application in an embedded Tomcat: the page, the look and the logo it uses, and the list of servers. */
class WebAppTest {

	private static final String PATH = "/parley-server-admin";

	// Tomcat can be started once in a JVM (it installs a URL stream handler factory), so one server serves every test
	private static DevServer server;
	private static FileSource base;

	@BeforeAll
	static void start() throws Exception {
		base = FileSourceFactory.fileProxyFactory.getTempDirectory().getChild("parley-server-admin-test-" + System.nanoTime());
		// a JVM has one URL handler factory: parley-files installs its own (in a real Tomcat, Tomcat's comes first and
		// parley-files uses java.protocol.handler.pkgs instead); this application doesn't need Tomcat's (war: URLs)
		org.apache.catalina.webresources.TomcatURLStreamHandlerFactory.disable();
		server = new DevServer(0, PATH, DevServer.webappDirectory(), base);
		server.start();
	}

	@AfterAll
	static void stop() throws Exception {
		server.stop();
		delete(base);
	}

	private static void delete(FileSource f) throws IOException {
		if (f.isDirectory()) {
			for (FileSource child : f.listFiles()) {
				delete(child);
			}
		}
		f.delete();
	}

	/** What a GET answered */
	private static final class Response {
		final int statusCode;
		final String body;
		final Map<String, List<String>> headers;

		Response(int statusCode, String body, Map<String, List<String>> headers) {
			this.statusCode = statusCode;
			this.body = body;
			this.headers = headers;
		}

		int statusCode() {
			return statusCode;
		}

		String body() {
			return body;
		}
	}

	private Response get(String path) throws Exception {
		HttpURLConnection c = (HttpURLConnection) new URL("http://localhost:" + server.getPort() + PATH + path).openConnection();
		try {
			int status = c.getResponseCode();
			try (InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream()) {
				String body = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
				return new Response(status, body, c.getHeaderFields());
			}
		} finally {
			c.disconnect();
		}
	}

	private void offer(ServerEntry... entries) {
		server.getContext().getServletContext().setAttribute(ServerList.ATTRIBUTE, (ServerList) () -> List.of(entries));
	}

	@BeforeEach
	void theListTheListenerMade() {
		server.getContext().getServletContext().setAttribute(ServerList.ATTRIBUTE, new ServiceServerList());
	}

	@Test
	void thePageHasTheLookAndOneDropDown() throws Exception {
		Response page = get("/");
		assertEquals(200, page.statusCode());
		assertTrue(page.body().contains("parley-look/look.css"));
		assertTrue(page.body().contains("parley-look/look.js"));
		assertEquals(1, page.body().split("<select", -1).length - 1, "exactly one drop down");
		assertTrue(page.body().contains("id=\"server\""));
	}

	@Test
	void theLookAndTheLogoAreServed() throws Exception {
		assertEquals(200, get("/parley-look/look.css").statusCode());
		assertEquals(200, get("/parley-look/look.js").statusCode());
		assertEquals(200, get("/brand/parley-icon-48.png").statusCode());
		assertEquals(404, get("/brand/not-a-brand-file.png").statusCode());
	}

	@Test
	void theApiListsTheServersItIsGiven() throws Exception {
		offer(new ServerEntry("irc", "IRC", "An IRC server"), new ServerEntry("mqtt", "MQTT", null));
		Response r = get("/api/servers");
		assertEquals(200, r.statusCode());
		assertTrue(r.headers.get("Content-Type").get(0).startsWith("application/json"));
		JsonNode servers = new ObjectMapper().readTree(r.body()).get("servers");
		assertEquals(2, servers.size());
		assertEquals("irc", servers.get(0).get("id").asText());
		assertEquals("IRC", servers.get(0).get("label").asText());
		assertEquals("An IRC server", servers.get(0).get("description").asText());
		assertEquals("", servers.get(1).get("description").asText());
	}

	@Test
	void withNoListTheApiOffersNothing() throws Exception {
		server.getContext().getServletContext().setAttribute(ServerList.ATTRIBUTE, null);
		JsonNode servers = new ObjectMapper().readTree(get("/api/servers").body()).get("servers");
		assertEquals(0, servers.size());
	}

	@Test
	void theServersThatModulesListAreOfferedByDefault() throws Exception {
		JsonNode servers = new ObjectMapper().readTree(get("/api/servers").body()).get("servers");
		java.util.Set<String> ids = new java.util.HashSet<>();
		for (JsonNode s : servers) {
			ids.add(s.get("id").asText());
		}
		assertTrue(ids.contains("SampleServer"), "SampleServer is in the test's META-INF/services: " + servers);
		assertTrue(ids.contains("IrcServer"), "IrcServer is in parley-irc's META-INF/services: " + servers);
	}

	@Test
	void anUnknownApiPathIsNotFound() throws Exception {
		assertEquals(404, get("/api/nothing").statusCode());
	}
}
