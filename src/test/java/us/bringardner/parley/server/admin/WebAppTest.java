package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.Socket;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import us.bringardner.parley.server.admin.web.AdminFiles;
import us.bringardner.parley.server.admin.web.AdminUsers;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceFactory;
import us.bringardner.parley.irc.server.IrcServer;
import us.bringardner.parley.net.server.ServerManager;

/** The web application in an embedded Tomcat: the page, the look and the logo it uses, and the list of servers. */
@Tag("smoke")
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
		manager = new ServerManager(base.getChild("deployed-store").getChild("manager-" + System.nanoTime()), List.of(
				new ServerManager.ServerType("SampleServer", "SampleServer", "", SampleServer::new),
				new ServerManager.ServerType("IrcServer", "IrcServer", "", IrcServer::new),
				new ServerManager.ServerType("Producer", "Producer", "", RequestServers.Producer::new),
				new ServerManager.ServerType("Consumer", "Consumer", "", RequestServers.Consumer::new)));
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

	/** the session cookie and token, as a browser and the page keep them */
	private String cookie;
	private String csrf;

	private void keep(HttpURLConnection c) {
		String set = c.getHeaderField("Set-Cookie");
		if (set != null && set.startsWith("JSESSIONID=")) {
			cookie = set.substring(0, set.indexOf(';'));
		}
		String token = c.getHeaderField("X-Admin-Csrf");
		if (token != null) {
			csrf = token;
		}
	}

	private Response get(String path) throws Exception {
		HttpURLConnection c = (HttpURLConnection) new URL("http://localhost:" + server.getPort() + PATH + path).openConnection();
		try {
			if (cookie != null) {
				c.setRequestProperty("Cookie", cookie);
			}
			int status = c.getResponseCode();
			keep(c);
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
		// each test starts with nothing installed, and with the values a deployer gives
		server.getContext().getServletContext().setAttribute(SetupStore.ATTRIBUTE,
				new SetupStore(base.getChild("installed-" + System.nanoTime())));
		server.getContext().getServletContext().setAttribute(DeploySettings.ATTRIBUTE, deployed());
	}

	private static final String REGISTRY_FILE = "/etc/parley/users.txt";

	/** what a deployer would give: a data store and a user registry */
	private static DeploySettings deployed() throws IOException {
		return new DeploySettings(base.getChild("deployed-store").getAbsolutePath(), Map.of(DeploySettings.REGISTRY,
				"us.bringardner.parley.net.server.FileUserRegistry", DeploySettings.REGISTRY + ".file", REGISTRY_FILE));
	}

	private Response send(String method, String path, String json) throws Exception {
		if (csrf == null) {
			get("/api/groups");
		}
		HttpURLConnection c = (HttpURLConnection) new URL("http://localhost:" + server.getPort() + PATH + path).openConnection();
		try {
			c.setRequestMethod(method);
			c.setDoOutput(true);
			c.setRequestProperty("Content-Type", "application/json");
			c.setRequestProperty("X-Admin-Web", "1");
			if (csrf != null) {
				c.setRequestProperty("X-Admin-Csrf", csrf);
			}
			if (cookie != null) {
				c.setRequestProperty("Cookie", cookie);
			}
			try (java.io.OutputStream out = c.getOutputStream()) {
				out.write(json.getBytes(StandardCharsets.UTF_8));
			}
			int status = c.getResponseCode();
			keep(c);
			try (InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream()) {
				String body = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
				return new Response(status, body, c.getHeaderFields());
			}
		} finally {
			c.disconnect();
		}
	}

	/** an installed and running server of one of the request types */
	private String running(String type, String name) throws Exception {
		String key = keyOf(type, ".port");
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"" + type + "\",\"name\":\"" + name + "\",\"settings\":{\""
				+ keyOf(type, ".dataStore") + "\":\"sample\",\"" + key + "\":\"" + freePort() + "\"}}"));
		assertEquals(200, send("POST", "/api/setups/" + id + "/start", "").statusCode());
		return id;
	}

	private JsonNode requests() throws Exception {
		return JSON.readTree(get("/api/requests").body());
	}

	@Test
	void anAdminRequestGoesFromItsProducerToAConsumerAndCanBeHidden() throws Exception {
		RequestServers.CONSUMED.clear();
		String producer = running("Producer", "mail");
		try {
			JsonNode alone = requests().get("requests");
			assertEquals(2, alone.size());
			assertEquals(0, alone.get(0).get("consumers").size(), "nothing consumes it yet");
			Response none = send("POST", "/api/requests/add", "{\"from\":\"" + producer + "\",\"id\":\"record 1\"}");
			assertEquals(409, none.statusCode(), none.body());

			String consumer = running("Consumer", "dns");
			try {
				JsonNode record = requests().get("requests").get(0);
				assertEquals("mail", record.get("fromName").asText());
				assertEquals("dns", record.get("consumers").get(0).get("name").asText());

				// hidden: out of the list and into the other one, and it can come back
				String note = "{\"from\":\"" + producer + "\",\"id\":\"by hand\"}";
				assertEquals(200, send("POST", "/api/requests/hide", note).statusCode());
				assertEquals(1, requests().get("requests").size());
				assertEquals("Register this fingerprint", requests().get("hidden").get(0).get("summary").asText());
				assertEquals(200, send("POST", "/api/requests/unhide", note).statusCode());
				assertEquals(0, requests().get("hidden").size());

				// a second server handing over the same requests adds its name to them, not more of them
				String twin = running("Producer", "mail2");
				try {
					assertEquals(2, requests().get("requests").size());
					assertEquals("mail, mail2", requests().get("requests").get(0).get("fromName").asText());
					assertEquals(200, send("POST", "/api/requests/hide", note).statusCode());
					assertEquals(1, requests().get("requests").size());
					assertEquals(1, requests().get("hidden").size());
					assertEquals(200, send("POST", "/api/requests/unhide", note).statusCode());
				} finally {
					send("POST", "/api/setups/" + twin + "/stop", "");
				}

				// the details are the producer's, whatever the page sends
				Response added = send("POST", "/api/requests/add",
						"{\"from\":\"" + producer + "\",\"id\":\"record 1\",\"details\":\"other\"}");
				assertEquals(200, added.statusCode(), added.body());
				assertEquals(List.of("test.record mx1._domainkey TXT x"), RequestServers.CONSUMED);
				assertEquals(1, requests().get("requests").size(), "the producer saw it was done");
				assertEquals(409, send("POST", "/api/requests/add",
						"{\"from\":\"" + producer + "\",\"id\":\"record 1\"}").statusCode());
				assertEquals(404, send("POST", "/api/requests/hide", "{\"from\":\"none\",\"id\":\"x\"}").statusCode());
			} finally {
				send("POST", "/api/setups/" + consumer + "/stop", "");
			}
		} finally {
			send("POST", "/api/setups/" + producer + "/stop", "");
		}
	}

	/** Until its producer sees that it is done, an added request says to whom it was given and when */
	@Test
	void anAddedRequestSaysSoUntilItsProducerSeesIt() throws Exception {
		RequestServers.CONSUMED.clear();
		RequestServers.notSeen = true;
		String producer = running("Producer", "mail");
		String twin = running("Producer", "mail2");
		String consumer = running("Consumer", "dns");
		try {
			assertFalse(requests().get("requests").get(0).has("added"));
			long before = System.currentTimeMillis();
			assertEquals(200, send("POST", "/api/requests/add",
					"{\"from\":\"" + producer + "\",\"id\":\"record 1\"}").statusCode());
			JsonNode added = requests().get("requests").get(0).get("added");
			assertEquals("dns", added.get("to").asText());
			assertTrue(added.get("at").asLong() >= before);
			assertFalse(requests().get("requests").get(1).has("added"), "only the one that was added");
			// the servers that hand over the same request were all answered
			send("POST", "/api/setups/" + producer + "/stop", "");
			assertEquals("dns", requests().get("requests").get(0).get("added").get("to").asText());
			RequestServers.notSeen = false;
			assertEquals(1, requests().get("requests").size(), "seen: it is gone");
		} finally {
			RequestServers.notSeen = false;
			send("POST", "/api/setups/" + consumer + "/stop", "");
			send("POST", "/api/setups/" + twin + "/stop", "");
			send("POST", "/api/setups/" + producer + "/stop", "");
		}
	}

	/** A change is taken only from this application's page, with the session's token */
	@Test
	void aForgedChangeIsRefused() throws Exception {
		get("/api/groups");
		String body = "{\"name\":\"Forged\"}";
		String origin = "http://localhost:" + server.getPort();
		assertEquals(403, post(body, null, csrf, null), "no header, as another site's form");
		assertEquals(403, post(body, "1", null, null), "no token");
		assertEquals(403, post(body, "1", "wrong", null), "another token");
		assertEquals(403, post(body, "1", csrf, "http://evil.example"), "another site");
		assertEquals(0, JSON.readTree(get("/api/groups").body()).get("groups").size(), get("/api/groups").body());
		assertEquals(201, post(body, "1", csrf, origin), "this page");
	}

	/** a POST of a group with these headers, written by hand: HttpURLConnection won't send an Origin */
	private int post(String body, String web, String token, String origin) throws Exception {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		StringBuilder head = new StringBuilder("POST " + PATH + "/api/groups HTTP/1.1\r\n")
				.append("Host: localhost:" + server.getPort() + "\r\nConnection: close\r\nContent-Type: text/plain\r\n")
				.append("Content-Length: " + bytes.length + "\r\nCookie: " + cookie + "\r\n");
		if (web != null) {
			head.append("X-Admin-Web: " + web + "\r\n");
		}
		if (token != null) {
			head.append("X-Admin-Csrf: " + token + "\r\n");
		}
		if (origin != null) {
			head.append("Origin: " + origin + "\r\n");
		}
		try (Socket socket = new Socket("localhost", server.getPort())) {
			socket.setSoTimeout(30_000);
			socket.getOutputStream().write(head.append("\r\n").toString().getBytes(StandardCharsets.US_ASCII));
			socket.getOutputStream().write(bytes);
			String answer = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			return Integer.parseInt(answer.split(" ", 3)[1]);
		}
	}

	/** Decision (Dec 18 2026, T262): no two groups, and no two installed servers, have the same name */
	@Test
	void aGroupOrAServerCannotTakeANameAnotherHas() throws Exception {
		String mail = idOf(send("POST", "/api/groups", "{\"name\":\"Mail\"}"));
		String other = idOf(send("POST", "/api/groups", "{\"name\":\"Other\"}"));

		Response dup = send("POST", "/api/groups", "{\"name\":\"  mail \"}");
		assertEquals(422, dup.statusCode(), "case and spaces at the ends do not make a name different: " + dup.body());
		assertEquals("name", JSON.readTree(dup.body()).get("problems").get(0).get("key").asText());
		assertEquals(2, JSON.readTree(get("/api/groups").body()).get("groups").size(), "no group was made");

		assertEquals(422, send("PUT", "/api/groups/" + other, "{\"name\":\"MAIL\"}").statusCode(), "a rename to a taken name");
		assertEquals(200, send("PUT", "/api/groups/" + mail, "{\"name\":\"Mail\"}").statusCode(), "a group keeps its own name");
		assertEquals(200, send("PUT", "/api/groups/" + mail, "{\"name\":\"Mail suite\"}").statusCode());
		assertEquals(201, send("POST", "/api/groups", "{\"name\":\"Mail\"}").statusCode(), "the old name is free again");

		String settings = "\"settings\":{\"" + ds() + "\":\"sample\"}";
		String first = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"irc\"," + settings + "}"));
		Response same = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"IRC\"," + settings + "}");
		assertEquals(422, same.statusCode(), same.body());
		assertEquals("name", JSON.readTree(same.body()).get("problems").get(0).get("key").asText());
		assertEquals(1, JSON.readTree(get("/api/setups").body()).get("setups").size(), "no server was installed");

		String second = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"ftp\"," + settings + "}"));
		assertEquals(422, send("PUT", "/api/setups/" + second, "{\"name\":\"Irc\"," + settings + "}").statusCode(), "a rename to a taken name");
		assertEquals(200, send("PUT", "/api/setups/" + first, "{\"name\":\"irc\"," + settings + "}").statusCode(), "a server keeps its own name");
	}

	private static final ObjectMapper JSON = new ObjectMapper();

	@Test
	void aRunningServersPageIsServedAndItsRequestsPassedOn() throws Exception {
		int port;
		try (java.net.ServerSocket free = new java.net.ServerSocket(0)) {
			port = free.getLocalPort();
		}
		String settings = "\"settings\":{\"parley.sample.port\":\"" + port + "\",\"parley.sample.dataStore\":\"page\"}";
		String key = new SampleServer().propertyName("port");
		settings = settings.replace("parley.sample.port", key)
				.replace("parley.sample.dataStore", new SampleServer().propertyName("dataStore"));
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"page\"," + settings + "}"));
		String web = "/api/setups/" + id + "/web";

		assertEquals(404, get(web + "/page.js").statusCode(), "not running");
		assertEquals(409, send("POST", web, "{\"method\":\"GET\",\"path\":\"/echo\"}").statusCode());

		assertEquals(200, send("POST", "/api/setups/" + id + "/start", "{}").statusCode());
		try {
			Response script = get(web + "/page.js");
			assertEquals(200, script.statusCode(), script.body());
			assertEquals("export function mount() {}", script.body());
			assertTrue(script.headers.get("Content-Type").get(0).startsWith("text/javascript"));
			assertEquals(404, get(web + "/page.css").statusCode());
			assertEquals(404, get(web + "/other.js").statusCode());

			Response r = send("POST", web, "{\"method\":\"POST\",\"path\":\"/echo\",\"body\":{\"a\":1}}");
			assertEquals(200, r.statusCode(), r.body());
			assertEquals(1, JSON.readTree(r.body()).get("body").get("a").asInt());
			assertEquals(400, send("POST", web, "{\"method\":\"GET\",\"path\":\"/x\"}").statusCode());
			Response no = send("POST", web, "{\"method\":\"GET\",\"path\":\"/no\"}");
			assertEquals(409, no.statusCode());
			assertEquals("not now", JSON.readTree(no.body()).get("message").asText());

			access.signedIn = false;
			assertEquals(401, get(web + "/page.js").statusCode());
			assertEquals(401, send("POST", web, "{\"method\":\"GET\",\"path\":\"/echo\"}").statusCode());
			access.signedIn = true;
		} finally {
			access.signedIn = true;
			send("POST", "/api/setups/" + id + "/stop", "{}");
		}
	}

	@Test
	void aVmNameIsKeptHereAndGivenToTheProcess() throws Exception {
		String settings = "\"settings\":{\"" + ds() + "\":\"sample\"}";
		Response bad = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"one\",\"vm\":\"two words\"," + settings + "}");
		assertEquals(422, bad.statusCode(), bad.body());
		assertEquals("vm", JSON.readTree(bad.body()).get("problems").get(0).get("key").asText());

		// a name is created on the Java page before a server can have it
		Response early = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"one\",\"vm\":\"mail\"," + settings + "}");
		assertEquals(422, early.statusCode(), early.body());
		assertEquals("vm", JSON.readTree(early.body()).get("problems").get(0).get("key").asText());
		assertEquals(200, send("PUT", "/api/java", "{\"vm\":\"mail\",\"java\":\"\",\"options\":\"\"}").statusCode());
		assertEquals("mail", JSON.readTree(get("/api/java").body()).get("vms").get(0).get("name").asText());

		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"one\",\"vm\":\"mail\"," + settings + "}"));
		assertEquals("one", JSON.readTree(get("/api/java").body()).get("vms").get(0).get("servers").get(0).asText());
		assertEquals(409, send("DELETE", "/api/java/mail", "").statusCode(), "a server uses it");
		assertEquals(200, send("PUT", "/api/java", "{\"vm\":\"spare\",\"java\":\"\",\"options\":\"\"}").statusCode());
		assertEquals(204, send("DELETE", "/api/java/spare", "").statusCode());
		assertEquals(404, send("DELETE", "/api/java/spare", "").statusCode());
		assertEquals("mail", manager.setup(id).getVmName());
		assertEquals("mail", JSON.readTree(get("/api/setups/" + id).body()).get("vm").asText());
		assertEquals("mail", JSON.readTree(get("/api/setups").body()).get("setups").get(0).get("vm").asText());

		// a change that says nothing about it leaves it
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"one\"," + settings + "}").statusCode());
		assertEquals("mail", manager.setup(id).getVmName());
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"one\",\"vm\":\"\"," + settings + "}").statusCode());
		assertEquals("", manager.setup(id).getVmName());
	}

	@Test
	void theJavaPageShowsAndKeepsWhichJavaAndOptions() throws Exception {
		assertEquals(200, send("PUT", "/api/java", "{\"vm\":\"mail\",\"java\":\"\",\"options\":\"\"}").statusCode());
		idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"one\",\"vm\":\"mail\",\"settings\":{\"" + ds() + "\":\"sample\"}}"));
		assertEquals(200, send("PUT", "/api/java", "{\"vm\":\"\",\"java\":\"\",\"options\":\"-Xmx256m\"}").statusCode());
		Response saved = send("PUT", "/api/java", "{\"vm\":\"mail\",\"java\":\"\",\"options\":\"-Xss1m\"}");
		assertEquals(200, saved.statusCode(), saved.body());
		JsonNode java = JSON.readTree(get("/api/java").body());
		assertEquals("-Xmx256m", java.get("options").asText());
		assertEquals("mail", java.get("vms").get(0).get("name").asText());
		assertTrue(java.get("vms").get(0).get("command").toString().contains("-Xss1m"), java.toString());

		Response refused = send("PUT", "/api/java", "{\"vm\":\"\",\"java\":\"/bin/sh\",\"options\":\"-javaagent:x.jar\"}");
		assertEquals(422, refused.statusCode(), refused.body());
		assertEquals(2, JSON.readTree(refused.body()).get("problems").size(), refused.body());
		assertEquals("-Xmx256m", JSON.readTree(get("/api/java").body()).get("options").asText(), "nothing was kept");

		JsonNode check = JSON.readTree(send("POST", "/api/java/check",
				"{\"java\":\"" + System.getProperty("java.home").replace("\\", "\\\\") + "\"}").body());
		assertTrue(check.get("ok").asBoolean(), check.toString());
	}

	@Test
	void theFileBrowserShowsTheJavaFoldersOnlyWhileAJavaIsBeingFound() throws Exception {
		JsonNode java = JSON.readTree(get("/api/java").body());
		JsonNode roots = JSON.readTree(get("/api/browse?for=java").body()).get("roots");
		assertEquals(java.get("javaFolders").size(), roots.size(), roots.toString());
		for (int i = 0; i < roots.size(); i++) {
			assertTrue(roots.get(i).get("readOnly").asBoolean(), roots.toString());
			assertEquals(java.get("javaFolders").get(i).asText(), roots.get(i).get("name").asText());
		}
		assertTrue(java.get("found").size() > 0, "the one running the test at least: " + java);
		JsonNode files = JSON.readTree(get("/api/browse").body()).get("roots");
		assertEquals(AdminFiles.FILES_NAME, files.get(0).get("name").asText());
	}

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

		Response made = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"Test, one\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"4321\"}}");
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

		Response changed = send("PUT", "/api/setups/" + id, "{\"name\":\"Renamed\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"4400\"}}");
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
		String id = JSON.readTree(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"d\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"" + dflt + "\"}}").body()).get("id").asText();
		JsonNode kept = JSON.readTree(get("/api/setups/" + id).body()).get("values");
		assertEquals(1, kept.size(), "only the data store, which is not the default");
		assertFalse(kept.has(key));
	}

	@Test
	void nothingIsInstalledWithSettingsTheServerRefuses() throws Exception {
		String key = settingEnding(".port").get("key").asText();
		Response r = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"x\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"abc\",\"nonsense\":\"1\"}}");
		assertEquals(422, r.statusCode());
		JsonNode problems = JSON.readTree(r.body()).get("problems");
		assertEquals(2, problems.size(), "the refused port and the setting the server does not have: " + r.body());
		assertEquals(0, JSON.readTree(get("/api/setups").body()).get("setups").size());
		assertEquals(422, send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"  \",\"settings\":{\"" + ds() + "\":\"sample\"}}").statusCode(), "a name is needed");
		assertEquals(404, send("POST", "/api/setups", "{\"kind\":\"NoSuchServer\",\"name\":\"x\",\"settings\":{\"" + ds() + "\":\"sample\"}}").statusCode());
		assertEquals(404, send("PUT", "/api/setups/not-there", "{\"name\":\"x\",\"settings\":{\"" + ds() + "\":\"sample\"}}").statusCode());
	}

	@Test
	void thePageHasTheLookAndOneDropDown() throws Exception {
		Response page = get("/");
		assertEquals(200, page.statusCode());
		assertTrue(page.body().contains("css/app.css"));
		assertFalse(page.body().contains("parley-look"), "the look is the one of Parley Mail Admin, in css/app.css");
		assertEquals(4, page.body().split("<select", -1).length - 1, "the drop downs: the theme, the server to install, and the two that filter the logs");
		assertTrue(page.body().contains("id=\"server\""));
		assertTrue(page.body().contains("id=\"theme\""));
		// the users, the user registry and the data store are not this page's to change
		assertFalse(page.body().contains("registryType"));
		assertFalse(page.body().contains("usersPage"));
		assertFalse(page.body().contains("dataStorePage"));
	}

	@Test
	void theLookAndTheLogoAreServed() throws Exception {
		assertEquals(200, get("/css/app.css").statusCode());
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
		JsonNode maxc = settingEnding(".maxConnections");
		String key = maxc.get("key").asText();
		String dflt = maxc.get("default").asText();

		String group = idOf(send("POST", "/api/groups", "{\"name\":\"Suite\"}"));
		assertEquals(422, send("POST", "/api/groups", "{\"name\":\" \"}").statusCode(), "a group needs a name");

		// a group with no servers has nothing to offer to share
		JsonNode empty = JSON.readTree(get("/api/groups/" + group).body());
		assertEquals(0, empty.get("members").size());
		assertEquals(0, empty.get("settings").size());

		String a = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + ds() + "\":\"sample\"}}"));
		String b = idOf(send("POST", "/api/setups", "{\"kind\":\"IrcServer\",\"name\":\"second\",\"group\":\"" + group + "\",\"settings\":{\"" + keyOf("IrcServer", ".dataStore") + "\":\"irc\"}}"));
		assertEquals(2, JSON.readTree(get("/api/groups").body()).get("groups").get(0).get("members").asInt());

		// the settings the members' servers have, each once, with the members it applies to
		JsonNode g = JSON.readTree(get("/api/groups/" + group).body());
		JsonNode shared = null;
		for (JsonNode s : g.get("settings")) {
			if (s.get("key").asText().equals("maxConnections")) {
				shared = s;
			}
		}
		assertNotNull(shared, "both servers have a port, offered once by its bare key");
		assertEquals(2, shared.get("appliesTo").size());

		// a group's value reaches every member that has the setting
		Response saved = send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"maxConnections\":\"7000\"}}");
		assertEquals(200, saved.statusCode(), saved.body());
		// a rename alone leaves the shared settings as they are
		assertEquals(200, send("PUT", "/api/groups/" + group, "{\"name\":\"Suite two\"}").statusCode());
		JsonNode renamed = JSON.readTree(get("/api/groups/" + group).body());
		assertEquals("Suite two", renamed.get("name").asText());
		assertEquals("7000", renamed.get("values").get("maxConnections").asText());
		JsonNode one = JSON.readTree(get("/api/setups/" + a).body());
		assertEquals("7000", one.get("inherited").get(key).asText());
		assertEquals(1, one.get("values").size(), "the member keeps only its data store");
		assertFalse(one.get("values").has(key));
		assertEquals("Suite two", one.get("group").get("name").asText());
		assertEquals("7000", JSON.readTree(get("/api/setups/" + b).body()).get("inherited").get("parley.irc.maxConnections").asText());

		// a member's own value wins, and a value equal to what the group gives is not kept as its own
		assertEquals(200, send("PUT", "/api/setups/" + a, "{\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"7100\"}}").statusCode());
		assertEquals("7100", JSON.readTree(get("/api/setups/" + a).body()).get("values").get(key).asText());
		assertEquals(200, send("PUT", "/api/setups/" + a, "{\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"7000\"}}").statusCode());
		JsonNode same = JSON.readTree(get("/api/setups/" + a).body()).get("values");
		assertEquals(1, same.size(), "only its data store");
		assertFalse(same.has(key));
		// the server's own default is kept when the group gives another one
		assertEquals(200, send("PUT", "/api/setups/" + a, "{\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"" + dflt + "\"}}").statusCode());
		assertEquals(dflt, JSON.readTree(get("/api/setups/" + a).body()).get("values").get(key).asText());

		// leaving the group gives the server its defaults again
		assertEquals(200, send("PUT", "/api/setups/" + b, "{\"name\":\"second\",\"group\":\"\",\"settings\":{\"" + keyOf("IrcServer", ".dataStore") + "\":\"irc\"}}").statusCode());
		JsonNode left = JSON.readTree(get("/api/setups/" + b).body());
		assertEquals(0, left.get("inherited").size());
		assertTrue(left.get("group").isNull());
	}

	/** Decision (Dec 18 2026, T237): the page's check opens a key store with the values on the screen and never gives the password back */
	@Test
	void theKeyStoreCheckSaysWhatItFoundAndNeverHoldsThePassword() throws Exception {
		String body = "{\"keyStore\":\"tls/no-such-file.p12\",\"password\":\"never-shown-pw\",\"type\":\"\"}";
		Response r = send("POST", "/api/tls/check", body);
		assertEquals(200, r.statusCode);
		JsonNode n = JSON.readTree(r.body);
		assertFalse(n.get("found").asBoolean());
		assertTrue(n.get("problem").asText().contains("There is no file"));
		assertFalse(r.body.contains("never-shown-pw"));
	}

	/** Decision (Dec 18 2026, T238, T239): a key store password typed in the page is kept as a reference to an owner-only file */
	@Test
	void aTypedKeyStorePasswordIsSavedAsAReferenceAndNeverAsTyped() throws Exception {
		Response put = send("PUT", "/api/global", "{\"settings\":{\"keyStorePassword\":\"typed-in-the-page\"}}");
		assertEquals(200, put.statusCode, put.body);
		Response got = get("/api/global");
		assertFalse(got.body.contains("typed-in-the-page"), "the password is not given back");
		JsonNode values = JSON.readTree(got.body).get("values");
		String held = values.get("keyStorePassword").asText();
		assertTrue(held.startsWith("@file:"), held);
		assertTrue(held.contains("global.pw"), held);
		assertTrue(held.contains("/servers/tls/"), "kept in the tls folder of the servers folder of the data store: " + held);
		assertTrue(new java.io.File(base.toFile(), "deployed-store/servers/tls/global.pw").isFile(), "the file is in the data store");
		// saving the form again, with the reference it shows, keeps the same reference
		Response again = send("PUT", "/api/global", "{\"settings\":{\"keyStorePassword\":\"" + held + "\"}}");
		assertEquals(200, again.statusCode, again.body);
		assertEquals(held, JSON.readTree(get("/api/global").body).get("values").get("keyStorePassword").asText());
	}

	/** Decisions (Dec 18 2026, T241, T248, T250): the file browser shows the servers folder of the data store, and nothing else, to a person who has signed in */
	@Test
	void theFileBrowserShowsOnlyTheServersFolderOfTheDataStore() throws Exception {
		Response roots = get("/api/browse");
		assertEquals(200, roots.statusCode, roots.body);
		JsonNode all = JSON.readTree(roots.body).get("roots");
		assertEquals(1, all.size(), roots.body);
		assertEquals("Files", all.get(0).get("name").asText());
		assertFalse(all.get(0).get("readOnly").asBoolean());
		assertFalse(all.get(0).has("base"), "the page doesn't need to know where it is on the disk");
		assertTrue(new java.io.File(base.toFile(), "deployed-store/servers").isDirectory(), "the folder is made when it isn't there");
		// the viewer's own API is there, and refuses a request that has no sign-in session
		cookie = null;
		assertEquals(401, get("/files/api/session").statusCode);
	}

	/** A file of a server folder the deployer named is copied into the data store; nothing outside the folder is read */
	@Test
	void aFileOfANamedServerFolderIsImported() throws Exception {
		java.nio.file.Path temp = java.nio.file.Files.createTempDirectory("import-test");
		java.nio.file.Path named = java.nio.file.Files.createDirectory(temp.resolve("tls"));
		java.nio.file.Path cert = java.nio.file.Files.writeString(named.resolve("cert.p12"), "first");
		java.nio.file.Path outside = java.nio.file.Files.writeString(temp.resolve("secret"), "not yours");
		java.nio.file.Files.createSymbolicLink(named.resolve("link"), outside);
		java.io.File kept = new java.io.File(base.toFile(), "deployed-store/servers/imported/cert.p12");
		System.setProperty(ImportFolders.SETTING, named.toString());
		try {
			JsonNode roots = JSON.readTree(get("/api/browse").body).get("roots");
			assertEquals(2, roots.size(), roots.toString());
			assertEquals(named.toString(), roots.get(1).get("name").asText());
			assertTrue(roots.get(1).get("readOnly").asBoolean());

			String ask = "{\"folder\":\"" + named + "\",\"path\":\"/cert.p12\"}";
			Response r = send("POST", "/api/import", ask);
			assertEquals(200, r.statusCode, r.body);
			assertEquals("imported/cert.p12", JSON.readTree(r.body).get("path").asText());
			assertEquals("first", java.nio.file.Files.readString(kept.toPath()));
			assertEquals(200, send("POST", "/api/import", ask).statusCode, "the same file again is no change");

			// a renewed file replaces the one held only when asked to
			java.nio.file.Files.writeString(cert, "renewed");
			r = send("POST", "/api/import", ask);
			assertEquals(409, r.statusCode, r.body);
			assertTrue(JSON.readTree(r.body).get("exists").asBoolean(), r.body);
			assertEquals("first", java.nio.file.Files.readString(kept.toPath()));
			r = send("POST", "/api/import", ask.replace("}", ",\"replace\":true}"));
			assertEquals(200, r.statusCode, r.body);
			assertEquals("renewed", java.nio.file.Files.readString(kept.toPath()));

			for (String bad : new String[] { "../secret", "link", "missing" }) {
				r = send("POST", "/api/import", "{\"folder\":\"" + named + "\",\"path\":\"" + bad + "\"}");
				assertEquals(409, r.statusCode, bad + ": " + r.body);
			}
			r = send("POST", "/api/import", "{\"folder\":\"" + temp + "\",\"path\":\"secret\"}");
			assertEquals(409, r.statusCode, "a folder that wasn't named: " + r.body);
		} finally {
			System.clearProperty(ImportFolders.SETTING);
			kept.delete();
			java.nio.file.Files.delete(named.resolve("link"));
			java.nio.file.Files.delete(cert);
			java.nio.file.Files.delete(named);
			java.nio.file.Files.delete(outside);
			java.nio.file.Files.delete(temp);
		}
	}

	/** Decision (Dec 18 2026, T248, T250): a file a setting names is a path inside the servers folder; one outside it is refused */
	@Test
	void aFileOutsideTheServersFolderIsRefused() throws Exception {
		for (String outside : new String[] { "/etc/server.p12", "~/server.p12", "C:\\keys\\server.p12", "../manager/x.p12", "tls/../../x.p12",
				"filesource:/x?sourcetype=memory" }) {
			Response r = send("POST", "/api/tls/check", "{\"keyStore\":\"" + outside.replace("\\", "\\\\") + "\",\"password\":\"pw\",\"type\":\"\"}");
			JsonNode n = JSON.readTree(r.body);
			assertFalse(n.get("found").asBoolean(), outside);
			assertTrue(n.get("problem").asText().contains("servers folder"), outside + ": " + n.get("problem").asText());
		}
		Response put = send("PUT", "/api/global", "{\"settings\":{\"keyStoreName\":\"/etc/server.p12\"}}");
		assertTrue(put.statusCode != 200, put.body);
		assertTrue(put.body.contains("servers folder"), put.body);
		assertFalse(JSON.readTree(get("/api/global").body).get("values").has("keyStoreName"), "nothing was kept");
	}

	/** Decisions (Dec 18 2026, T248, T250): a key store named by its path inside the servers folder is the file the servers are given */
	@Test
	void aKeyStoreNamedByItsPathInsideTheServersFolderIsFoundAndOpened() throws Exception {
		java.io.File dir = new java.io.File(base.toFile(), "deployed-store/servers/tls");
		assertTrue(dir.isDirectory() || dir.mkdirs());
		java.io.File ks = new java.io.File(dir, "inside.p12");
		String keytool = System.getProperty("java.home") + java.io.File.separator + "bin" + java.io.File.separator + "keytool";
		Process p = new ProcessBuilder(keytool, "-genkeypair", "-noprompt", "-alias", "server", "-dname", "CN=inside.example.com",
				"-keystore", ks.getAbsolutePath(), "-storetype", "PKCS12", "-storepass", "changeit", "-keypass", "changeit",
				"-keyalg", "RSA", "-keysize", "2048", "-validity", "30").redirectErrorStream(true).start();
		String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		assertTrue(p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS), "keytool did not finish");
		assertEquals(0, p.exitValue(), out);
		try {
			Response r = send("POST", "/api/tls/check", "{\"keyStore\":\"tls/inside.p12\",\"password\":\"changeit\",\"type\":\"\"}");
			JsonNode n = JSON.readTree(r.body);
			assertTrue(n.get("found").asBoolean(), r.body);
			assertTrue(n.get("opened").asBoolean(), r.body);
			assertTrue(n.get("certificates").get(0).get("subject").asText().contains("inside.example.com"), r.body);
			// the setting keeps the path inside the folder, as typed
			assertEquals(200, send("PUT", "/api/global", "{\"settings\":{\"keyStoreName\":\"tls/inside.p12\"}}").statusCode);
			assertEquals("tls/inside.p12", JSON.readTree(get("/api/global").body).get("values").get("keyStoreName").asText());
		} finally {
			ks.delete();
			dir.delete();
		}
	}

	/** Decision (Dec 18 2026, T235): a setting says which group it belongs to, and the process passes it on to the page */
	@Test
	void aSettingSaysWhichGroupOfSettingsItBelongsTo() throws Exception {
		assertEquals("Ports", settingEnding(".port").get("section").asText());
		assertEquals("TLS", settingEnding(".secure").get("section").asText());
		assertEquals("Who may connect", settingEnding(".maxConnections").get("section").asText());
		JsonNode global = JSON.readTree(get("/api/global").body());
		java.util.Map<String, String> by = new java.util.HashMap<>();
		for (JsonNode s : global.get("settings")) {
			by.put(s.get("key").asText(), s.has("section") ? s.get("section").asText() : "");
		}
		assertEquals("Ports", by.get("backlog"));
		assertEquals("TLS", by.get("requireTls"));
	}

	/** Decision (Dec 18 2026, T221 to T223): a setting that is one value for each server is no part of a group */
	@Test
	void aGroupDoesNotOfferOrHoldASettingThatIsOneValueForEachServer() throws Exception {
		String group = idOf(send("POST", "/api/groups", "{\"name\":\"Suite\"}"));
		String a = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + ds() + "\":\"sample\"}}"));
		String b = idOf(send("POST", "/api/setups", "{\"kind\":\"IrcServer\",\"name\":\"second\",\"group\":\"" + group + "\",\"settings\":{\"" + keyOf("IrcServer", ".dataStore") + "\":\"irc\"}}"));
		// the process says which settings are one value for each server
		assertFalse(settingEnding(".port").get("sharable").asBoolean());
		assertTrue(settingEnding(".maxConnections").get("sharable").asBoolean());
		// the group's form leaves them out, the server's name and links of an IRC server too
		java.util.Set<String> offered = new java.util.HashSet<>();
		for (JsonNode s : JSON.readTree(get("/api/groups/" + group).body()).get("settings")) {
			offered.add(s.get("key").asText());
		}
		assertTrue(offered.contains("maxConnections"));
		for (String own : new String[] { "port", "listeners", "serverId", "node.name", "links" }) {
			assertFalse(offered.contains(own), own + " is not offered to a group");
		}
		// a value for one is dropped when the group is saved, and what is shareable is kept
		Response saved = send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"port\":\"7000\",\"maxConnections\":\"50\"}}");
		assertEquals(200, saved.statusCode(), saved.body());
		JsonNode values = JSON.readTree(get("/api/groups/" + group).body()).get("values");
		assertFalse(values.has("port"));
		assertEquals("50", values.get("maxConnections").asText());
		assertFalse(JSON.readTree(get("/api/setups/" + a).body()).get("inherited").has(keyOf("SampleServer", ".port")));
		assertEquals("50", JSON.readTree(get("/api/setups/" + a).body()).get("inherited").get(keyOf("SampleServer", ".maxConnections")).asText());
		// a value an older group already holds never reaches a member and is not shown
		SetupStore held = (SetupStore) server.getContext().getServletContext().getAttribute(SetupStore.ATTRIBUTE);
		java.util.Map<String, String> old = new java.util.LinkedHashMap<>(held.getGroup(group).getValues());
		old.put("port", "7000");
		old.put("node.name", "shared.example.com");
		held.updateGroup(group, "Suite", old);
		assertFalse(JSON.readTree(get("/api/groups/" + group).body()).get("values").has("port"), "the page never shows it");
		assertFalse(JSON.readTree(get("/api/setups/" + a).body()).get("inherited").has(keyOf("SampleServer", ".port")));
		assertFalse(JSON.readTree(get("/api/setups/" + b).body()).get("inherited").has(keyOf("IrcServer", ".node.name")));
		assertEquals(0, manager.settings(a).keySet().stream().filter(k -> k.endsWith(".port")).count());
	}

	/** Decision (Dec 18 2026, T227, T228): settings every server has, given once, under a group's and a server's own */
	@Test
	void theGlobalFormOffersWhatEveryServerHasAndNotWhatIsOneValueForEachServer() throws Exception {
		JsonNode form = JSON.readTree(get("/api/global").body());
		java.util.Map<String, JsonNode> offered = new java.util.LinkedHashMap<>();
		for (JsonNode s : form.get("settings")) {
			offered.put(s.get("key").asText(), s);
		}
		assertTrue(offered.containsKey("maxConnections"), "a setting every server has: " + offered.keySet());
		for (String own : new String[] { "port", "listeners", "serverId" }) {
			assertFalse(offered.containsKey(own), own + " is one value for each server");
		}
		assertFalse(offered.containsKey("node.name"), "a setting of one type of server is not here");
		assertTrue(offered.containsKey("dataStore"));
		assertFalse(offered.get("dataStore").get("required").asBoolean(), "each server is given its own, so none is required here");
		assertEquals("", offered.get("dataStore").get("default").asText());
		assertEquals(0, form.get("values").size());
	}

	@Test
	void aGlobalValueReachesEveryServerWhateverItsGroupAndTheGroupAndTheServerWinOverIt() throws Exception {
		String group = idOf(send("POST", "/api/groups", "{\"name\":\"Suite\"}"));
		String max = keyOf("SampleServer", ".maxConnections");
		String alone = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"alone\",\"settings\":{\"" + ds() + "\":\"alone\"}}"));
		String grouped = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"grouped\",\"group\":\"" + group + "\",\"settings\":{\"" + ds() + "\":\"grouped\"}}"));
		String own = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"own\",\"settings\":{\"" + ds() + "\":\"own\",\"" + max + "\":\"9\"}}"));
		String ircGrouped = idOf(send("POST", "/api/setups", "{\"kind\":\"IrcServer\",\"name\":\"irc\",\"settings\":{\"" + keyOf("IrcServer", ".dataStore") + "\":\"irc\"}}"));
		// a value for a port is dropped without a notice, as a group does
		Response saved = send("PUT", "/api/global", "{\"settings\":{\"maxConnections\":\"50\",\"port\":\"7000\"}}");
		assertEquals(200, saved.statusCode(), saved.body());
		JsonNode form = JSON.readTree(get("/api/global").body());
		assertEquals("50", form.get("values").get("maxConnections").asText());
		assertFalse(form.get("values").has("port"));
		// a server in no group, a server of another type, and one in a group get it; the server's own value wins
		assertEquals("50", manager.settings(alone).get(max));
		assertEquals("50", manager.settings(grouped).get(max));
		assertEquals("50", manager.settings(ircGrouped).get(keyOf("IrcServer", ".maxConnections")));
		assertEquals("9", manager.settings(own).get(max));
		assertEquals(0, manager.settings(alone).keySet().stream().filter(k -> k.endsWith(".port")).count());
		JsonNode detail = JSON.readTree(get("/api/setups/" + alone).body());
		assertEquals("50", detail.get("inherited").get(max).asText());
		assertEquals("global", detail.get("inheritedFrom").get(max).asText());
		// a group's value is over the global one, and the group's form shows the global value as what its servers have
		JsonNode groupForm = JSON.readTree(get("/api/groups/" + group).body());
		for (JsonNode d : groupForm.get("settings")) {
			if (d.get("key").asText().equals("maxConnections")) {
				assertEquals("50", d.get("default").asText());
			}
		}
		assertEquals(200, send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"maxConnections\":\"7\"}}").statusCode());
		assertEquals("7", manager.settings(grouped).get(max));
		assertEquals("group", JSON.readTree(get("/api/setups/" + grouped).body()).get("inheritedFrom").get(max).asText());
		assertEquals("50", manager.settings(alone).get(max));
		// the global value is read again from the admin's own record
		SetupStore held = (SetupStore) server.getContext().getServletContext().getAttribute(SetupStore.ATTRIBUTE);
		assertEquals("50", held.getGlobal().get("maxConnections"));
		// emptying it makes the servers follow their groups and their defaults again
		assertEquals(200, send("PUT", "/api/global", "{\"settings\":{}}").statusCode());
		assertFalse(manager.settings(alone).containsKey(max));
		assertEquals("7", manager.settings(grouped).get(max));
	}

	@Test
	void everyInstalledServerChecksWhatTheGlobalSettingsGiveIt() throws Exception {
		send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{\"" + ds() + "\":\"sample\"}}");
		Response bad = send("PUT", "/api/global", "{\"settings\":{\"maxConnections\":\"abc\",\"nonsense\":\"1\"}}");
		assertEquals(422, bad.statusCode());
		assertEquals(2, JSON.readTree(bad.body()).get("problems").size(), bad.body());
		assertTrue(bad.body().contains("for first"), "it says which server refused it: " + bad.body());
		assertEquals(0, JSON.readTree(get("/api/global").body()).get("values").size(), "nothing was kept");
	}

	@Test
	void theMembersServersCheckWhatAGroupShares() throws Exception {
		String group = idOf(send("POST", "/api/groups", "{\"name\":\"Suite\"}"));
		send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + ds() + "\":\"sample\"}}");
		Response bad = send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"maxConnections\":\"abc\",\"nonsense\":\"1\"}}");
		assertEquals(422, bad.statusCode());
		JsonNode problems = JSON.readTree(bad.body()).get("problems");
		assertEquals(2, problems.size(), bad.body());
		assertTrue(bad.body().contains("for first"), "it says which server refused it: " + bad.body());
		assertEquals(0, JSON.readTree(get("/api/groups/" + group).body()).get("values").size(), "nothing was kept");
		assertEquals(422, send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"x\",\"group\":\"not-a-group\",\"settings\":{\"" + ds() + "\":\"sample\"}}").statusCode());
		assertEquals(404, get("/api/groups/none").statusCode());
	}

	@Test
	void theListsShowEveryPortAServerListensOnAndTheGroupCountsThem() throws Exception {
		String listeners = keyOf("SampleServer", ".listeners");
		String port = keyOf("SampleServer", ".port");
		String group = idOf(send("POST", "/api/groups", "{\"name\":\"Suite\"}"));
		String value = "name=tls,port=8883,secure=true;name=lan,port=2121";
		idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"two extra\",\"group\":\"" + group + "\",\"settings\":{\""
				+ ds() + "\":\"sample\",\"" + port + "\":\"7001\",\"" + listeners + "\":\"" + value + "\"}}"));
		idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"plain\",\"group\":\"" + group + "\",\"settings\":{\""
				+ ds() + "\":\"sample\",\"" + port + "\":\"7002\"}}"));
		JsonNode ports = null;
		for (JsonNode s : JSON.readTree(get("/api/setups").body()).get("setups")) {
			if (s.get("name").asText().equals("two extra")) {
				ports = s.get("ports");
			}
		}
		assertNotNull(ports);
		assertEquals(3, ports.size(), "its own port and the two extra ones");
		assertEquals(7001, ports.get(0).get("port").asInt());
		assertFalse(ports.get(0).get("secure").asBoolean());
		assertEquals(8883, ports.get(1).get("port").asInt());
		assertTrue(ports.get(1).get("secure").asBoolean());
		assertEquals(2121, ports.get(2).get("port").asInt());
		JsonNode g = JSON.readTree(get("/api/groups").body()).get("groups").get(0);
		assertEquals(2, g.get("members").asInt());
		assertEquals(4, g.get("ports").asInt(), "three and one: the count of servers does not say how many ports");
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
		assertEquals(java.util.List.of("name", "port", "address", "secure", "maxConnections", "required", "retryInterval", "requireTls"), keys);
		String key = listeners.get("key").asText();

		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"ports\",\"group\":\"\",\"settings\":{\"" + ds() + "\":\"sample\"}}"));
		// two ports; they come back as they were written, and saving other settings leaves them
		String value = "name=tls,port=8883,secure=true;name=lan,port=2121,address=127.0.0.1,maxConnections=10,required=false,retryInterval=30s";
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"ports\",\"group\":\"\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"" + value + "\"}}").statusCode());
		assertEquals(value, JSON.readTree(get("/api/setups/" + id).body()).get("values").get(key).asText());
		// one removed
		String one = "name=lan,port=2121";
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"ports\",\"group\":\"\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"" + one + "\"}}").statusCode());
		assertEquals(one, JSON.readTree(get("/api/setups/" + id).body()).get("values").get(key).asText());
		// none left: nothing is kept
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"ports\",\"group\":\"\",\"settings\":{\"" + ds() + "\":\"sample\"}}").statusCode());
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
			Response r = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"x\",\"group\":\"\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"" + value + "\"}}");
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
		String store = keyOf("IrcServer", ".dataStore");

		// the server checks the records, field by field
		String bad = "{\"kind\":\"IrcServer\",\"name\":\"irc\",\"group\":\"\",\"settings\":{\"" + store + "\":\"irc\",\"" + key + "\":\"name=a.example,port=70000\"}}";
		Response refused = send("POST", "/api/setups", bad);
		assertEquals(422, refused.statusCode(), refused.body());
		assertTrue(refused.body().contains("host is needed") || refused.body().contains("port"), refused.body());

		// good records are installed and read back as they were written
		String value = "name=irc2.example,host=10.0.0.2,port=6697,secure=true;name=irc3.example,host=h3,autoConnect=true";
		Response made = send("POST", "/api/setups", "{\"kind\":\"IrcServer\",\"name\":\"irc\",\"group\":\"\",\"settings\":{\"" + store + "\":\"irc\",\"" + key + "\":\"" + value + "\"}}");
		assertEquals(201, made.statusCode(), made.body());
		assertEquals(value, JSON.readTree(get("/api/setups/" + idOf(made)).body()).get("values").get(key).asText());
	}

	@Test
	void aServerAndAGroupAreDeletedButNotAGroupWithServersInIt() throws Exception {
		Response g = send("POST", "/api/groups", "{\"name\":\"Mail\"}");
		assertEquals(201, g.statusCode(), g.body());
		String groupId = idOf(g);
		Response s = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"group\":\"" + groupId + "\",\"settings\":{\"" + ds() + "\":\"sample\"}}");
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
		assertEquals(java.util.Set.of("SampleServer", "IrcServer", "Producer", "Consumer"), ids);
		// a type the process does not have is not known to the admin, whatever is on its class path
		assertEquals(404, get("/api/servers/MqttServer").statusCode());
	}

	@Test
	void anInstalledServerIsInTheProcessAndIsStartedAndStoppedFromThePage() throws Exception {
		String key = settingEnding(".port").get("key").asText();
		String first = String.valueOf(freePort());
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"" + first + "\"}}"));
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
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"first\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"" + other + "\"}}").statusCode());
		JsonNode running = JSON.readTree(get("/api/setups/" + id).body()).get("state");
		assertEquals("RUNNING", running.get("state").asText());
		assertTrue(running.get("restartNeeded").asBoolean());
		assertTrue(JSON.readTree(get("/api/setups").body()).get("setups").get(0).get("restartNeeded").asBoolean());
		// the list, which the dashboard is drawn from, also counts the connections and says what went wrong
		JsonNode listed = JSON.readTree(get("/api/setups").body()).get("setups").get(0);
		assertEquals(0, listed.get("connections").asInt());
		assertEquals("", listed.get("error").asText());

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
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{\"" + ds() + "\":\"sample\"}}"));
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
			String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{\"" + ds() + "\":\"sample\",\"" + key + "\":\"" + taken.getLocalPort() + "\"}}"));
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
		String a = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"group\":\"" + group + "\",\"settings\":{\"" + ds() + "\":\"sample\"}}"));
		String key = settingEnding(".maxConnections").get("key").asText();
		String data = keyOf("SampleServer", ".dataStore");
		assertEquals(java.util.Map.of(data, "sample"), manager.settings(a), "only what the person gave");
		assertEquals(200, send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"maxConnections\":\"7010\"}}").statusCode());
		assertEquals(java.util.Map.of(key, "7010", data, "sample"), manager.settings(a), "the member has the group's value merged in");
		// what the process refuses is not saved: no value of the group is kept
		manager.start(a);
		Response bad = send("PUT", "/api/groups/" + group, "{\"name\":\"Suite\",\"settings\":{\"maxConnections\":\"x\"}}");
		assertEquals(422, bad.statusCode());
		assertEquals("7010", JSON.readTree(get("/api/groups/" + group).body()).get("values").get("maxConnections").asText());
		manager.stop(a);
	}

	/** the full name of the data store setting of the sample server: every server needs a name for it */
	private String ds() throws Exception {
		return keyOf("SampleServer", ".dataStore");
	}

	/** the data store of the administration: the folder that holds the process's own */
	private java.io.File store() {
		return new java.io.File(manager.getFolder()).getParentFile();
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
	void aServerWithNoDataStoreIsRefusedAndTheAdminMakesNoneUp() throws Exception {
		String data = keyOf("SampleServer", ".dataStore");
		Response r = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"keeps\",\"settings\":{}}");
		assertEquals(422, r.statusCode(), r.body());
		JsonNode problems = JSON.readTree(r.body()).get("problems");
		assertEquals(data, problems.get(0).get("key").asText());
		assertTrue(problems.get(0).get("message").asText().contains("needs a name"), r.body());
		assertEquals(0, JSON.readTree(get("/api/setups").body()).get("setups").size());
	}

	@Test
	void theProcessSaysAServersDataStoreIsRequiredAndStartsWithItsShortName() throws Exception {
		for (JsonNode s : JSON.readTree(get("/api/servers/SampleServer").body()).get("settings")) {
			if (s.get("key").asText().endsWith(".dataStore")) {
				assertTrue(s.get("required").asBoolean());
				assertEquals("sampleserver", s.get("default").asText());
				return;
			}
		}
		throw new AssertionError("no data store setting");
	}

	/** the page pre-fills the short name, so a person who keeps it sends exactly the default: it must still be kept */
	@Test
	void aDataStoreLeftAsTheDefaultIsKeptAndUsed() throws Exception {
		String data = keyOf("SampleServer", ".dataStore");
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"dflt\",\"settings\":{\""
				+ data + "\":\"sampleserver\"}}"));
		assertEquals("sampleserver", manager.settings(id).get(data), "it was not dropped for being the default");
		assertEquals(200, send("POST", "/api/setups/" + id + "/start", "").statusCode());
		assertTrue(new java.io.File(store(), "sampleserver").isDirectory());
		manager.stop(id);
		// and it can be changed later without losing it
		assertEquals(200, send("PUT", "/api/setups/" + id, "{\"name\":\"dflt\",\"settings\":{\"" + data + "\":\"sampleserver\"}}").statusCode());
		assertEquals("sampleserver", manager.settings(id).get(data));
	}

	@Test
	void aDataStoreIsAFolderInTheDataStoreOfTheAdministration() throws Exception {
		String data = keyOf("SampleServer", ".dataStore");
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"mine\",\"settings\":{\""
				+ data + "\":\"/shared/mail\"}}"));
		assertEquals("/shared/mail", manager.settings(id).get(data), "what the person gave is what the process was given");
		assertEquals(200, send("POST", "/api/setups/" + id + "/start", "").statusCode());
		assertTrue(new java.io.File(store(), "shared/mail").isDirectory(), "a name with a slash in front is still in the store");
		manager.stop(id);
	}

	@Test
	void aDataStoreInTheProcessesOwnFolderIsRefused() throws Exception {
		String data = keyOf("SampleServer", ".dataStore");
		Response r = send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"bad\",\"settings\":{\"" + data + "\":\""
				+ new java.io.File(manager.getFolder()).getName() + "/x\"}}");
		assertEquals(422, r.statusCode(), r.body());
		assertEquals(data, JSON.readTree(r.body()).get("problems").get(0).get("key").asText());
	}

	@Test
	void aServerInstalledBeforeTheProcessHadItIsSentWhenItIsUsed() throws Exception {
		// as set up by an earlier version of the admin: kept here, unknown to the process
		SetupStore store = (SetupStore) server.getContext().getServletContext().getAttribute(SetupStore.ATTRIBUTE);
		Setup old = store.create("SampleServer", "old", java.util.Map.of(ds(), "sample"));
		assertEquals(0, manager.setups().size());
		assertTrue(JSON.readTree(get("/api/setups/" + old.getId()).body()).get("state").isNull(), "the process does not know it yet");
		assertEquals(200, send("POST", "/api/setups/" + old.getId() + "/start", "").statusCode());
		assertEquals("RUNNING", manager.setup(old.getId()).getState());
		manager.stop(old.getId());
	}

	@Test
	void withoutTheProcessNothingCanBeDone() throws Exception {
		String d = ds();
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{\"" + d + "\":\"sample\"}}"));
		access.gone = true;
		try {
			// nobody can be checked, so nothing is listed or changed, what is installed and the groups included
			assertEquals(503, get("/api/setups").statusCode());
			assertEquals(503, get("/api/groups").statusCode());
			assertEquals(503, get("/api/servers").statusCode());
			assertEquals(503, send("POST", "/api/setups/" + id + "/start", "").statusCode());
			assertEquals(503, send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"x\",\"settings\":{\"" + d + "\":\"sample\"}}").statusCode());
			assertEquals(503, send("PUT", "/api/setups/" + id, "{\"name\":\"x\",\"settings\":{\"" + d + "\":\"sample\"}}").statusCode());
			assertEquals(503, send("DELETE", "/api/setups/" + id, "").statusCode());
			assertEquals(503, send("POST", "/api/groups", "{\"name\":\"G\"}").statusCode());
			JsonNode status = JSON.readTree(get("/api/manager").body());
			assertFalse(status.get("signedIn").asBoolean());
			assertEquals(503, status.get("status").asInt());
		} finally {
			access.gone = false;
		}
		assertEquals(1, JSON.readTree(get("/api/setups").body()).get("setups").size(), "nothing was lost");
	}

	@Test
	void whatIsInstalledAndTheGroupsNeedASignInToo() throws Exception {
		String id = idOf(send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"first\",\"settings\":{\"" + ds() + "\":\"sample\"}}"));
		String group = idOf(send("POST", "/api/groups", "{\"name\":\"G\"}"));
		access.signedIn = false;
		try {
			assertEquals(401, get("/api/setups").statusCode());
			assertEquals(401, get("/api/setups/" + id).statusCode());
			assertEquals(401, get("/api/groups").statusCode());
			assertEquals(401, get("/api/groups/" + group).statusCode());
			assertEquals(401, send("POST", "/api/groups", "{\"name\":\"other\"}").statusCode());
			assertEquals(401, send("PUT", "/api/groups/" + group, "{\"name\":\"renamed\"}").statusCode());
			assertEquals(401, send("DELETE", "/api/groups/" + group, "").statusCode());
			assertEquals(401, send("DELETE", "/api/setups/" + id, "").statusCode());
			// what a person needs to sign in is still open
			assertEquals(200, get("/api/manager").statusCode());
		} finally {
			access.signedIn = true;
		}
		assertEquals(1, JSON.readTree(get("/api/setups").body()).get("setups").size(), "nothing was changed or lost");
		assertEquals("G", JSON.readTree(get("/api/groups/" + group).body()).get("name").asText());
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

	// ------------------------------------------------------------------ what a deployer gives, and who signs in

	private static void deployedAs(DeploySettings settings) {
		server.getContext().getServletContext().setAttribute(DeploySettings.ATTRIBUTE, settings);
	}

	@Test
	void aMissingDeployedValueRefusesEverythingAndSaysWhich() throws Exception {
		deployedAs(new DeploySettings("", Map.of()));
		JsonNode status = JSON.readTree(get("/api/manager").body());
		assertFalse(status.get("signedIn").asBoolean());
		assertTrue(status.get("notSetUp").asBoolean());
		assertEquals(2, status.get("missing").size());
		assertTrue(status.get("message").asText().contains(DeploySettings.DATA_STORE), status.toString());
		assertTrue(status.get("message").asText().contains(DeploySettings.REGISTRY), status.toString());
		// nothing else is done, whoever asks
		for (String path : new String[] { "/api/servers", "/api/setups", "/api/groups" }) {
			Response r = get(path);
			assertEquals(409, r.statusCode(), path);
			assertTrue(JSON.readTree(r.body()).get("notSetUp").asBoolean());
		}
		assertEquals(409, send("POST", "/api/manager/signin", "{\"user\":\"admin\",\"password\":\"secret\"}").statusCode());
		assertEquals(409, send("POST", "/api/groups", "{\"name\":\"G\"}").statusCode());
		assertEquals(409, send("POST", "/api/manager/start", "{}").statusCode());

		// the data store alone is not enough, nor the registry alone
		deployedAs(new DeploySettings(base.getAbsolutePath(), Map.of()));
		status = JSON.readTree(get("/api/manager").body());
		assertEquals(1, status.get("missing").size());
		assertTrue(status.get("message").asText().contains(DeploySettings.REGISTRY), status.toString());
		deployedAs(new DeploySettings("", Map.of(DeploySettings.REGISTRY, "x")));
		status = JSON.readTree(get("/api/manager").body());
		assertEquals(1, status.get("missing").size());
		assertTrue(status.get("message").asText().contains(DeploySettings.DATA_STORE), status.toString());

		deployedAs(deployed());
		assertEquals(200, get("/api/setups").statusCode());
	}

	@Test
	void theLogsAreReadAndALevelIsSet() throws Exception {
		assertEquals(201, send("POST", "/api/setups", "{\"kind\":\"SampleServer\",\"name\":\"My sample\",\"settings\":{\"" + ds() + "\":\"sample\"}}").statusCode());
		assertEquals(409, get("/api/logs/status").statusCode(), "a process started without log control says so");
		us.bringardner.parley.server.admin.logs.ParleyBackend tool = new us.bringardner.parley.server.admin.logs.ParleyBackend();
		us.bringardner.parley.server.admin.logs.LogControl control = new us.bringardner.parley.server.admin.logs.LogControl(tool,
				() -> Map.of("SampleServer", "Sample"), () -> "");
		control.start();
		access.logControl = control;
		try {
			us.bringardner.parley.logging.ParleyLogger log = new us.bringardner.parley.logging.ParleyLogger("logs.web",
					System.Logger.Level.WARNING);
			log.setOut(new java.io.PrintStream(new java.io.ByteArrayOutputStream()));
			log.log(System.Logger.Level.WARNING, "[Sample-1] something odd");
			JsonNode status = JSON.readTree(get("/api/logs/status").body());
			assertEquals("Parley logging", status.get("tool").asText());
			assertEquals("My sample", status.get("servers").get(0).get("label").asText());
			JsonNode lines = JSON.readTree(get("/api/logs?after=0&level=&servers=Sample&text=odd").body()).get("lines");
			assertEquals("[Sample-1] something odd", lines.get(0).get("message").asText());
			assertEquals(200, send("POST", "/api/logs/level", "{\"server\":\"Sample\",\"level\":\"debug\"}").statusCode());
			assertEquals("debug", JSON.readTree(get("/api/logs/status").body()).get("servers").get(0).get("level").asText());
			assertEquals(409, send("POST", "/api/logs/level", "{\"server\":\"Nobody\",\"level\":\"debug\"}").statusCode());
			// the log file is listed and saved; another file is not
			java.nio.file.Path folder = java.nio.file.Files.createTempDirectory("admin-log");
			java.nio.file.Path file = folder.resolve("manager.log");
			try {
				control.writeTo(file.toString(), 0, 0);
				log.log(System.Logger.Level.WARNING, "[Sample-1] kept in the file");
				JsonNode files = JSON.readTree(get("/api/logs/files").body());
				assertEquals(file.toString(), files.get(0).get("path").asText());
				Response saved = get("/api/logs/file?path=" + java.net.URLEncoder.encode(file.toString(), "UTF-8"));
				assertEquals(200, saved.statusCode());
				assertEquals(java.nio.file.Files.readString(file), saved.body());
				assertTrue(saved.body().contains("kept in the file"));
				assertEquals(404, get("/api/logs/file?path=/etc/passwd").statusCode());
				access.primaryDomainAdministrator = false;
				try {
					assertEquals(403, get("/api/logs/files").statusCode());
					assertEquals(403, get("/api/logs/file?path=" + java.net.URLEncoder.encode(file.toString(), "UTF-8")).statusCode());
				} finally {
					access.primaryDomainAdministrator = true;
				}
			} finally {
				control.stop();
				java.nio.file.Files.deleteIfExists(file);
				java.nio.file.Files.delete(folder);
			}
			access.primaryDomainAdministrator = false;
			try {
				assertEquals(403, get("/api/logs/status").statusCode());
			} finally {
				access.primaryDomainAdministrator = true;
			}
		} finally {
			control.stop();
		}
	}

	@Test
	void onlyAnAdministratorOfThePrimaryDomainSignsIn() throws Exception {
		access.signedIn = false;
		access.primaryDomainAdministrator = false;
		try {
			Response r = send("POST", "/api/manager/signin", "{\"user\":\"admin\",\"password\":\"secret\"}");
			assertEquals(403, r.statusCode());
			assertEquals("Only administrators of the primary domain can sign in here", JSON.readTree(r.body()).get("message").asText());
			assertFalse(JSON.readTree(get("/api/manager").body()).get("signedIn").asBoolean(), "the sign in was taken back");
			assertEquals(401, get("/api/servers").statusCode());
			// a wrong password says what it always said
			assertEquals(401, send("POST", "/api/manager/signin", "{\"user\":\"admin\",\"password\":\"wrong\"}").statusCode());
			access.primaryDomainAdministrator = true;
			assertEquals(200, send("POST", "/api/manager/signin", "{\"user\":\"admin\",\"password\":\"secret\"}").statusCode());
			assertEquals(200, get("/api/servers").statusCode());
		} finally {
			access.primaryDomainAdministrator = true;
			access.signedIn = true;
		}
	}

	@Test
	void whatTheProcessRunsWithIsComparedWithWhatWasDeployedAfterSignIn() throws Exception {
		DeploySettings mine = deployed();
		access.dataStore = mine.getDataStore();
		access.registryValues = Map.of(DeploySettings.REGISTRY, mine.getRegistry().get(DeploySettings.REGISTRY),
				DeploySettings.REGISTRY + ".file", REGISTRY_FILE);
		JsonNode status = JSON.readTree(get("/api/manager").body());
		assertTrue(status.get("signedIn").asBoolean());
		assertEquals(0, status.get("differences").size(), status.toString());
		assertEquals(mine.getDataStore(), status.get("dataStore").asText());

		// the same place written with a trailing slash is not a difference
		access.dataStore = mine.getDataStore() + "/";
		assertEquals(0, JSON.readTree(get("/api/manager").body()).get("differences").size());

		access.dataStore = "/somewhere/else";
		status = JSON.readTree(get("/api/manager").body());
		assertEquals(1, status.get("differences").size());
		assertTrue(status.get("differences").get(0).asText().contains("/somewhere/else"), status.toString());
		assertTrue(status.get("differences").get(0).asText().contains(mine.getDataStore()), status.toString());

		access.dataStore = mine.getDataStore();
		access.registryValues = Map.of(DeploySettings.REGISTRY, mine.getRegistry().get(DeploySettings.REGISTRY),
				DeploySettings.REGISTRY + ".file", "/other/users.txt");
		status = JSON.readTree(get("/api/manager").body());
		assertEquals(1, status.get("differences").size());
		assertTrue(status.get("differences").get(0).asText().startsWith(DeploySettings.REGISTRY + ".file"), status.toString());
		// a value only this side has (a password, which the process never reports) is not a difference
		deployedAs(new DeploySettings(mine.getDataStore(), Map.of(DeploySettings.REGISTRY, mine.getRegistry().get(DeploySettings.REGISTRY),
				DeploySettings.REGISTRY + ".file", "/other/users.txt", DeploySettings.REGISTRY + ".password", "x")));
		assertEquals(0, JSON.readTree(get("/api/manager").body()).get("differences").size());
		access.dataStore = "";
		access.registryValues = Map.of();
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
			context.setAttribute(ManagerLauncher.ATTRIBUTE, new ManagerLauncher(dead, deployed(), true, List.of()));
			JsonNode status = JSON.readTree(get("/api/manager").body());
			assertFalse(status.get("signedIn").asBoolean());
			assertFalse(status.get("reachable").asBoolean());
			assertFalse(status.get("canStart").asBoolean());
			assertTrue(status.get("message").asText().contains("not running"), status.toString());
			Response start = send("POST", "/api/manager/start", "{}");
			assertEquals(409, start.statusCode());
			assertTrue(start.body().contains("system service"), start.body());

			// nothing is meant to start it and nothing can be run from: it is not there, and the page offers to start it
			context.setAttribute(ManagerLauncher.ATTRIBUTE, new ManagerLauncher(dead, deployed(), false, List.of()));
			Response again = send("POST", "/api/manager/start", "{}");
			assertEquals(503, again.statusCode(), "there is nothing to run it from");
		} finally {
			context.removeAttribute(ManagerLauncher.ATTRIBUTE);
		}
	}

	@Test
	void whoStartedTheProcessAndWhoIsSignedInAreSaidToAPersonSignedIn() throws Exception {
		JsonNode status = JSON.readTree(get("/api/manager").body());
		assertTrue(status.get("signedIn").asBoolean());
		assertEquals("system", status.get("startedBy").asText());
		assertEquals("alice@example.com", status.get("signedInAs").asText());
	}

	@Test
	void theProcessTheSystemStartedIsNotEndedFromThePage() throws Exception {
		java.util.concurrent.atomic.AtomicInteger ended = new java.util.concurrent.atomic.AtomicInteger();
		manager.setShutdownAction(ended::incrementAndGet);
		try {
			Response r = send("POST", "/api/manager/shutdown", "{}");
			assertEquals(409, r.statusCode());
			assertTrue(JSON.readTree(r.body()).get("message").asText().contains("system"), r.body());
			assertEquals(0, ended.get());
			assertTrue(JSON.readTree(get("/api/manager").body()).get("signedIn").asBoolean(), "still signed in");
		} finally {
			manager.setShutdownAction(null);
		}
	}

	@Test
	void theProcessThePageStartedIsEndedAndThePageSignsOut() throws Exception {
		java.util.concurrent.atomic.AtomicInteger ended = new java.util.concurrent.atomic.AtomicInteger();
		String before = manager.getStartedBy();
		manager.setStartedBy(ServerManager.STARTED_BY_ADMIN);
		manager.setShutdownAction(ended::incrementAndGet);
		try {
			Response r = send("POST", "/api/manager/shutdown", "{}");
			assertEquals(200, r.statusCode(), r.body());
			assertTrue(JSON.readTree(r.body()).get("ended").asBoolean());
			assertEquals(1, ended.get());
			assertEquals(401, get("/api/servers").statusCode(), "the page is signed out");
		} finally {
			manager.setShutdownAction(null);
			manager.setStartedBy(before);
		}
	}

	@Test
	void aProcessThatCanNotEndItselfSaysSo() throws Exception {
		String before = manager.getStartedBy();
		manager.setStartedBy(ServerManager.STARTED_BY_ADMIN);
		try {
			Response r = send("POST", "/api/manager/shutdown", "{}");
			assertEquals(409, r.statusCode());
			assertTrue(JSON.readTree(r.body()).get("message").asText().contains("process of its own"), r.body());
		} finally {
			manager.setStartedBy(before);
		}
	}

	@Test
	void theDataStoreTheDeployerGaveIsOpenedWhenItIsFirstUsed() throws Exception {
		String where = base.getChild("kept-" + System.nanoTime()).getAbsolutePath().replace("\\", "/");
		deployedAs(new DeploySettings(where, Map.of(DeploySettings.REGISTRY, "x")));
		server.getContext().getServletContext().removeAttribute(SetupStore.ATTRIBUTE);
		assertEquals(200, get("/api/setups").statusCode());
		assertEquals(201, send("POST", "/api/groups", "{\"name\":\"G\"}").statusCode());
		assertTrue(base.getChild(new java.io.File(where).getName()).getChild(SetupStore.GROUPS).exists(), "what is installed is kept in the data store");
	}

	@Test
	void thereIsNoWayToChangeUsersTheRegistryOrTheDataStoreFromThePage() throws Exception {
		assertEquals(404, get("/api/users").statusCode());
		assertEquals(404, get("/api/registries").statusCode());
		assertEquals(404, send("POST", "/api/manager/data-store", "{}").statusCode());
		assertEquals(404, send("POST", "/api/manager/first-administrator", "{}").statusCode());
	}

	@Test
	void domainsAndUsersAreForASignedInPrimaryDomainAdministrator(@TempDir Path folder) throws Exception {
		Path users = folder.resolve("users.txt");
		Files.write(users, List.of("domain: example.com , primary=true", "alice@example.com , secret-word-1 , ADMIN"));
		server.getContext().getServletContext().setAttribute(DeploySettings.ATTRIBUTE,
				new DeploySettings(base.getChild("deployed-store").getAbsolutePath(), Map.of(DeploySettings.REGISTRY,
						"us.bringardner.parley.net.server.FileUserRegistry", DeploySettings.REGISTRY + ".file", users.toString())));
		String before = System.getProperty(DeploySettings.REGISTRY + ".file");
		assertEquals(200, get("/parley-users/index.html").statusCode());
		assertEquals(401, get("/parley-users/api/session").statusCode());
		get("/api/groups"); // gives the session
		try {
			access.dataStore = base.getChild("deployed-store").getAbsolutePath();
			access.registryValues = Map.of(DeploySettings.REGISTRY, "us.bringardner.parley.net.server.FileUserRegistry");
			Response session = get("/parley-users/api/session");
			assertEquals(200, session.statusCode(), session.body());
			assertTrue(session.body().contains("alice@example.com"), session.body());
			Response domains = get("/parley-users/api/domains");
			assertTrue(domains.body().contains("example.com"), domains.body());
			access.primaryDomainAdministrator = false;
			assertEquals(403, get("/parley-users/api/session").statusCode());
		} finally {
			access.primaryDomainAdministrator = true;
			((AdminUsers) server.getContext().getServletContext().getAttribute(AdminUsers.ATTRIBUTE)).close();
			if (before == null) {
				System.clearProperty(DeploySettings.REGISTRY + ".file");
				System.clearProperty(DeploySettings.REGISTRY);
			}
		}
	}
}
