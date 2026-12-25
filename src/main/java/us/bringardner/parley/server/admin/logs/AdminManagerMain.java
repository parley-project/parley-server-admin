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

import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.management.ObjectName;
import javax.management.StandardMBean;

import us.bringardner.parley.net.server.ServerManager;
import us.bringardner.parley.net.server.ServerManagerMain;

/**
 * Starts the process that runs the servers, with control of its logs: sets up {@link LogControl} and then starts
 * {@link ServerManagerMain} with the same arguments. The administration starts the process with this; a system service
 * that starts it names this class instead of {@code ServerManagerMain} to have the Logs page.
 */
public class AdminManagerMain {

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
			control.start();
			ManagementFactory.getPlatformMBeanServer().registerMBean(new StandardMBean(control, LogControlMBean.class),
					new ObjectName(LogControlMBean.OBJECT_NAME));
			loadWhenKnown(control);
		} catch (Exception | LinkageError e) {
			// the servers run without it
			System.err.println("The Logs page is not available: " + e);
		}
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
