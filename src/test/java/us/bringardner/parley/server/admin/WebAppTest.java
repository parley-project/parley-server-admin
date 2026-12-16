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
	void theListTheListenerMade() throws IOException {
		server.getContext().getServletContext().setAttribute(ServerList.ATTRIBUTE, new ServiceServerList());
		// each test starts with nothing installed
		server.getContext().getServletContext().setAttribute(SetupStore.ATTRIBUTE,
				new SetupStore(base.getChild("installed-" + System.nanoTime())));
	}

	private Response send(String method, String path, String json) throws Exception {
		HttpURLConnection c = (HttpURLConnection) new URL("http://localhost:" + server.getPort() + PATH + path).openConnection();
		try {
			c.setRequestMethod(method);
			c.setDoOutput(true);
			c.setRequestProperty("Content-Type", "application/json");
			try (java.io.OutputStream out = c.getOutputStream()) {
				out.write(json.getBytes(StandardCharsets.UTF_8));
			}
			int status = c.getResponseCode();
			try (InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream()) {
				String body = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
				return new Response(status, body, c.getHeaderFields());
			}
		} finally {
			c.disconnect();
		}
	}

	private static final ObjectMapper JSON = new ObjectMapper();

	/** the full name of a setting of SampleServer, found by what the server says, not by knowing it */
	private JsonNode settingEnding(String end) throws Exception {
		for (JsonNode s : JSON.readTree(get("/api/servers/SampleServer").body()).get("settings")) {
			if (s.get("key").asText().endsWith(end)) {
				return s;
			}
		}
		throw new AssertionError("SampleServer has no setting that ends with " + end);
	}

	@Test
	void aServerIsDescribedByItsOwnSettings() throws Exception {
		JsonNode d = JSON.readTree(get("/api/servers/SampleServer").body());
		assertEquals("SampleServer", d.get("id").asText());
		JsonNode port = settingEnding(".port");
		assertEquals("whole_number", port.get("type").asText());
		assertTrue(!port.get("label").asText().isEmpty());
		assertTrue(d.get("settings").size() > 5, "the server's own descriptors are all offered");
		assertEquals(404, get("/api/servers/NoSuchServer").statusCode());
	}

	@Test
	void aServerFromAnotherModuleIsDescribedTheSameWay() throws Exception {
		JsonNode d = JSON.readTree(get("/api/servers/IrcServer").body());
		assertTrue(d.get("settings").size() > 5, "IrcServer says what its settings are: " + d);
	}

	@Test
	void theServerSaysWhatIsWrongWithSettings() throws Exception {
		String key = settingEnding(".port").get("key").asText();
		JsonNode bad = JSON.readTree(send("POST", "/api/servers/SampleServer/check", "{\"settings\":{\"" + key + "\":\"abc\"}}").body());
		assertEquals(1, bad.get("problems").size());
		assertEquals(key, bad.get("problems").get(0).get("key").asText());
		JsonNode good = JSON.readTree(send("POST", "/api/servers/SampleServer/check", "{\"settings\":{\"" + key + "\":\"4321\"}}").body());
		assertEquals(0, good.get("problems").size());
	}

	@Test
	void aServerIsInstalledViewedAndChanged() throws Exception {
		String key = settingEnding(".port").get("key").asText();
		assertEquals(0, JSON.readTree(get("/api/setups").body()).get("setups").size());

		Response made = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"Test, one\",\"settings\":{\"" + key + "\":\"4321\"}}");
		assertEquals(201, made.statusCode());
		String id = JSON.readTree(made.body()).get("id").asText();
		assertEquals(36, id.length(), "the id is a UUID");

		JsonNode list = JSON.readTree(get("/api/setups").body()).get("setups");
		assertEquals(1, list.size());
		assertEquals("Test, one", list.get(0).get("name").asText());
		assertEquals("SampleServer", list.get(0).get("kind").asText());

		JsonNode one = JSON.readTree(get("/api/setups/" + id).body());
		assertEquals("4321", one.get("values").get(key).asText());
		assertTrue(one.get("server").get("settings").size() > 5, "the settings come with it, to show and to change");

		Response changed = send("PUT", "/api/setups/" + id, "{\"name\":\"Renamed\",\"settings\":{\"" + key + "\":\"4400\"}}");
		assertEquals(200, changed.statusCode());
		one = JSON.readTree(get("/api/setups/" + id).body());
		assertEquals("Renamed", one.get("name").asText());
		assertEquals("4400", one.get("values").get(key).asText());
		assertEquals(1, JSON.readTree(get("/api/setups").body()).get("setups").size(), "a rename makes no second one");
	}

	@Test
	void aSettingLeftAtItsDefaultIsNotKept() throws Exception {
		JsonNode port = settingEnding(".port");
		String key = port.get("key").asText();
		String dflt = port.get("default").asText();
		String id = JSON.readTree(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"d\",\"settings\":{\"" + key + "\":\"" + dflt + "\"}}").body()).get("id").asText();
		assertEquals(0, JSON.readTree(get("/api/setups/" + id).body()).get("values").size());
	}

	@Test
	void nothingIsInstalledWithSettingsTheServerRefuses() throws Exception {
		String key = settingEnding(".port").get("key").asText();
		Response r = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"x\",\"settings\":{\"" + key + "\":\"abc\",\"nonsense\":\"1\"}}");
		assertEquals(422, r.statusCode());
		JsonNode problems = JSON.readTree(r.body()).get("problems");
		assertEquals(2, problems.size(), "the refused port and the setting the server does not have: " + r.body());
		assertEquals(0, JSON.readTree(get("/api/setups").body()).get("setups").size());
		assertEquals(422, send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"  \",\"settings\":{}}").statusCode(), "a name is needed");
		assertEquals(404, send("POST", "/api/setups", "{\"kind\":\"NoSuchServer\",\"name\":\"x\",\"settings\":{}}").statusCode());
		assertEquals(404, send("PUT", "/api/setups/not-there", "{\"name\":\"x\",\"settings\":{}}").statusCode());
	}

	@Test
	void thePageHasTheLookAndOneDropDown() throws Exception {
		Response page = get("/");
		assertEquals(200, page.statusCode());
		assertTrue(page.body().contains("parley-look/look.css"));
		assertTrue(page.body().contains("parley-look/look.js"));
		assertEquals(1, page.body().split("<select", -1).length - 1, "exactly one drop down, the one that picks the server to install");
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
