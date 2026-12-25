package us.bringardner.parley.server.admin;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import us.bringardner.parley.net.server.ServerManager;
import us.bringardner.parley.net.server.ServerManagerMain;

/**
 * Finds out whether the process that runs the servers is there, and starts one when it is not and nothing else is meant to
 * start it. The process is a separate program (so the servers keep running while this application is reloaded or Tomcat
 * is restarted by something else), started from the jars this application carries, with the Java that runs this
 * application. It is given the values this application was deployed with (the data store and the user registry, see
 * {@link DeploySettings}), so the two always agree; the values are on the command line of the process it starts, where other
 * users of the machine can see them, so a machine with other users starts the process as a system service instead.
 * <p>
 * Where a system service starts the process (the machine's own service manager, as on a server), this application must not
 * start a second one: the setting {@value #SYSTEM_MANAGER_PROPERTY} (in the settings file or a system property) says so.
 */
public class ManagerLauncher {

	/** The servlet context attribute that holds the {@link ManagerLauncher} */
	public static final String ATTRIBUTE = "us.bringardner.parley.server.admin.ManagerLauncher";

	/** The setting (in the settings file, or a system property) that says a system service starts the process, so this application never does: {@code true} */
	public static final String SYSTEM_MANAGER_PROPERTY = "parley.admin.systemManager";

	private static final int WAIT_MS = 30_000;

	private final int port;
	private final DeploySettings settings;
	private final boolean systemManager;
	private final List<String> classPath;
	private volatile Process started;

	/**
	 * @param port the port of the process's JMX connector
	 * @param settings the values this application was deployed with, which the process is started with
	 * @param systemManager true when a system service starts the process: this application then never does
	 * @param classPath what the process runs from; null for what this application runs from
	 */
	public ManagerLauncher(int port, DeploySettings settings, boolean systemManager, List<String> classPath) {
		this.port = port;
		this.settings = settings;
		this.systemManager = systemManager;
		this.classPath = classPath == null ? classPathOf(ManagerLauncher.class.getClassLoader()) : classPath;
	}

	/**
	 * The jars and folders of an unpacked application ({@code WEB-INF/classes} and the jars in {@code WEB-INF/lib}), then what
	 * its class loader says it runs from.
	 */
	public static List<String> classPathOf(String webInf, ClassLoader loader) {
		Set<String> found = new LinkedHashSet<>();
		if (webInf != null) {
			File classes = new File(webInf, "classes");
			if (classes.isDirectory()) {
				found.add(classes.getPath());
			}
			File[] jars = new File(webInf, "lib").listFiles((d, n) -> n.endsWith(".jar"));
			if (jars != null) {
				java.util.Arrays.sort(jars);
				for (File j : jars) {
					found.add(j.getPath());
				}
			}
		}
		found.addAll(classPathOf(loader));
		return new ArrayList<>(found);
	}

	/** @return true when something answers on the process's port of this machine */
	public boolean isReachable() {
		try (Socket s = new Socket()) {
			s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 500);
			return true;
		} catch (IOException e) {
			return false;
		}
	}

	/** @return true when this application may start the process (no system service is meant to) */
	public boolean canStart() {
		return !systemManager;
	}

	/**
	 * Start the process, unless one answers already, and wait until it does.
	 *
	 * @return true when this call started it, false when it was there
	 * @throws ManagerException 409 when a system service is meant to start it, 503 when it can't be started
	 */
	public synchronized boolean start() throws ManagerException {
		if (isReachable()) {
			return false;
		}
		if (systemManager) {
			throw new ManagerException(409, "A system service starts the process that runs the servers on this machine. Start that service (for example: systemctl start parley-manager)");
		}
		if (!settings.isComplete()) {
			throw new ManagerException(409, settings.missingMessage());
		}
		if (classPath.isEmpty()) {
			throw new ManagerException(503, "The process that runs the servers can't be started: there is nothing to run it from");
		}
		List<String> command = new ArrayList<>();
		command.add(new File(System.getProperty("java.home"), "bin" + File.separator + "java").getPath());
		for (java.util.Map.Entry<String, String> e : settings.forManager().entrySet()) {
			command.add("-D" + e.getKey() + "=" + e.getValue());
		}
		command.add("-D" + ServerManagerMain.PROPERTY_JMX_PORT + "=" + port);
		command.add("-D" + ServerManagerMain.PROPERTY_STARTED_BY + "=" + ServerManager.STARTED_BY_ADMIN);
		command.add("-cp");
		command.add(String.join(File.pathSeparator, classPath));
		// the manager, with control of its logs for the Logs page
		command.add(us.bringardner.parley.server.admin.logs.AdminManagerMain.class.getName());
		Process p;
		try {
			// what it prints goes where this application's own output goes: it writes no file
			p = new ProcessBuilder(command).inheritIO().start();
		} catch (IOException e) {
			throw new ManagerException(503, "The process that runs the servers can't be started: " + e.getMessage());
		}
		started = p;
		long end = System.currentTimeMillis() + WAIT_MS;
		while (System.currentTimeMillis() < end) {
			if (isReachable()) {
				return true;
			}
			if (!p.isAlive()) {
				throw new ManagerException(503, "The process that runs the servers stopped as it started (exit code " + p.exitValue() + "): see the application's log");
			}
			try {
				Thread.sleep(200);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new ManagerException(503, "Interrupted while the process that runs the servers started");
			}
		}
		throw new ManagerException(503, "The process that runs the servers did not answer on port " + port + " in " + (WAIT_MS / 1000) + " seconds");
	}

	/** Stop the process this object started (for a test: the application leaves it running, so servers outlive a reload). */
	void destroyStarted() {
		Process p = started;
		if (p != null) {
			p.destroy();
			try {
				p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/**
	 * The jars and folders a class loader runs from, in order, for a loader that can say (an application's own in Tomcat can;
	 * its parents are the web server's and are not wanted), else what the program runs from.
	 */
	static List<String> classPathOf(ClassLoader loader) {
		Set<String> found = new LinkedHashSet<>();
		if (loader instanceof URLClassLoader) {
			for (URL u : ((URLClassLoader) loader).getURLs()) {
				if ("file".equals(u.getProtocol())) {
					try {
						found.add(new File(u.toURI()).getPath());
					} catch (java.net.URISyntaxException | IllegalArgumentException e) {
						// not a path
					}
				}
			}
		}
		if (found.isEmpty()) {
			for (String s : System.getProperty("java.class.path", "").split(File.pathSeparator)) {
				if (!s.isEmpty()) {
					found.add(s);
				}
			}
		}
		return new ArrayList<>(found);
	}
}
