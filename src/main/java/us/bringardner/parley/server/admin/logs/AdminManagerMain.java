/**
 * Copyright 1998-2026 Tony Bringardner
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 *
 *	@author Tony Bringardner
 */
package us.bringardner.parley.server.admin.logs;

import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import javax.management.ObjectName;
import javax.management.StandardMBean;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.logging.ParleyLogger;
import us.bringardner.parley.net.server.ServerMain;
import us.bringardner.parley.net.server.ServerManager;
import us.bringardner.parley.net.server.ServerManagerMain;

/**
 * Starts the process that runs the servers, with control of its logs: sets up {@link LogControl} and then starts
 * {@link ServerManagerMain} with the same arguments. The administration starts the process with this; a system service
 * that starts it names this class instead of {@code ServerManagerMain} to have the Logs page.
 */
public class AdminManagerMain {

	/** The file the lines of the Logs page are written to; none when empty */
	public static final String PROPERTY_LOG_FILE = "parley.admin.logFile";
	/** The size at which it is renamed and a new one started, such as 10M (the default) */
	public static final String PROPERTY_LOG_FILE_MAX_SIZE = "parley.admin.logFileMaxSize";
	/** How many old files are kept, 5 by default */
	public static final String PROPERTY_LOG_FILE_COUNT = "parley.admin.logFileCount";

	public static void main(String[] args) throws Exception {
		// --version and the manager's one-time commands run nothing
		if (args.length == 0) {
			install();
		}
		ServerManagerMain.main(args);
	}

	/** Set up the log control and offer it on the process's management connection */
	static void install() {
		try {
			LogControl control = new LogControl(LogControl.backendFor(System.getLogger(AdminManagerMain.class.getName())),
					AdminManagerMain::serverNames, () -> System.getProperty(ServerManagerMain.PROPERTY_DATA_STORE, ""));
			writeFile(control);
			control.start();
			ManagementFactory.getPlatformMBeanServer().registerMBean(new StandardMBean(control, LogControlMBean.class),
					new ObjectName(LogControlMBean.OBJECT_NAME));
			followOtherProcesses(control);
			loadWhenKnown(control);
		} catch (Exception | LinkageError e) {
			// the servers run without it
			System.err.println("The Logs page is not available: " + e);
		}
	}

	/**
	 * Write the lines to the file the setting {@value #PROPERTY_LOG_FILE} names, when there is one. The settings file
	 * is preferred to a system property, so what a service's start line names can be changed, or turned off with an
	 * empty value.
	 */
	private static void writeFile(LogControl control) {
		try {
			String path = setting(PROPERTY_LOG_FILE, "");
			if (path.isEmpty()) {
				return;
			}
			long size = ParleyLogger.parseSize(setting(PROPERTY_LOG_FILE_MAX_SIZE, "10M"));
			int count = Integer.parseInt(setting(PROPERTY_LOG_FILE_COUNT, "5"));
			control.writeTo(path, size, count);
		} catch (IOException | RuntimeException e) {
			System.err.println("The log file is not being written: " + e);
		}
	}

	private static String setting(String name, String otherwise) throws IOException {
		String ret = fromSettingsFile(name);
		if (ret == null) {
			ret = System.getProperty(name, otherwise);
		}
		return ret.trim();
	}

	/**
	 * Servers with a VM name run in their own Java process: give each one the agent that sends its lines here, through the
	 * manager's setting for the Java options of every such process. A value a deployer gave that setting is kept.
	 */
	private static void followOtherProcesses(LogControl control) {
		try {
			String given = System.getProperty(ServerManagerMain.PROPERTY_JAVA_OPTIONS);
			if (given == null) {
				// ServerManagerMain reads its settings file later, and only for what is not set by then
				given = fromSettingsFile(ServerManagerMain.PROPERTY_JAVA_OPTIONS);
				if (given == null) {
					given = "";
				}
			}
			String agent = '"' + control.startHub().javaOption() + '"';
			System.setProperty(ServerManagerMain.PROPERTY_JAVA_OPTIONS,
					given.trim().isEmpty() ? agent : given + " " + agent);
		} catch (IOException | RuntimeException e) {
			System.err.println("Servers in their own Java process won't be on the Logs page: " + e);
		}
	}

	/** @return the value in the settings file; null when it has none */
	private static String fromSettingsFile(String name) throws IOException {
		FileSource file = ServerMain.confDir().getChild(ServerManagerMain.SETTINGS_FILE);
		if (!file.exists()) {
			return null;
		}
		Properties p = new Properties();
		try (InputStreamReader in = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8)) {
			p.load(in);
		}
		return p.getProperty(name);
	}

	/**
	 * The saved levels are wanted as the servers start, but a process a system service starts learns where the data store is
	 * from its settings file, which ServerManagerMain reads: wait for it, for a while.
	 */
	private static void loadWhenKnown(LogControl control) {
		Thread t = new Thread(() -> {
			try {
				for (int i = 0; i < 600 && System.getProperty(ServerManagerMain.PROPERTY_DATA_STORE, "").isEmpty(); i++) {
					Thread.sleep(50);
				}
				if (!System.getProperty(ServerManagerMain.PROPERTY_DATA_STORE, "").isEmpty()) {
					control.load();
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (RuntimeException | LinkageError e) {
				System.err.println("The saved log levels were not applied: " + e);
			}
		}, "AdminLogs-load");
		t.setDaemon(true);
		t.start();
	}

	private static Map<String, String> serverNames() {
		Map<String, String> ret = new LinkedHashMap<>();
		for (ServerManager.ServerType type : ServerManager.discover()) {
			try {
				ret.put(type.getId(), type.newServer().getName());
			} catch (RuntimeException | LinkageError e) {
				// a server that can't be made has no logs
			}
		}
		return ret;
	}
}
