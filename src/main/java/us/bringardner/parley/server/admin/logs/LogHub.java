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
import java.io.OutputStream;
import java.lang.System.Logger.Level;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/**
 * Where servers that run in their own Java process send their lines. Each of those processes is started with a Java agent
 * ({@link LogAgent}) that connects here, on the loopback address, and proves it was started by this process with a secret
 * kept in a file only this account can read. Lines go one way; the chosen levels go the other.
 */
public class LogHub implements AutoCloseable {

	private static final int HELLO_MILLIS = 10_000;
	/** How often the two files are looked for: a system may clear old files from its temporary folder */
	private static final int CHECK_MILLIS = 5_000;

	private final LogControl control;
	private final List<Connection> connections = new CopyOnWriteArrayList<>();
	private ServerSocket server;
	private byte[] secret;
	private Path secretFile;
	private Path agentJar;
	private volatile boolean closed;

	/** One process's connection */
	private static class Connection {
		Socket socket;
		DataOutputStream out;
		List<String> files = new ArrayList<>();
	}

	LogHub(LogControl control) {
		this.control = control;
	}

	/** Listen, and write the agent's two files */
	void start() throws IOException {
		byte[] random = new byte[32];
		new SecureRandom().nextBytes(random);
		StringBuilder hex = new StringBuilder();
		for (byte b : random) {
			hex.append(String.format("%02x", b & 0xff));
		}
		secret = hex.toString().getBytes(StandardCharsets.US_ASCII);
		// a temporary file is made readable and writable by its owner only
		secretFile = Files.createTempFile("parley-admin-logs", ".key");
		agentJar = Files.createTempFile("parley-admin-logs", ".jar");
		secretFile.toFile().deleteOnExit();
		agentJar.toFile().deleteOnExit();
		writeSecret();
		writeJar();
		server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
		thread("AdminLogs-accept", this::accept);
		thread("AdminLogs-files", this::keepFiles);
	}

	/** @return the Java option that makes a process send its lines here */
	public String javaOption() {
		return "-javaagent:" + agentJar + "=" + server.getLocalPort() + "," + secretFile;
	}

	/** @return how many processes are sending their lines */
	int processes() {
		return connections.size();
	}

	/** @return the log files those processes write to */
	List<String> files() {
		List<String> ret = new ArrayList<>();
		connections.forEach(c -> ret.addAll(c.files));
		return ret;
	}

	/** Give every process the server names and the chosen levels */
	void sendLevels() {
		connections.forEach(this::sendLevels);
	}

	private void sendLevels(Connection c) {
		try {
			synchronized (c) {
				List<String> names = control.levels().names();
				c.out.writeInt(names.size());
				for (String name : names) {
					LogWire.write(c.out, name);
				}
				Map<String, Level> chosen = control.levels().chosen();
				c.out.writeInt(chosen.size());
				for (Map.Entry<String, Level> e : chosen.entrySet()) {
					LogWire.write(c.out, e.getKey());
					LogWire.write(c.out, e.getValue().name());
				}
				c.out.flush();
			}
		} catch (IOException e) {
			drop(c);
		}
	}

	private void accept() {
		while (!closed) {
			try {
				Socket socket = server.accept();
				thread("AdminLogs-process", () -> serve(socket));
			} catch (IOException e) {
				if (!closed) {
					System.err.println("The Logs page can't hear from other Java processes: " + e);
				}
				return;
			}
		}
	}

	private void serve(Socket socket) {
		Connection c = new Connection();
		c.socket = socket;
		try {
			socket.setSoTimeout(HELLO_MILLIS);
			DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
			byte[] given = new byte[secret.length];
			in.readFully(given);
			if (!MessageDigest.isEqual(secret, given)) {
				return;
			}
			for (int i = in.readInt(); i > 0 && c.files.size() < 100; i--) {
				c.files.add(LogWire.read(in));
			}
			c.out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
			socket.setSoTimeout(0);
			connections.add(c);
			sendLevels(c);
			while (!closed) {
				long time = in.readLong();
				Level level = Level.valueOf(LogWire.read(in));
				String logger = LogWire.read(in);
				String thread = LogWire.read(in);
				String message = LogWire.read(in);
				String error = LogWire.read(in);
				control.add(time, level, logger, thread, message, error.isEmpty() ? null : error);
			}
		} catch (IOException | IllegalArgumentException e) {
			// the process ended, or whatever connected is not one of ours
		} finally {
			drop(c);
		}
	}

	private void drop(Connection c) {
		connections.remove(c);
		try {
			c.socket.close();
		} catch (IOException e) {
			// it is gone either way
		}
	}

	private void writeSecret() throws IOException {
		Files.write(secretFile, secret);
	}

	private void writeJar() throws IOException {
		Manifest manifest = new Manifest();
		manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
		manifest.getMainAttributes().putValue("Premain-Class", LogAgent.class.getName());
		// only the manifest: the class is on the process's class path, which is this one's
		try (OutputStream out = Files.newOutputStream(agentJar); JarOutputStream jar = new JarOutputStream(out, manifest)) {
			jar.flush();
		}
	}

	/** A process can't start without the agent's jar, so put the files back if they are cleared away */
	private void keepFiles() {
		while (!closed) {
			try {
				Thread.sleep(CHECK_MILLIS);
				if (!Files.exists(agentJar)) {
					writeJar();
				}
				if (!Files.exists(secretFile)) {
					// made again for its owner only
					Files.createFile(secretFile, java.nio.file.attribute.PosixFilePermissions
							.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
					writeSecret();
				}
			} catch (InterruptedException e) {
				return;
			} catch (IOException | UnsupportedOperationException e) {
				System.err.println("The Logs page's files can't be written again: " + e);
			}
		}
	}

	private static Thread thread(String name, Runnable run) {
		Thread t = new Thread(run, name);
		t.setDaemon(true);
		t.start();
		return t;
	}

	@Override
	public void close() {
		closed = true;
		try {
			if (server != null) {
				server.close();
			}
			connections.forEach(this::drop);
			Files.deleteIfExists(secretFile);
			Files.deleteIfExists(agentJar);
		} catch (IOException e) {
			// ending anyway
		}
	}
}
