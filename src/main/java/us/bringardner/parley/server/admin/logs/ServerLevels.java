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

import java.lang.System.Logger.Level;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The level chosen for each server, and which server a line belongs to. A line belongs to a server by the session ID its
 * message starts with ({@code [FtpServer-15]}), whichever class wrote it, and by the thread's name when there is none. A
 * server with no chosen level is left to the logging tool's own configuration.
 */
public class ServerLevels {

	private final Map<String, Level> chosen = new ConcurrentHashMap<>();
	/** The names the servers give themselves */
	private volatile String[] names = new String[0];

	/** @param serverNames the names the servers give themselves */
	public void setNames(java.util.Collection<String> serverNames) {
		names = serverNames.stream().filter(n -> n != null && !n.isEmpty()).toArray(String[]::new);
	}

	/** @return the names the servers give themselves */
	public java.util.List<String> names() {
		return java.util.Arrays.asList(names);
	}

	/** Have exactly these chosen levels */
	public void replace(Map<String, Level> levels) {
		chosen.keySet().retainAll(levels.keySet());
		chosen.putAll(levels);
	}

	/**
	 * @param server a server's name
	 * @param level  its level, or null to leave it to the tool's configuration
	 */
	public void set(String server, Level level) {
		if (level == null) {
			chosen.remove(server);
		} else {
			chosen.put(server, level);
		}
	}

	/** @return the chosen levels by server name */
	public Map<String, Level> chosen() {
		return new java.util.TreeMap<>(chosen);
	}

	/** @return the server a line belongs to, or null when it belongs to none */
	public String serverOf(String thread, String message) {
		if (message != null && message.startsWith("[")) {
			int end = message.indexOf(']');
			int dash = end < 0 ? -1 : message.lastIndexOf('-', end);
			if (dash > 1 && end > dash + 1 && isNumber(message, dash + 1, end)) {
				return message.substring(1, dash);
			}
		}
		if (thread != null) {
			String found = null;
			for (String n : names) {
				if ((thread.equals(n) || thread.startsWith(n + "-")) && (found == null || n.length() > found.length())) {
					found = n;
				}
			}
			return found;
		}
		return null;
	}

	private static boolean isNumber(String s, int from, int to) {
		for (int i = from; i < to; i++) {
			if (!Character.isDigit(s.charAt(i))) {
				return false;
			}
		}
		return true;
	}

	/** @return true if some server's chosen level would let a line of this level through */
	public boolean mightWrite(Level level) {
		for (Level l : chosen.values()) {
			if (level.getSeverity() >= l.getSeverity()) {
				return true;
			}
		}
		return false;
	}

	/** @return TRUE to write the line, FALSE to drop it, null to leave it to the tool's configuration */
	public Boolean decide(Level level, String thread, String message) {
		if (chosen.isEmpty()) {
			return null;
		}
		String server = serverOf(thread, message);
		Level l = server == null ? null : chosen.get(server);
		return l == null ? null : level.getSeverity() >= l.getSeverity();
	}
}
