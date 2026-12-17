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
import java.nio.file.Files;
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
import us.bringardner.parley.irc.server.IrcServer;
import us.bringardner.parley.net.server.ServerManager;

/** The web application in an embedded Tomcat: the page, the look and the logo it uses, and the list of servers. */
class WebAppTest {

	private static final String PATH = "/parley-server-admin";

	// Tomcat can be started once in a JVM (it installs a URL stream handler factory), so one server serves every test
	private static DevServer server;
	private static FileSource base;
	private static ServerManager manager;
	private static LocalManagerAccess access;

	@BeforeAll
	static void start() throws Exception {
		base = FileSourceFactory.fileProxyFactory.getTempDirectory().getChild("parley-server-admin-test-" + System.nanoTime());
		// a JVM has one URL handler factory: parley-files installs its own (in a real Tomcat, Tomcat's comes first and
		// parley-files uses java.protocol.handler.pkgs instead); this application doesn't need Tomcat's (war: URLs)
		org.apache.catalina.webresources.TomcatURLStreamHandlerFactory.disable();
		server = new DevServer(0, PATH, DevServer.webappDirectory(), base);
		server.start();
	}

	/** a process of the servers in this JVM, with a new folder for what it keeps, so each test starts with none */
	private static void newManager() throws IOException {
		if (manager != null) {
			manager.close();
		}
		manager = new ServerManager(base.getChild("manager-" + System.nanoTime()), List.of(
				new ServerManager.ServerType("SampleServer", "SampleServer", "", SampleServer::new),
				new ServerManager.ServerType("IrcServer", "IrcServer", "", IrcServer::new)));
		access = new LocalManagerAccess(manager);
		server.getContext().getServletContext().setAttribute(ManagerAccess.ATTRIBUTE, access);
	}

	@AfterAll
	static void stop() throws Exception {
		if (manager != null) {
			manager.close();
		}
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

	@BeforeEach
	void theListTheListenerMade() throws IOException {
		newManager();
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
		assertEquals(2, page.body().split("<select", -1).length - 1, "two drop downs: the server to install, and the kind of user registry");
		assertTrue(page.body().contains("id=\"server\""));
		assertTrue(page.body().contains("id=\"registryType\""));
	}

	@Test
	void theLookAndTheLogoAreServed() throws Exception {
		assertEquals(200, get("/parley-look/look.css").statusCode());
		assertEquals(200, get("/parley-look/look.js").statusCode());
		assertEquals(200, get("/brand/parley-icon-48.png").statusCode());
		assertEquals(404, get("/brand/not-a-brand-file.png").statusCode());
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

	@Test
	void theServerTypesAreTheOnesTheProcessHas() throws Exception {
		JsonNode servers = JSON.readTree(get("/api/servers").body()).get("servers");
		java.util.Set<String> ids = new java.util.HashSet<>();
		for (JsonNode t : servers) {
			ids.add(t.get("id").asText());
		}
		assertEquals(java.util.Set.of("SampleServer", "IrcServer"), ids);
		// a type the process does not have is not known to the admin, whatever is on its class path
		assertEquals(404, get("/api/servers/MqttServer").statusCode());
	}

	@Test
	void anInstalledServerIsInTheProcessAndIsStartedAndStoppedFromThePage() throws Exception {
		String key = settingEnding(".port").get("key").asText();
		String first = String.valueOf(freePort());
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{\"" + key + "\":\"" + first + "\"}}"));
		// the process has it, with the settings the admin sent
		assertEquals("first", manager.setup(id).getName());
		assertEquals(first, manager.settings(id).get(key));
		assertEquals("STOPPED", JSON.readTree(get("/api/setups").body()).get("setups").get(0).get("state").asText());
		assertEquals("STOPPED", JSON.readTree(get("/api/setups/" + id).body()).get("state").get("state").asText());

		Response started = send("POST", "/api/setups/" + id + "/start", "");
		assertEquals(200, started.statusCode(), started.body());
		JsonNode state = JSON.readTree(started.body()).get("state");
		assertEquals("RUNNING", state.get("state").asText());
		assertEquals(1, state.get("listeners").size());
		assertTrue(state.get("listeners").get(0).get("open").asBoolean());

		// a new value for a running server waits for a restart, and says so
		String other = String.valueOf(freePort());
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"first\",\"settings\":{\"" + key + "\":\"" + other + "\"}}").statusCode());
		JsonNode running = JSON.readTree(get("/api/setups/" + id).body()).get("state");
		assertEquals("RUNNING", running.get("state").asText());
		assertTrue(running.get("restartNeeded").asBoolean());
		assertTrue(JSON.readTree(get("/api/setups").body()).get("setups").get(0).get("restartNeeded").asBoolean());

		// it can't be deleted while it runs
		Response refused = send("DELETE", "/api/setups/" + id, "");
		assertEquals(409, refused.statusCode(), refused.body());
		assertEquals(200, get("/api/setups/" + id).statusCode(), "it is still installed");

		Response restarted = send("POST", "/api/setups/" + id + "/restart", "");
		assertEquals(200, restarted.statusCode(), restarted.body());
		JsonNode again = JSON.readTree(restarted.body()).get("state");
		assertFalse(again.get("restartNeeded").asBoolean());
		assertEquals(Integer.parseInt(other), again.get("listeners").get(0).get("port").asInt());

		assertEquals(200, send("POST", "/api/setups/" + id + "/stop", "").statusCode());
		assertEquals("STOPPED", JSON.readTree(get("/api/setups/" + id).body()).get("state").get("state").asText());
		assertEquals(404, send("POST", "/api/setups/" + id + "/explode", "").statusCode());
		assertEquals(404, send("POST", "/api/setups/none/start", "").statusCode());

		assertEquals(204, send("DELETE", "/api/setups/" + id, "").statusCode());
		assertEquals(0, manager.setups().size(), "the process let it go too");
	}

	private static int freePort() throws IOException {
		try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
			return s.getLocalPort();
		}
	}

	@Test
	void aServerThatIsOffIsNotStartedAndOnLetsItStartAgain() throws Exception {
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{}}"));
		JsonNode off = JSON.readTree(send("POST", "/api/setups/" + id + "/off", "").body()).get("state");
		assertEquals("OFF", off.get("state").asText());
		assertFalse(off.get("on").asBoolean());
		Response refused = send("POST", "/api/setups/" + id + "/start", "");
		assertEquals(409, refused.statusCode(), refused.body());
		assertTrue(JSON.readTree(refused.body()).get("message").asText().contains("turned off"), refused.body());
		assertEquals(200, send("POST", "/api/setups/" + id + "/on", "").statusCode());
		assertEquals(200, send("POST", "/api/setups/" + id + "/start", "").statusCode());
		send("POST", "/api/setups/" + id + "/stop", "");
	}

	@Test
	void aServerThatCanNotStartSaysWhy() throws Exception {
		String key = settingEnding(".port").get("key").asText();
		try (java.net.ServerSocket taken = new java.net.ServerSocket(0)) {
			String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{\"" + key + "\":\"" + taken.getLocalPort() + "\"}}"));
			Response r = send("POST", "/api/setups/" + id + "/start", "");
			assertEquals(409, r.statusCode(), r.body());
			JsonNode body = JSON.readTree(r.body());
			assertFalse(body.get("message").asText().isEmpty());
			assertEquals("FAILED", body.get("state").get("state").asText());
			assertFalse(body.get("state").get("error").asText().isEmpty());
		}
	}

	@Test
	void whatAGroupSharesIsSentToItsRunningMembersAsSettingsToApplyAtRestart() throws Exception {
		String group = idOf(send("POST", "/api/groups", "{\"name\":\"Suite\"}"));
		String a = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{}}"));
		String key = settingEnding(".port").get("key").asText();
		String data = keyOf("SampleServer", ".dataStore");
		assertEquals(java.util.Map.of(data, manager.dataFolder(a)), manager.settings(a), "only the data store the process gives");
		assertEquals(200, send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"port\":\"7010\"}}").statusCode());
		assertEquals(java.util.Map.of(key, "7010", data, manager.dataFolder(a)), manager.settings(a), "the member has the group's value merged in");
		// what the process refuses is not saved: no value of the group is kept
		manager.start(a);
		Response bad = send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"port\":\"x\"}}");
		assertEquals(422, bad.statusCode());
		assertEquals("7010", JSON.readTree(get("/api/groups/" + group).body()).get("values").get("port").asText());
		manager.stop(a);
	}

	/** the full name of a setting of a type of server, found by what the server says */
	private String keyOf(String type, String end) throws Exception {
		for (JsonNode s : JSON.readTree(get("/api/servers/" + type).body()).get("settings")) {
			if (s.get("key").asText().endsWith(end)) {
				return s.get("key").asText();
			}
		}
		throw new AssertionError(type + " has no setting that ends with " + end);
	}

	@Test
	void aServerGetsTheProcessesFolderAsItsDataStoreForItWhenThePersonGaveNone() throws Exception {
		String data = keyOf("SampleServer", ".dataStore");
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"keeps\",\"settings\":{}}"));
		assertEquals(manager.dataFolder(id), manager.settings(id).get(data), "the process's folder is plugged in");
		// the admin keeps only what the person gave
		SetupStore store = (SetupStore) server.getContext().getServletContext().getAttribute(SetupStore.ATTRIBUTE);
		assertFalse(store.get(id).getValues().containsKey(data));
		assertEquals(200, send("POST", "/api/setups/" + id + "/start", "").statusCode());
		assertEquals("RUNNING", manager.setup(id).getState());
		assertTrue(new java.io.File(manager.dataFolder(id)).isDirectory(), "the process made it when the server started");
		manager.stop(id);
	}

	@Test
	void aDataStoreThePersonGaveIsNotReplaced() throws Exception {
		String data = keyOf("SampleServer", ".dataStore");
		java.io.File mine = java.nio.file.Files.createTempDirectory(new java.io.File(base.getAbsolutePath()).toPath(), "mine").toFile();
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"mine\",\"settings\":{\""
				+ data + "\":\"" + mine.getAbsolutePath().replace("\\", "\\\\") + "\"}}"));
		assertEquals(mine.getAbsolutePath(), manager.settings(id).get(data));
		assertEquals(200, send("POST", "/api/setups/" + id + "/start", "").statusCode());
		assertFalse(new java.io.File(manager.dataFolder(id)).exists(), "the process's folder is not made");
		manager.stop(id);
	}

	@Test
	void aServerThePersonSavedBeforeItHadADataStoreGetsOneWhenItStarts() throws Exception {
		// the process has the set-up as the admin first sent it, with no data store
		String data = keyOf("SampleServer", ".dataStore");
		String port = keyOf("SampleServer", ".port");
		SetupStore store = (SetupStore) server.getContext().getServletContext().getAttribute(SetupStore.ATTRIBUTE);
		Setup old = store.create("SampleServer", "old", java.util.Map.of());
		manager.create(old.getId(), "SampleServer", "old", java.util.Map.of(port, "0"));
		assertFalse(manager.settings(old.getId()).containsKey(data));
		Response started = send("POST", "/api/setups/" + old.getId() + "/start", "");
		assertEquals(200, started.statusCode(), started.body());
		assertEquals(manager.dataFolder(old.getId()), manager.settings(old.getId()).get(data));
		assertEquals("RUNNING", manager.setup(old.getId()).getState());
		manager.stop(old.getId());
	}

	@Test
	void aServerInstalledBeforeTheProcessHadItIsSentWhenItIsUsed() throws Exception {
		// as set up by an earlier version of the admin: kept here, unknown to the process
		SetupStore store = (SetupStore) server.getContext().getServletContext().getAttribute(SetupStore.ATTRIBUTE);
		Setup old = store.create("SampleServer", "old", java.util.Map.of());
		assertEquals(0, manager.setups().size());
		assertTrue(JSON.readTree(get("/api/setups/" + old.getId()).body()).get("state").isNull(), "the process does not know it yet");
		assertEquals(200, send("POST", "/api/setups/" + old.getId() + "/start", "").statusCode());
		assertEquals("RUNNING", manager.setup(old.getId()).getState());
		manager.stop(old.getId());
	}

	@Test
	void withoutTheProcessWhatIsInstalledIsListedButNothingElseCanBeDone() throws Exception {
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{}}"));
		access.gone = true;
		try {
			JsonNode list = JSON.readTree(get("/api/setups").body()).get("setups");
			assertEquals(1, list.size());
			assertFalse(list.get(0).has("state"), "no state is claimed");
			JsonNode one = JSON.readTree(get("/api/setups/" + id).body());
			assertTrue(one.get("server").isNull());
			assertTrue(one.get("unavailable").asText().contains("can't be reached"), one.toString());
			assertEquals(503, get("/api/servers").statusCode());
			assertEquals(503, send("POST", "/api/setups/" + id + "/start", "").statusCode());
			assertEquals(503, send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"x\",\"settings\":{}}").statusCode());
			assertEquals(503, send("PUT", "/api/setups/" + id, "{\"name\":\"x\",\"settings\":{}}").statusCode());
			assertEquals(503, send("DELETE", "/api/setups/" + id, "").statusCode());
			assertEquals(1, JSON.readTree(get("/api/setups").body()).get("setups").size(), "nothing was lost");
			JsonNode status = JSON.readTree(get("/api/manager").body());
			assertFalse(status.get("signedIn").asBoolean());
			assertEquals(503, status.get("status").asInt());
			// groups, and what is in them, are still the admin's own
			assertEquals(201, send("POST", "/api/groups", "{\"name\":\"G\"}").statusCode());
		} finally {
			access.gone = false;
		}
	}

	@Test
	void theApiNeedsASignInAndSaysSo() throws Exception {
		access.signedIn = false;
		try {
			Response r = get("/api/servers");
			assertEquals(401, r.statusCode());
			assertTrue(JSON.readTree(r.body()).get("message").asText().contains("Sign in"));
			assertFalse(JSON.readTree(get("/api/manager").body()).get("signedIn").asBoolean());
			assertEquals(401, send("POST", "/api/manager/signin", "{\"user\":\"admin\",\"password\":\"wrong\"}").statusCode());
			assertEquals(200, send("POST", "/api/manager/signin", "{\"user\":\"admin\",\"password\":\"secret\"}").statusCode());
			assertEquals(200, get("/api/servers").statusCode());
			assertTrue(JSON.readTree(get("/api/manager").body()).get("signedIn").asBoolean());
			assertEquals(200, send("POST", "/api/manager/signout", "").statusCode());
			assertEquals(401, get("/api/servers").statusCode());
		} finally {
			access.signedIn = true;
		}
	}

	// ------------------------------------------------------------------ first administrator, data store and users

	private static String settingsFileName() {
		return "settings-" + System.nanoTime() + ".properties";
	}

	/** an admin with nothing chosen yet, its settings file in a folder of its own */
	private AdminSettings noDataStore() throws IOException {
		return noDataStore(base.getChild("admin-" + System.nanoTime()));
	}

	private AdminSettings noDataStore(FileSource folder) throws IOException {
		AdminSettings s = new AdminSettings(folder.getChild(settingsFileName()));
		s.setPermittedRoots(java.util.List.of(base.getAbsolutePath()));
		server.getContext().getServletContext().setAttribute(AdminSettings.ATTRIBUTE, s);
		server.getContext().getServletContext().removeAttribute(SetupStore.ATTRIBUTE);
		return s;
	}

	@Test
	void aProcessWithNoAdministratorOffersToMakeTheFirstOne() throws Exception {
		access.signedIn = false;
		access.noAdministrator = true;
		JsonNode status = JSON.readTree(get("/api/manager").body());
		assertFalse(status.get("signedIn").asBoolean());
		assertTrue(status.get("firstAdministrator").asBoolean());

		assertEquals(401, send("POST", "/api/manager/first-administrator", "{\"user\":\"\",\"password\":\"\"}").statusCode(), "a name and password are needed");
		assertEquals(200, send("POST", "/api/manager/first-administrator", "{\"user\":\"alice\",\"password\":\"pw\"}").statusCode());
		status = JSON.readTree(get("/api/manager").body());
		assertTrue(status.get("signedIn").asBoolean());
		// it works once
		access.signedIn = false;
		assertFalse(JSON.readTree(get("/api/manager").body()).get("firstAdministrator").asBoolean());
		assertEquals(401, send("POST", "/api/manager/first-administrator", "{\"user\":\"mallory\",\"password\":\"pw\"}").statusCode());
	}

	@Test
	void withNoDataStoreChosenWhatIsInstalledAsksForOneUntilItIsGiven() throws Exception {
		AdminSettings settings = noDataStore();
		Response r = get("/api/setups");
		assertEquals(409, r.statusCode());
		assertFalse(JSON.readTree(r.body()).get("dataStore").asBoolean());
		assertEquals(409, send("POST", "/api/groups", "{\"name\":\"G\"}").statusCode());

		JsonNode status = JSON.readTree(get("/api/manager").body());
		assertTrue(status.get("signedIn").asBoolean());
		assertFalse(status.get("dataStoreChosen").asBoolean());
		assertTrue(status.get("suggestedDataStore").asText().endsWith("data"), status.toString());

		assertEquals(422, send("POST", "/api/manager/data-store", "{\"url\":\"\"}").statusCode());
		String where = base.getChild("chosen-" + System.nanoTime()).getAbsolutePath().replace("\\", "/");
		assertEquals(200, send("POST", "/api/manager/data-store", "{\"url\":\"" + where + "\"}").statusCode());
		assertTrue(settings.isConfigured());
		assertTrue(JSON.readTree(get("/api/manager").body()).get("dataStoreChosen").asBoolean());

		assertEquals(200, get("/api/setups").statusCode());
		assertEquals(201, send("POST", "/api/groups", "{\"name\":\"G\"}").statusCode());
		assertTrue(base.getChild(new java.io.File(where).getName()).getChild(SetupStore.GROUPS).exists(), "what is installed is kept in the data store");

		// changing it copies what is installed to the new place and leaves the old one alone
		assertEquals(200, send("POST", "/api/manager/data-store", "{\"url\":\"" + where + "-other\"}").statusCode());
		assertTrue(settings.getDataStore().endsWith("-other"));
		assertTrue(base.getChild(new java.io.File(where).getName() + "-other").getChild(SetupStore.GROUPS).exists(), "copied");
		assertTrue(base.getChild(new java.io.File(where).getName()).getChild(SetupStore.GROUPS).exists(), "the old one is as it was");
		assertEquals(200, get("/api/setups").statusCode());
		// only an administrator of the primary domain may; and a place outside the allowed folders is refused
		access.primaryDomainAdministrator = false;
		assertEquals(403, send("POST", "/api/manager/data-store", "{\"url\":\"" + where + "-third\"}").statusCode());
		access.primaryDomainAdministrator = true;
		Response outside = send("POST", "/api/manager/data-store", "{\"url\":\"/etc/parley-not-allowed\"}");
		assertEquals(422, outside.statusCode());
		assertTrue(outside.body().contains("not allowed"), outside.body());
	}

	@Test
	void theProcessIsToldToReadTheDataStoreAgainAndAUsersRegistryInItSignsThePersonOut() throws Exception {
		noDataStore();
		String where = base.getChild("moved-" + System.nanoTime()).getAbsolutePath().replace("\\", "/");
		// a process that is told only as it starts: nothing moves, the person stays signed in
		Response r = send("POST", "/api/manager/data-store", "{\"url\":\"" + where + "\"}");
		assertEquals(200, r.statusCode());
		assertEquals(1, access.reloads);
		JsonNode out = JSON.readTree(r.body());
		assertFalse(out.get("processMoved").asBoolean());
		assertFalse(out.has("signedOut"));
		assertTrue(JSON.readTree(get("/api/manager").body()).get("signedIn").asBoolean());

		// a process that moves, and finds a different registry in the data store: the person signs in again
		noDataStore();
		access.reloadMoves = true;
		access.registryTypeOnReload = "us.bringardner.parley.net.server.FileUserRegistry";
		r = send("POST", "/api/manager/data-store", "{\"url\":\"" + where + "-two\"}");
		assertEquals(200, r.statusCode());
		out = JSON.readTree(r.body());
		assertTrue(out.get("processMoved").asBoolean());
		assertTrue(out.get("signedOut").asBoolean());
		assertFalse(JSON.readTree(get("/api/manager").body()).get("signedIn").asBoolean());
	}

	@Test
	void aProcessThatIsNotThereIsSaidSoAndOnlyStartedWhereNoSystemServiceIsMeantTo() throws Exception {
		int dead;
		try (java.net.ServerSocket s = new java.net.ServerSocket(0)) {
			dead = s.getLocalPort();
		}
		jakarta.servlet.ServletContext context = server.getContext().getServletContext();
		try {
			context.setAttribute(ManagerAccess.ATTRIBUTE, new JmxManagerAccess(dead));
			// a system service starts it on this machine: the page says so, offers no Start, and refuses to start one
			context.setAttribute(ManagerLauncher.ATTRIBUTE, new ManagerLauncher(dead, "x", true, List.of()));
			JsonNode status = JSON.readTree(get("/api/manager").body());
			assertFalse(status.get("signedIn").asBoolean());
			assertFalse(status.get("reachable").asBoolean());
			assertFalse(status.get("canStart").asBoolean());
			assertFalse(status.get("firstAdministrator").asBoolean());
			assertTrue(status.get("message").asText().contains("not running"), status.toString());
			Response start = send("POST", "/api/manager/start", "{}");
			assertEquals(409, start.statusCode());
			assertTrue(start.body().contains("system service"), start.body());

			// nothing is meant to start it and nothing can be run from: it is not there, and the page offers to start it
			context.setAttribute(ManagerLauncher.ATTRIBUTE, new ManagerLauncher(dead, "x", false, List.of()));
			Response again = send("POST", "/api/manager/start", "{}");
			assertEquals(503, again.statusCode(), "there is nothing to run it from");
		} finally {
			context.removeAttribute(ManagerLauncher.ATTRIBUTE);
		}
	}

	@Test
	void whoStartedTheProcessAndWhereItKeepsItsFilesAreSaidToAPersonSignedIn() throws Exception {
		JsonNode status = JSON.readTree(get("/api/manager").body());
		assertTrue(status.get("signedIn").asBoolean());
		assertEquals("system", status.get("startedBy").asText());
		assertTrue(status.has("managerFolder"));
	}

	@Test
	void aDataStoreChosenBeforeIsOpenedWhenItIsFirstUsed() throws Exception {
		AdminSettings settings = noDataStore();
		String where = base.getChild("kept-" + System.nanoTime()).getAbsolutePath().replace("\\", "/");
		settings.configure(where, null);
		// the application started with the file already there: nothing was opened yet
		assertEquals(200, get("/api/setups").statusCode());
		assertTrue(JSON.readTree(get("/api/manager").body()).get("dataStoreChosen").asBoolean());
	}

	@Test
	void onlySomeoneSignedInChoosesTheDataStore() throws Exception {
		noDataStore();
		access.signedIn = false;
		assertEquals(401, send("POST", "/api/manager/data-store", "{\"url\":\"" + base.getAbsolutePath().replace("\\", "/") + "/x\"}").statusCode());
	}

	@Test
	void theProcessUsersAreSeenAddedChangedAndRemoved() throws Exception {
		FileSource dir = base.getChild("users-" + System.nanoTime());
		dir.mkdirs();
		FileSource file = dir.getChild("users.txt");
		try (java.io.OutputStream out = file.getOutputStream()) {
			out.write("admin , secret-pw , admin\n".getBytes(StandardCharsets.UTF_8));
		}
		us.bringardner.parley.net.server.FileUserRegistry registry = new us.bringardner.parley.net.server.FileUserRegistry();
		registry.initialize(file);
		try {
			manager.setUserRegistry(registry);
			assertTrue(JSON.readTree(get("/api/manager").body()).get("usersChangeable").asBoolean());
			JsonNode users = JSON.readTree(get("/api/users").body()).get("users");
			assertEquals(1, users.size());
			assertEquals("admin", users.get(0).get("name").asText());
			assertTrue(users.get(0).get("administrator").asBoolean());

			assertEquals(201, send("POST", "/api/users", "{\"name\":\"bob\",\"password\":\"bobs-pw\",\"administrator\":false}").statusCode());
			assertEquals(422, send("POST", "/api/users", "{\"name\":\"bob\",\"password\":\"again\"}").statusCode(), "a name is taken");
			assertEquals(422, send("POST", "/api/users", "{\"name\":\"carol\",\"password\":\"\"}").statusCode(), "a password is needed");
			users = JSON.readTree(get("/api/users").body()).get("users");
			assertEquals(2, users.size());
			assertFalse(users.get(1).get("administrator").asBoolean());

			assertEquals(200, send("PUT", "/api/users/bob", "{\"password\":\"new-pw\"}").statusCode());
			assertEquals(422, send("PUT", "/api/users/nobody", "{\"password\":\"x\"}").statusCode());
			assertEquals(204, send("DELETE", "/api/users/bob", "").statusCode());
			Response last = send("DELETE", "/api/users/admin", "");
			assertEquals(422, last.statusCode(), "the last administrator stays");
			assertTrue(JSON.readTree(last.body()).get("message").asText().contains("last administrator"));
			assertFalse(Files.readString(java.nio.file.Path.of(file.getAbsolutePath())).contains("new-pw"), "no password is kept as typed");
		} finally {
			manager.setUserRegistry(null);
			registry.close();
		}
	}

	@Test
	void aProcessWhoseUsersCantBeChangedSaysSo() throws Exception {
		assertFalse(JSON.readTree(get("/api/manager").body()).get("usersChangeable").asBoolean());
		assertEquals(409, get("/api/users").statusCode());
		assertEquals(409, send("POST", "/api/users", "{\"name\":\"bob\",\"password\":\"x\"}").statusCode());
	}

	@Test
	void theKindsOfUserRegistryAreListedDescribedAndChecked() throws Exception {
		JsonNode types = JSON.readTree(get("/api/registries").body()).get("types");
		String file = "us.bringardner.parley.net.server.FileUserRegistry";
		boolean found = false;
		for (JsonNode t : types) {
			found |= t.get("id").asText().equals(file);
		}
		assertTrue(found, types.toString());
		JsonNode settings = JSON.readTree(get("/api/registries/" + file).body()).get("settings");
		assertEquals("parley.iam.registry.file", settings.get(0).get("key").asText());
		assertTrue(settings.get(0).get("required").asBoolean());
		assertEquals(404, get("/api/registries/no.such.Registry").statusCode());
		String where = base.getChild("users-" + System.nanoTime()).getAbsolutePath().replace("\\", "/");
		Response exists = send("POST", "/api/registries/" + file + "/exists", "{\"settings\":{\"parley.iam.registry.file\":\"" + where + "\"}}");
		assertEquals(200, exists.statusCode());
		assertFalse(JSON.readTree(exists.body()).get("exists").asBoolean());
		// only an administrator of the primary domain makes one
		access.primaryDomainAdministrator = false;
		assertEquals(403, send("POST", "/api/registries/" + file + "/create",
				"{\"settings\":{\"parley.iam.registry.file\":\"" + where + "\"},\"admin\":\"x@y.org\",\"password\":\"pw\"}").statusCode());
		access.primaryDomainAdministrator = true;
	}

	@Test
	void whoIsSignedInAndWhetherARegistryWasChosenIsSaid() throws Exception {
		JsonNode status = JSON.readTree(get("/api/manager").body());
		assertTrue(status.get("registryChosen").asBoolean());
		assertEquals("alice@example.com", status.get("signedInAs").asText());
		assertTrue(status.get("primaryDomainAdministrator").asBoolean());
		access.registryChosen = false;
		try {
			assertFalse(JSON.readTree(get("/api/manager").body()).get("registryChosen").asBoolean());
		} finally {
			access.registryChosen = true;
		}
	}
}
