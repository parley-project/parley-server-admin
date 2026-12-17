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
		assertTrue(attributes.values().stream().noneMatch(v -> v instanceof String), "no password is kept in the session");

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
	void theFirstAdministratorIsMadeOnceThroughTheAccess() throws Exception {
		JmxManagerAccess access = new JmxManagerAccess(port);
		assertFalse(access.needsFirstAdministrator(), "this process has an administrator");
		assertEquals(401, assertThrows(ManagerException.class, () -> access.firstAdministrator(session, "mallory@example.com", "pw")).getStatus());

		// a process of its own with no users at all
		FileSource dir = FileSourceFactory.fileProxyFactory.createFileSource(tempDir.toString()).getChild("second");
		dir.mkdirs();
		FileSource users = dir.getChild("users.txt");
		try (java.io.OutputStream out = users.getOutputStream()) {
			out.write("# nobody yet\n".getBytes("UTF-8"));
		}
		FileUserRegistry empty = new FileUserRegistry();
		empty.initialize(users);
		ServerManager second = new ServerManager(dir.getChild("record"), List.of(new ServerManager.ServerType("SampleServer", "SampleServer", "", SampleServer::new)));
		second.setUserRegistry(empty);
		int port2;
		try (ServerSocket s = new ServerSocket(0)) {
			port2 = s.getLocalPort();
		}
		connection.close(); // the one MBean name is the first process's: it goes, so the second can use it
		javax.management.MBeanServer mbs = java.lang.management.ManagementFactory.getPlatformMBeanServer();
		javax.management.ObjectName name = new javax.management.ObjectName(ServerManagerMBean.OBJECT_NAME);
		if (mbs.isRegistered(name)) {
			mbs.unregisterMBean(name);
		}
		ServerManagerMain.Connection c2 = ServerManagerMain.open(second, port2, ServerManagerMain.authenticator(empty));
		try {
			JmxManagerAccess access2 = new JmxManagerAccess(port2);
			assertTrue(access2.needsFirstAdministrator());
			assertEquals(401, assertThrows(ManagerException.class, () -> access2.signIn(session, "alice@example.com", "pw-one")).getStatus());
			access2.firstAdministrator(session, "alice@example.com", "pw-one");
			ServerManagerMBean m = access2.manager(session);
			assertEquals("alice@example.com", m.users().get(0).getName());
			assertTrue(attributes.values().stream().noneMatch(v -> v instanceof String), "no password is kept in the session");
			assertFalse(access2.needsFirstAdministrator());
			assertEquals(401, assertThrows(ManagerException.class, () -> access2.firstAdministrator(session, "mallory@example.com", "pw-two")).getStatus());
			access2.signOut(session);
			access2.signIn(session, "alice@example.com", "pw-one");
			access2.signOut(session);
		} finally {
			c2.close();
			if (mbs.isRegistered(name)) {
				mbs.unregisterMBean(name);
			}
			second.close();
			empty.close();
		}
	}

	@Test
	void aProcessThatIsNotThereNeedsNoAdministrator() throws Exception {
		int dead;
		try (ServerSocket s = new ServerSocket(0)) {
			dead = s.getLocalPort();
		}
		assertFalse(new JmxManagerAccess(dead).needsFirstAdministrator());
	}
}
