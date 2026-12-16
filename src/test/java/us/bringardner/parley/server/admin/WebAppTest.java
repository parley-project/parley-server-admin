package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
		// its own settings come with the ones every server has, and the admin knows none of them by name
		java.util.Set<String> keys = new java.util.HashSet<>();
		for (JsonNode s : d.get("settings")) {
			keys.add(s.get("key").asText());
		}
		for (String own : new String[] { "password", "numeric005", "links", "linkRetry", "linkRetryMax", "linkCompression" }) {
			assertTrue(keys.stream().anyMatch(k -> k.endsWith("." + own)), "IrcServer describes its " + own + " setting: " + keys);
		}
		assertTrue(keys.stream().anyMatch(k -> k.endsWith(".port")), "and the port every server has: " + keys);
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

	private String idOf(Response r) throws Exception {
		return JSON.readTree(r.body()).get("id").asText();
	}

	@Test
	void groupsShareSettingsWithTheirMembers() throws Exception {
		JsonNode port = settingEnding(".port");
		String key = port.get("key").asText();
		String dflt = port.get("default").asText();

		String group = idOf(send("POST", "/api/groups", "{\"name\":\"Suite\"}"));
		assertEquals(422, send("POST", "/api/groups", "{\"name\":\" \"}").statusCode(), "a group needs a name");

		// a group with no servers has nothing to offer to share
		JsonNode empty = JSON.readTree(get("/api/groups/" + group).body());
		assertEquals(0, empty.get("members").size());
		assertEquals(0, empty.get("settings").size());

		String a = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{}}"));
		String b = idOf(send("POST", "/api/setups", "{\"kind\":\"IrcServer\",\"name\":\"second\",\"group\":\"" + group + "\",\"settings\":{}}"));
		assertEquals(2, JSON.readTree(get("/api/groups").body()).get("groups").get(0).get("members").asInt());

		// the settings the members' servers have, each once, with the members it applies to
		JsonNode g = JSON.readTree(get("/api/groups/" + group).body());
		JsonNode shared = null;
		for (JsonNode s : g.get("settings")) {
			if (s.get("key").asText().equals("port")) {
				shared = s;
			}
		}
		assertNotNull(shared, "both servers have a port, offered once by its bare key");
		assertEquals(2, shared.get("appliesTo").size());

		// a group's value reaches every member that has the setting
		Response saved = send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"port\":\"7000\"}}");
		assertEquals(200, saved.statusCode(), saved.body());
		// a rename alone leaves the shared settings as they are
		assertEquals(200, send("PUT", "/api/groups/" + group, "{\"name\":\"Suite two\"}").statusCode());
		JsonNode renamed = JSON.readTree(get("/api/groups/" + group).body());
		assertEquals("Suite two", renamed.get("name").asText());
		assertEquals("7000", renamed.get("values").get("port").asText());
		JsonNode one = JSON.readTree(get("/api/setups/" + a).body());
		assertEquals("7000", one.get("inherited").get(key).asText());
		assertEquals(0, one.get("values").size(), "the member keeps nothing of its own");
		assertEquals("Suite two", one.get("group").get("name").asText());
		assertEquals("7000", JSON.readTree(get("/api/setups/" + b).body()).get("inherited").get("parley.irc.port").asText());

		// a member's own value wins, and a value equal to what the group gives is not kept as its own
		assertEquals(200, send("PUT", "/api/setups/" + a, "{\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + key + "\":\"7100\"}}").statusCode());
		assertEquals("7100", JSON.readTree(get("/api/setups/" + a).body()).get("values").get(key).asText());
		assertEquals(200, send("PUT", "/api/setups/" + a, "{\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + key + "\":\"7000\"}}").statusCode());
		assertEquals(0, JSON.readTree(get("/api/setups/" + a).body()).get("values").size());
		// the server's own default is kept when the group gives another one
		assertEquals(200, send("PUT", "/api/setups/" + a, "{\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + key + "\":\"" + dflt + "\"}}").statusCode());
		assertEquals(dflt, JSON.readTree(get("/api/setups/" + a).body()).get("values").get(key).asText());

		// leaving the group gives the server its defaults again
		assertEquals(200, send("PUT", "/api/setups/" + b, "{\"name\":\"second\",\"group\":\"\",\"settings\":{}}").statusCode());
		JsonNode left = JSON.readTree(get("/api/setups/" + b).body());
		assertEquals(0, left.get("inherited").size());
		assertTrue(left.get("group").isNull());
	}

	@Test
	void theMembersServersCheckWhatAGroupShares() throws Exception {
		String group = idOf(send("POST", "/api/groups", "{\"name\":\"Suite\"}"));
		send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{}}");
		Response bad = send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"port\":\"abc\",\"nonsense\":\"1\"}}");
		assertEquals(422, bad.statusCode());
		JsonNode problems = JSON.readTree(bad.body()).get("problems");
		assertEquals(2, problems.size(), bad.body());
		assertTrue(bad.body().contains("for first"), "it says which server refused it: " + bad.body());
		assertEquals(0, JSON.readTree(get("/api/groups/" + group).body()).get("values").size(), "nothing was kept");
		assertEquals(422, send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"x\",\"group\":\"not-a-group\",\"settings\":{}}").statusCode());
		assertEquals(404, get("/api/groups/none").statusCode());
	}

	@Test
	void thePortsOfAServerAreItsListenersSettingAsRecords() throws Exception {
		JsonNode listeners = null;
		for (JsonNode s : JSON.readTree(get("/api/servers/SampleServer").body()).get("settings")) {
			if (s.get("key").asText().endsWith(".listeners")) {
				listeners = s;
			}
		}
		assertNotNull(listeners, "a server on the hub describes its ports");
		assertEquals("records", listeners.get("type").asText());
		java.util.List<String> keys = new java.util.ArrayList<>();
		for (JsonNode f : listeners.get("fields")) {
			keys.add(f.get("key").asText());
		}
		assertEquals(java.util.List.of("name", "port", "address", "secure", "maxConnections", "required", "retryInterval"), keys);
		String key = listeners.get("key").asText();

		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"ports\",\"group\":\"\",\"settings\":{}}"));
		// two ports; they come back as they were written, and saving other settings leaves them
		String value = "name=tls,port=8883,secure=true;name=lan,port=2121,address=127.0.0.1,maxConnections=10,required=false,retryInterval=30s";
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"ports\",\"group\":\"\",\"settings\":{\"" + key + "\":\"" + value + "\"}}").statusCode());
		assertEquals(value, JSON.readTree(get("/api/setups/" + id).body()).get("values").get(key).asText());
		// one removed
		String one = "name=lan,port=2121";
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"ports\",\"group\":\"\",\"settings\":{\"" + key + "\":\"" + one + "\"}}").statusCode());
		assertEquals(one, JSON.readTree(get("/api/setups/" + id).body()).get("values").get(key).asText());
		// none left: nothing is kept
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"ports\",\"group\":\"\",\"settings\":{}}").statusCode());
		assertFalse(JSON.readTree(get("/api/setups/" + id).body()).get("values").has(key));
	}

	@Test
	void theServerChecksThePorts() throws Exception {
		String key = null;
		for (JsonNode s : JSON.readTree(get("/api/servers/SampleServer").body()).get("settings")) {
			if (s.get("key").asText().endsWith(".listeners")) {
				key = s.get("key").asText();
			}
		}
		String[] bad = { "name=a", "port=1", "name=a,port=x", "name=main,port=1", "name=a,port=1;name=a,port=2",
				"name=a,port=1,secure=maybe", "name=a,port=1,colour=red", "name=a,port=70000" };
		for (String value : bad) {
			Response r = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"x\",\"group\":\"\",\"settings\":{\"" + key + "\":\"" + value + "\"}}");
			assertEquals(422, r.statusCode(), value + " -> " + r.body());
			assertEquals(1, JSON.readTree(r.body()).get("problems").size(), "said once: " + r.body());
		}
		assertEquals(0, JSON.readTree(get("/api/setups").body()).get("setups").size(), "nothing was installed");
	}

	@Test
	void aListOfRecordsIsDescribedWithItsFieldsAndChecked() throws Exception {
		JsonNode links = null;
		for (JsonNode s : JSON.readTree(get("/api/servers/IrcServer").body()).get("settings")) {
			if (s.get("key").asText().endsWith(".links")) {
				links = s;
			}
		}
		assertNotNull(links, "IrcServer describes its links");
		assertEquals("records", links.get("type").asText());
		JsonNode fields = links.get("fields");
		assertEquals(6, fields.size());
		assertEquals("name", fields.get(0).get("key").asText());
		assertEquals("host", fields.get(1).get("key").asText());
		assertTrue(fields.get(1).get("required").asBoolean());
		assertEquals("secret", fields.get(4).get("type").asText());
		String key = links.get("key").asText();

		// the server checks the records, field by field
		String bad = "{\"kind\":\"IrcServer\",\"name\":\"irc\",\"group\":\"\",\"settings\":{\"" + key + "\":\"name=a.example,port=70000\"}}";
		Response refused = send("POST", "/api/setups", bad);
		assertEquals(422, refused.statusCode(), refused.body());
		assertTrue(refused.body().contains("host is needed") || refused.body().contains("port"), refused.body());

		// good records are installed and read back as they were written
		String value = "name=irc2.example,host=10.0.0.2,port=6697,secure=true;name=irc3.example,host=h3,autoConnect=true";
		Response made = send("POST", "/api/setups", "{\"kind\":\"IrcServer\",\"name\":\"irc\",\"group\":\"\",\"settings\":{\"" + key + "\":\"" + value + "\"}}");
		assertEquals(201, made.statusCode(), made.body());
		assertEquals(value, JSON.readTree(get("/api/setups/" + idOf(made)).body()).get("values").get(key).asText());
	}

	@Test
	void aServerAndAGroupAreDeletedButNotAGroupWithServersInIt() throws Exception {
		Response g = send("POST", "/api/groups", "{\"name\":\"Mail\"}");
		assertEquals(201, g.statusCode(), g.body());
		String groupId = idOf(g);
		Response s = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"group\":\"" + groupId + "\",\"settings\":{}}");
		assertEquals(201, s.statusCode(), s.body());
		String setupId = idOf(s);

		Response refused = send("DELETE", "/api/groups/" + groupId, "");
		assertEquals(409, refused.statusCode(), refused.body());
		assertEquals("first", JSON.readTree(refused.body()).get("members").get(0).asText());
		assertEquals(200, get("/api/groups/" + groupId).statusCode(), "the group is still there");

		assertEquals(204, send("DELETE", "/api/setups/" + setupId, "").statusCode());
		assertEquals(404, send("DELETE", "/api/setups/" + setupId, "").statusCode());
		assertEquals(404, get("/api/setups/" + setupId).statusCode());

		assertEquals(204, send("DELETE", "/api/groups/" + groupId, "").statusCode());
		assertEquals(404, send("DELETE", "/api/groups/" + groupId, "").statusCode());
		assertEquals(404, get("/api/groups/" + groupId).statusCode());
	}
}
