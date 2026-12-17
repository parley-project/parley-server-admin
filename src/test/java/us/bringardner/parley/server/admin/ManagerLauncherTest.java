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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import jakarta.servlet.http.HttpSession;
import us.bringardner.parley.net.server.ServerManagerMBean;

/** Finding the process that runs the servers, and starting one with the values the page was deployed with. */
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

	private DeploySettings settings() {
		return new DeploySettings(tempDir.resolve("store").toString(), Map.of(DeploySettings.REGISTRY,
				"us.bringardner.parley.net.server.FileUserRegistry", DeploySettings.REGISTRY + ".file", tempDir.resolve("users.txt").toString()));
	}

	@Test
	void aPortThatAnswersIsReachableAndOneThatDoesNotIsNot() throws Exception {
		int dead = freePort();
		ManagerLauncher launcher = new ManagerLauncher(dead, settings(), false, List.of());
		assertFalse(launcher.isReachable());
		try (ServerSocket open = new ServerSocket(0)) {
			assertTrue(new ManagerLauncher(open.getLocalPort(), settings(), false, List.of()).isReachable());
		}
	}

	@Test
	void whereASystemServiceStartsItThePageNeverDoes() throws Exception {
		ManagerLauncher launcher = new ManagerLauncher(freePort(), settings(), true, List.of("x"));
		assertFalse(launcher.canStart());
		ManagerException e = assertThrows(ManagerException.class, launcher::start);
		assertEquals(409, e.getStatus());
		assertTrue(e.getMessage().contains("system service"), e.getMessage());
	}

	@Test
	void anAnsweringProcessIsNotStartedAgain() throws Exception {
		try (ServerSocket open = new ServerSocket(0)) {
			ManagerLauncher launcher = new ManagerLauncher(open.getLocalPort(), settings(), false, List.of());
			assertFalse(launcher.start(), "it was there");
		}
	}

	@Test
	void aProcessIsNotStartedWithoutTheValuesItNeeds() throws Exception {
		ManagerLauncher launcher = new ManagerLauncher(freePort(), new DeploySettings("", Map.of()), false, List.of("x"));
		ManagerException e = assertThrows(ManagerException.class, launcher::start);
		assertEquals(409, e.getStatus());
		assertTrue(e.getMessage().contains(DeploySettings.DATA_STORE), e.getMessage());
	}

	@Test
	void aStartedProcessRunsWithTheValuesThePageWasDeployedWith() throws Exception {
		int port = freePort();
		// the registry is a users file, made by the person who installs it: an administrator of the primary domain
		Files.write(tempDir.resolve("users.txt"), ("domain: example.com , primary=true\nalice@example.com , pw-one , admin\n")
				.getBytes(StandardCharsets.UTF_8));
		DeploySettings settings = settings();
		ManagerLauncher launcher = new ManagerLauncher(port, settings, false, null);
		try {
			assertTrue(launcher.start(), "it was not there, and now is");
			assertTrue(launcher.isReachable());
			assertFalse(launcher.start(), "a second call finds it");

			JmxManagerAccess access = new JmxManagerAccess(port);
			assertThrows(ManagerException.class, () -> access.signIn(session, "alice@example.com", "wrong"));
			access.signIn(session, "alice@example.com", "pw-one");
			ServerManagerMBean m = access.manager(session);
			assertEquals("admin", m.getStartedBy(), "it says the page started it");
			assertEquals(settings.getDataStore(), m.getDataStore());
			assertEquals(Path.of(settings.getDataStore()).resolve("manager").toString(), m.getFolder());
			assertEquals("example.com", m.primaryDomain());
			assertTrue(m.isPrimaryDomainAdministrator());
			assertEquals(List.of(), settings.differences(m.getDataStore(), m.getRegistryValues()), "the two agree");
			access.signOut(session);
		} finally {
			launcher.destroyStarted();
		}
		assertFalse(launcher.isReachable(), "the process this test started is gone");
	}
}
