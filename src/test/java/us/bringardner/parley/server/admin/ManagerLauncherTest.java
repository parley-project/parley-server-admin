package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import jakarta.servlet.http.HttpSession;
import us.bringardner.parley.net.server.ServerManagerMBean;

/** Finding the process that runs the servers, and starting one that keeps nothing on a disk until the data store is chosen. */
class ManagerLauncherTest {

	@TempDir
	Path tempDir;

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

	private static int freePort() throws Exception {
		try (ServerSocket s = new ServerSocket(0)) {
			return s.getLocalPort();
		}
	}

	private long filesUnder(Path p) throws Exception {
		try (Stream<Path> s = Files.walk(p)) {
			return s.filter(Files::isRegularFile).count();
		}
	}

	@Test
	void aPortThatAnswersIsReachableAndOneThatDoesNotIsNot() throws Exception {
		int dead = freePort();
		ManagerLauncher launcher = new ManagerLauncher(dead, tempDir.resolve("s.properties").toString(), false, List.of());
		assertFalse(launcher.isReachable());
		try (ServerSocket open = new ServerSocket(0)) {
			assertTrue(new ManagerLauncher(open.getLocalPort(), "x", false, List.of()).isReachable());
		}
	}

	@Test
	void whereASystemServiceStartsItThePageNeverDoes() throws Exception {
		ManagerLauncher launcher = new ManagerLauncher(freePort(), tempDir.resolve("s.properties").toString(), true, List.of("x"));
		assertFalse(launcher.canStart());
		ManagerException e = assertThrows(ManagerException.class, launcher::start);
		assertEquals(409, e.getStatus());
		assertTrue(e.getMessage().contains("system service"), e.getMessage());
	}

	@Test
	void anAnsweringProcessIsNotStartedAgain() throws Exception {
		try (ServerSocket open = new ServerSocket(0)) {
			ManagerLauncher launcher = new ManagerLauncher(open.getLocalPort(), "x", false, List.of());
			assertFalse(launcher.start(), "it was there");
		}
	}

	@Test
	void aStartedProcessWritesNothingUntilTheDataStoreIsSet() throws Exception {
		int port = freePort();
		Path settings = tempDir.resolve("admin").resolve("settings.properties");
		ManagerLauncher launcher = new ManagerLauncher(port, settings.toString(), false, null);
		try {
			assertTrue(launcher.start(), "it was not there, and now is");
			assertTrue(launcher.isReachable());
			assertFalse(launcher.start(), "a second call finds it");
			assertEquals(0, filesUnder(tempDir), "no file anywhere");

			JmxManagerAccess access = new JmxManagerAccess(port);
			assertTrue(access.needsFirstAdministrator());
			access.firstAdministrator(session, "alice@example.com", "pw-one");
			ServerManagerMBean m = access.manager(session);
			assertFalse(m.isConfigured());
			assertEquals("admin", m.getStartedBy(), "it says the page started it");
			assertEquals(0, filesUnder(tempDir), "the first administrator is in memory only");

			// the data store is chosen: the process reads the page's settings file and keeps what it runs there
			Path store = tempDir.resolve("store");
			Files.createDirectories(settings.getParent());
			Files.write(settings, ("dataStore=" + store + "\n").getBytes(StandardCharsets.UTF_8));
			assertTrue(m.reloadStore());
			assertTrue(m.isConfigured());
			assertEquals(store.resolve("manager").toString(), m.getFolder());
			assertTrue(m.isPrimaryDomainAdministrator(), "the person who made the first administrator still is one");
			access.signOut(session);
		} finally {
			launcher.destroyStarted();
		}
		assertFalse(launcher.isReachable(), "the process this test started is gone");
	}
}
