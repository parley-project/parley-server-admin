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

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.System.Logger.Level;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The newest lines, held in memory. It never logs: what it is given comes from the logging tool. */
public class LogStore {

	/** A message or stack trace longer than this is cut, so the memory used has a limit */
	private static final int MAX_TEXT = 8_000;

	/** One line */
	public static class Line {
		public long seq;
		public long time;
		/** ERROR, WARN, INFO, DEBUG or TRACE */
		public String level;
		/** The server it belongs to; empty for none */
		public String server;
		public String logger;
		public String thread;
		public String message;
		/** The stack trace, or null */
		public String error;
		transient int severity;
	}

	private final Deque<Line> lines = new ArrayDeque<>();
	private final int capacity;
	private long seq;

	public LogStore(int capacity) {
		this.capacity = capacity;
	}

	public void add(long time, Level level, String server, String logger, String thread, String message, Throwable error) {
		String trace = null;
		if (error != null) {
			StringWriter w = new StringWriter();
			error.printStackTrace(new PrintWriter(w));
			trace = w.toString();
		}
		addTraced(time, level, server, logger, thread, message, trace);
	}

	/** As {@link #add}, with the stack trace already written out; null when there is none */
	public void addTraced(long time, Level level, String server, String logger, String thread, String message, String trace) {
		Line l = new Line();
		l.time = time;
		l.severity = level.getSeverity();
		l.level = level == Level.WARNING ? "WARN" : level.name();
		l.server = server == null ? "" : server;
		l.logger = logger == null ? "" : logger;
		l.thread = thread == null ? "" : thread;
		l.message = cut(message == null ? "" : message);
		if (trace != null) {
			l.error = cut(trace);
		}
		synchronized (lines) {
			l.seq = ++seq;
			lines.addLast(l);
			while (lines.size() > capacity) {
				lines.removeFirst();
			}
		}
	}

	private static String cut(String s) {
		return s.length() > MAX_TEXT ? s.substring(0, MAX_TEXT) + " …" : s;
	}

	/**
	 * @param after    only lines after this number (0 for all)
	 * @param least    the least important level to include
	 * @param servers  only these servers' lines; empty for every line
	 * @param text     only lines that contain this (any case); empty for every line
	 * @param limit    at most this many, the newest
	 * @return them, oldest first
	 */
	public List<Line> query(long after, Level least, Set<String> servers, String text, int limit) {
		String t = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
		List<Line> ret = new ArrayList<>();
		synchronized (lines) {
			Iterator<Line> it = lines.descendingIterator();
			while (it.hasNext() && ret.size() < limit) {
				Line l = it.next();
				if (l.seq <= after) {
					break;
				}
				if (l.severity < least.getSeverity() || (!servers.isEmpty() && !servers.contains(l.server))) {
					continue;
				}
				if (t.isEmpty() || has(l.message, t) || has(l.logger, t) || has(l.thread, t) || l.error != null && has(l.error, t)) {
					ret.add(l);
				}
			}
		}
		Collections.reverse(ret);
		return ret;
	}

	private static boolean has(String s, String lower) {
		return s.toLowerCase(Locale.ROOT).contains(lower);
	}

	/** @return the number of the newest line */
	public long lastSeq() {
		synchronized (lines) {
			return seq;
		}
	}
}
