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

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.System.Logger.Level;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

import javax.management.MBeanServer;
import javax.management.MBeanServerFactory;
import javax.management.ObjectName;

/**
 * The Java agent in a server's own Java process: it sends that process's log lines to the process that runs the servers
 * ({@link LogHub}) and sets the levels chosen there. It never stops the process from starting.
 */
public class LogAgent {

	/** The bean parley-net's ServerVmMain registers once it has been given its settings */
	private static final String SERVER_PROCESS_BEAN = "us.bringardner.parley:type=ServerRunner";
	/** Lines waiting to be sent; more than this and new ones are left out, so logging never waits */
	private static final int WAITING = 2_000;

	/** @param args the port to connect to, a comma and the file that holds the secret */
	public static void premain(String args) {
		Thread t = new Thread(() -> {
			try {
				int comma = args.indexOf(',');
				waitForSettings();
				run(Integer.parseInt(args.substring(0, comma)), Files.readAllBytes(Paths.get(args.substring(comma + 1))));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (IOException | RuntimeException | LinkageError e) {
				System.err.println("This process's lines are not on the Logs page: " + e);
			}
		}, "AdminLogs-send");
		t.setDaemon(true);
		t.start();
	}

	/**
	 * The process gets its settings, the logging tool's among them, after it starts: using the logging tool before then
	 * would set it up without them. Asking for the management servers there are does not make one.
	 */
	private static void waitForSettings() throws InterruptedException {
		ObjectName name;
		try {
			name = new ObjectName(SERVER_PROCESS_BEAN);
		} catch (javax.management.MalformedObjectNameException e) {
			throw new IllegalStateException(e);
		}
		for (int i = 0; i < 6_000; i++) {
			for (MBeanServer server : MBeanServerFactory.findMBeanServer(null)) {
				if (server.isRegistered(name)) {
					return;
				}
			}
			Thread.sleep(10);
		}
	}

	static void run(int port, byte[] secret) throws IOException, InterruptedException {
		LogBackend backend = LogControl.backendFor(System.getLogger(LogAgent.class.getName()));
		if (backend == null) {
			System.err.println("This process's lines are not on the Logs page: its logging tool can't be managed");
			return;
		}
		ServerLevels levels = new ServerLevels();
		BlockingQueue<Object[]> waiting = new ArrayBlockingQueue<>(WAITING);
		try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
			DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
			DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
			// collect from now on: lines written while the two introduce themselves are kept
			backend.attach((time, level, logger, thread, message, error) -> waiting
					.offer(new Object[] { time, level, logger, thread, message, error }), levels);
			Thread sender = Thread.currentThread();
			try {
				out.write(secret);
				List<String> files = backend.files();
				out.writeInt(files.size());
				for (String file : files) {
					LogWire.write(out, file);
				}
				out.flush();
				readLevels(in, levels);
				Thread reader = new Thread(() -> {
					try {
						while (true) {
							readLevels(in, levels);
						}
					} catch (IOException e) {
						// the other process is gone
						sender.interrupt();
					}
				}, "AdminLogs-levels");
				reader.setDaemon(true);
				reader.start();
				while (true) {
					send(out, waiting.take());
					if (waiting.isEmpty()) {
						out.flush();
					}
				}
			} finally {
				backend.detach();
			}
		}
	}

	private static void send(DataOutputStream out, Object[] line) throws IOException {
		out.writeLong((Long) line[0]);
		LogWire.write(out, ((Level) line[1]).name());
		LogWire.write(out, (String) line[2]);
		LogWire.write(out, (String) line[3]);
		LogWire.write(out, (String) line[4]);
		Throwable error = (Throwable) line[5];
		String trace = "";
		if (error != null) {
			StringWriter w = new StringWriter();
			error.printStackTrace(new PrintWriter(w));
			trace = w.toString();
		}
		LogWire.write(out, trace);
	}

	private static void readLevels(DataInputStream in, ServerLevels levels) throws IOException {
		List<String> names = new ArrayList<>();
		for (int i = in.readInt(); i > 0; i--) {
			names.add(LogWire.read(in));
		}
		levels.setNames(names);
		java.util.Map<String, Level> chosen = new java.util.HashMap<>();
		for (int i = in.readInt(); i > 0; i--) {
			String server = LogWire.read(in);
			chosen.put(server, Level.valueOf(LogWire.read(in)));
		}
		levels.replace(chosen);
	}
}
