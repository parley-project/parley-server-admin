package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import jakarta.servlet.http.HttpSession;
import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceFactory;
import us.bringardner.parley.net.server.FileUserRegistry;
import us.bringardner.parley.net.server.ServerManager;
import us.bringardner.parley.net.server.ServerManagerMBean;
import us.bringardner.parley.net.server.ServerManagerMain;

/** The sign in to a real process over JMX, with real accounts. */
class JmxManagerAccessTest {

	@TempDir
	Path tempDir;

	private FileUserRegistry registry;
	private ServerManager manager;
	private ServerManagerMain.Connection connection;
	private int port;
	private final Map<String, Object> attributes = new HashMap<>();

	/** a session that only keeps attributes */
	private final HttpSession session = (HttpSession) Proxy.newProxyInstance(getClass().getClassLoader(),
			new Class<?>[] { HttpSession.class }, (proxy, method, args) -> {
				switch (method.getName()) {
				case "getAttribute":
					return attributes.get(args[0]);
				case "setAttribute":
					attributes.put((String) args[0], args[1]);
					return null;
				case "removeAttribute":
					attributes.remove(args[0]);
					return null;
				default:
					throw new UnsupportedOperationException(method.getName());
				}
			});

	@BeforeEach
	void setUp() throws Exception {
		FileSource dir = FileSourceFactory.fileProxyFactory.createFileSource(tempDir.toString());
		FileSource users = dir.getChild("users.txt");
		try (java.io.OutputStream out = users.getOutputStream()) {
			out.write("admin , secret-pw , admin\nbob , bobs-pw , read\n".getBytes("UTF-8"));
		}
		registry = new FileUserRegistry();
		registry.initialize(users);
		manager = new ServerManager(dir.getChild("record"), List.of(new ServerManager.ServerType("SampleServer", "SampleServer", "", SampleServer::new)));
		manager.setUserRegistry(registry);
		try (ServerSocket s = new ServerSocket(0)) {
			port = s.getLocalPort();
		}
		connection = ServerManagerMain.open(manager, port, ServerManagerMain.authenticator(registry));
	}

	@AfterEach
	void tearDown() throws Exception {
		connection.close();
		javax.management.MBeanServer mbs = java.lang.management.ManagementFactory.getPlatformMBeanServer();
		javax.management.ObjectName name = new javax.management.ObjectName(ServerManagerMBean.OBJECT_NAME);
		if (mbs.isRegistered(name)) {
			mbs.unregisterMBean(name);
		}
		manager.close();
		registry.close();
	}

	@Test
	void anAdministratorSignsInAndOutAndOthersAreRefused() throws Exception {
		JmxManagerAccess access = new JmxManagerAccess(port);
		assertEquals(401, assertThrows(ManagerException.class, () -> access.manager(session)).getStatus());
		assertEquals(401, assertThrows(ManagerException.class, () -> access.signIn(session, "admin", "wrong")).getStatus());
		assertEquals(401, assertThrows(ManagerException.class, () -> access.signIn(session, "bob", "bobs-pw")).getStatus(),
				"a user without admin");
		assertEquals(401, assertThrows(ManagerException.class, () -> access.manager(session)).getStatus());

		access.signIn(session, "admin", "secret-pw");
		ServerManagerMBean m = access.manager(session);
		assertEquals("SampleServer", m.serverTypes().get(0).getId());
		// what the Java page reads and writes crosses the connection
		assertEquals(List.of(), m.setJavaSettings("", "", "-Xss1m"));
		assertEquals("-Xss1m", m.javaSettings().getOptions());
		assertTrue(m.checkJava(System.getProperty("java.home")).isOk());
		assertEquals("options", m.setJavaSettings("", "", "-jar").get(0).getKey());
		assertTrue(attributes.values().stream().noneMatch(v -> v instanceof String), "no password is kept in the session");

		// what the Java page reads and writes crosses the connection
		assertEquals(List.of(), m.setJavaSettings("mail", "", "-Xss1m"));
		assertEquals("mail", m.javaSettings().getVms().get(0).getName());
		assertTrue(m.javaSettings().getVms().get(0).getCommand().contains("-Xss1m"));
		assertTrue(m.checkJava(System.getProperty("java.home")).isOk());
		assertEquals("options", m.setJavaSettings("", "", "-jar").get(0).getKey());

		access.signOut(session);
		assertEquals(401, assertThrows(ManagerException.class, () -> access.manager(session)).getStatus());
	}

	@Test
	void aProcessThatIsNotThereIsSaidToBeUnreachable() throws Exception {
		int dead;
		try (ServerSocket s = new ServerSocket(0)) {
			dead = s.getLocalPort();
		}
		JmxManagerAccess access = new JmxManagerAccess(dead);
		ManagerException e = assertThrows(ManagerException.class, () -> access.signIn(session, "admin", "secret-pw"));
		assertEquals(503, e.getStatus());
		assertTrue(e.getMessage().contains(String.valueOf(dead)), e.getMessage());
	}

	@Test
	void aProcessThatIsNotSetUpSaysWhichSettingIsMissing() throws Exception {
		int port2;
		try (ServerSocket s = new ServerSocket(0)) {
			port2 = s.getLocalPort();
		}
		String problem = "the setting " + ServerManagerMain.PROPERTY_DATA_STORE + " (where the data store is) is missing";
		ServerManagerMain.Connection c2 = ServerManagerMain.open(null, port2, ServerManagerMain.refusing(problem));
		try {
			ManagerException e = assertThrows(ManagerException.class, () -> new JmxManagerAccess(port2).signIn(session, "admin", "secret-pw"));
			assertEquals(503, e.getStatus());
			assertTrue(e.getMessage().startsWith(ServerManagerMain.NOT_SET_UP), e.getMessage());
			assertTrue(e.getMessage().contains(ServerManagerMain.PROPERTY_DATA_STORE), e.getMessage());
		} finally {
			c2.close();
		}
	}

	@Test
	void noPasswordIsKeptInTheSession() throws Exception {
		JmxManagerAccess access = new JmxManagerAccess(port);
		access.signIn(session, "admin", "secret-pw");
		assertTrue(attributes.values().stream().noneMatch(v -> v instanceof String), "no password is kept in the session");

		access.signOut(session);
	}
}
