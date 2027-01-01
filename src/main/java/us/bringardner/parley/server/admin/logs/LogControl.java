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
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.ObjectMapper;

import us.bringardner.parley.files.FileSource;

/**
 * The logs of the process that runs the servers: the newest lines, and the level of each server. The chosen levels are
 * kept in the file {@value #LEVELS_FILE} of the data store and applied again when the process starts.
 */
public class LogControl implements LogControlMBean {

	public static final String LEVELS_FILE = "admin-log-levels.properties";
	/** How many lines are kept */
	static final int CAPACITY = 5_000;
	static final int PAGE = 500;

	private static final ObjectMapper JSON = new ObjectMapper();

	private final LogStore store = new LogStore(CAPACITY);
	private final ServerLevels levels = new ServerLevels();
	private final LogBackend backend;
	private final Supplier<Map<String, String>> serverNames;
	private final Supplier<String> dataStore;
	private Map<String, String> names;
	private boolean loaded;
	private volatile String problem;
	private volatile LogHub hub;
	private volatile LogFile logFile;
	/** The most old log files that are looked for beside a log file */
	private static final int OLD_FILES = 100;

	/**
	 * @param backend     the logging tool; null when it is one that can't be managed
	 * @param serverNames the name each type of server gives itself, by the type's ID; asked when first needed
	 * @param dataStore   where the data store is; empty while that isn't known
	 */
	public LogControl(LogBackend backend, Supplier<Map<String, String>> serverNames, Supplier<String> dataStore) {
		this.backend = backend;
		this.serverNames = serverNames;
		this.dataStore = dataStore;
		if (backend == null) {
			problem = "The logging tool this process uses can't be managed from here. Parley logging, Logback and Log4j can.";
		}
	}

	/**
	 * Also write every line to a file
	 *
	 * @param path    the file
	 * @param maxSize the size at which it is renamed to path.1 and a new one started; 0 for no limit
	 * @param count   how many old files are kept
	 */
	public void writeTo(String path, long maxSize, int count) throws IOException {
		logFile = new LogFile(path, maxSize, count);
	}

	/** Start collecting lines */
	public void start() {
		if (backend != null) {
			backend.attach((time, level, logger, thread, message, error) -> {
				String trace = null;
				if (error != null) {
					StringWriter w = new StringWriter();
					error.printStackTrace(new PrintWriter(w));
					trace = w.toString();
				}
				add(time, level, logger, thread, message, trace);
			}, levels);
		}
	}

	/**
	 * Also take the lines of servers that run in their own Java process
	 *
	 * @return where they send them; its {@link LogHub#javaOption()} is to be given to each such process
	 */
	public LogHub startHub() throws IOException {
		LogHub ret = new LogHub(this);
		ret.start();
		hub = ret;
		return ret;
	}

	public void stop() {
		if (hub != null) {
			hub.close();
		}
		if (backend != null) {
			backend.detach();
		}
		if (logFile != null) {
			logFile.close();
		}
	}

	ServerLevels levels() {
		return levels;
	}

	/** A line from this process or another */
	void add(long time, Level level, String logger, String thread, String message, String trace) {
		store.addTraced(time, level, levels.serverOf(thread, message), logger, thread, message, trace);
		LogFile file = logFile;
		if (file != null) {
			file.write(time, level, logger, thread, message, trace);
		}
	}

	private void tellProcesses() {
		if (hub != null) {
			hub.sendLevels();
		}
	}

	/** @return the logging tool System.Logger writes to, or null when it is one that can't be managed */
	public static LogBackend backendFor(System.Logger logger) {
		String type = logger.getClass().getName();
		if (type.startsWith("us.bringardner.parley.logging.")) {
			return new ParleyBackend();
		}
		if (type.startsWith("org.apache.logging.log4j.")) {
			return new Log4jBackend();
		}
		if (type.startsWith("org.slf4j.")
				&& org.slf4j.LoggerFactory.getILoggerFactory().getClass().getName().startsWith("ch.qos.logback.")) {
			return new LogbackBackend();
		}
		return null;
	}

	/** Read the server names and the kept levels, once the data store is known */
	public synchronized void load() {
		if (names == null) {
			names = serverNames.get();
			levels.setNames(names.values());
		}
		String where = dataStore.get();
		if (loaded || where == null || where.trim().isEmpty()) {
			return;
		}
		try {
			FileSource file = levelsFile(where);
			if (file.exists()) {
				Properties p = new Properties();
				try (InputStream in = file.getInputStream()) {
					p.load(in);
				}
				for (String server : p.stringPropertyNames()) {
					levels.set(server, parse(p.getProperty(server)));
				}
			}
			loaded = true;
			tellProcesses();
		} catch (IOException | RuntimeException e) {
			problem = "The saved log levels can't be read: " + e.getMessage();
		}
	}

	private static FileSource levelsFile(String dataStore) throws IOException {
		return FileSource.of(dataStore).getChild(LEVELS_FILE);
	}

	static Level parse(String level) {
		switch (level == null ? "" : level.trim().toLowerCase(Locale.ROOT)) {
		case "error":
			return Level.ERROR;
		case "warn":
			return Level.WARNING;
		case "info":
			return Level.INFO;
		case "debug":
			return Level.DEBUG;
		default:
			return null;
		}
	}

	private static String word(Level level) {
		return level == Level.WARNING ? "warn" : level.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public String status() {
		load();
		Map<String, Object> ret = new LinkedHashMap<>();
		ret.put("tool", backend == null ? null : backend.toolName());
		ret.put("problem", problem);
		ret.put("files", logFiles());
		ret.put("processes", hub == null ? 0 : hub.processes());
		ret.put("last", store.lastSeq());
		ret.put("names", names);
		Map<String, String> chosen = new LinkedHashMap<>();
		levels.chosen().forEach((server, level) -> chosen.put(server, word(level)));
		ret.put("levels", chosen);
		return json(ret);
	}

	/** @return the log files the servers' lines are written to */
	private Set<String> logFiles() {
		Set<String> ret = new java.util.LinkedHashSet<>();
		LogFile own = logFile;
		if (own != null) {
			ret.add(own.path());
		}
		if (backend != null) {
			ret.addAll(backend.files());
		}
		if (hub != null) {
			ret.addAll(hub.files());
		}
		return ret;
	}

	/** @return each log file that is there, followed by its older files (name.1 is the newest of those), with sizes */
	private Map<String, Long> downloadable() {
		Map<String, Long> ret = new LinkedHashMap<>();
		for (String name : logFiles()) {
			try {
				add(ret, name);
				for (int i = 1; i <= OLD_FILES && add(ret, name + "." + i); i++) {
					// until one is missing
				}
			} catch (IOException e) {
				// a file that can't be looked at isn't offered
			}
		}
		return ret;
	}

	private static boolean add(Map<String, Long> to, String path) throws IOException {
		FileSource file = FileSource.of(path);
		if (!file.isFile()) {
			return false;
		}
		to.put(path, file.length());
		return true;
	}

	@Override
	public String files() {
		List<Map<String, Object>> ret = new ArrayList<>();
		downloadable().forEach((path, size) -> ret.add(Map.of("path", path, "size", size)));
		return json(ret);
	}

	@Override
	public byte[] read(String path, long offset, int length) {
		// only the log files: the path comes from a request
		if (!downloadable().containsKey(path)) {
			throw new IllegalArgumentException("There is no such log file");
		}
		try (InputStream in = FileSource.of(path).getInputStream(Math.max(0, offset))) {
			return in.readNBytes(Math.max(0, Math.min(length, MAX_READ)));
		} catch (IOException e) {
			throw new IllegalStateException("The log file can't be read: " + e.getMessage());
		}
	}

	@Override
	public String lines(long after, String least, String servers, String text) {
		load();
		Level min = parse(least);
		Set<String> only = servers == null ? Set.of()
				: Arrays.stream(servers.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
		long last = store.lastSeq();
		Map<String, Object> ret = new LinkedHashMap<>();
		ret.put("lines", store.query(after, min == null ? Level.TRACE : min, only, text, PAGE));
		ret.put("last", last);
		return json(ret);
	}

	@Override
	public synchronized void setLevel(String server, String level) {
		load();
		if (server == null || !names.containsValue(server)) {
			throw new IllegalArgumentException("There is no such server");
		}
		Level chosen = parse(level);
		if (chosen == null && level != null && !level.isEmpty()) {
			throw new IllegalArgumentException("There is no such level");
		}
		levels.set(server, chosen);
		tellProcesses();
		save();
	}

	private void save() {
		String where = dataStore.get();
		if (where == null || where.trim().isEmpty()) {
			return;
		}
		Properties p = new Properties();
		levels.chosen().forEach((server, level) -> p.setProperty(server, word(level)));
		try (OutputStream out = levelsFile(where).getOutputStream()) {
			p.store(out, "The log level of each server, set on the administration's Logs page");
		} catch (IOException e) {
			throw new IllegalStateException("The level is set, but it can't be saved for the next start: " + e.getMessage());
		}
	}

	private static String json(Object o) {
		try {
			return JSON.writeValueAsString(o);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}
}
