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

/**
 * What the web application asks the process that runs the servers about its logs, over the same connection as
 * everything else. Answers are JSON.
 */
public interface LogControlMBean {

	/** The name it is registered under */
	String OBJECT_NAME = "us.bringardner.parley:type=AdminLogs";

	/**
	 * @return {@code {"tool":name or null,"problem":text or null,"files":[...],"last":number,
	 *         "names":{server type:server name},"levels":{server name:level}}}
	 */
	String status();

	/**
	 * @param after   only lines after this number (0 for all)
	 * @param least   the least important level: error, warn, info, debug or empty for all
	 * @param servers server names separated by commas; empty for every line
	 * @param text    only lines that contain this; empty for every line
	 * @return {@code {"last":number,"lines":[...]}}, at most the newest 500
	 */
	String lines(long after, String least, String servers, String text);

	/** The most {@link #read} returns at once */
	int MAX_READ = 256 * 1024;

	/** @return {@code [{"path","size"}]}: the log files that can be read, each followed by its older files */
	String files();

	/**
	 * @param path   one that {@link #files()} lists
	 * @param offset where to start
	 * @param length at most this many bytes, and never more than {@link #MAX_READ}
	 * @return them; none at the end of the file
	 * @throws IllegalArgumentException if the path is not one of the log files
	 */
	byte[] read(String path, long offset, int length);

	/**
	 * @param server a server's name
	 * @param level  error, warn, info or debug; empty to go back to the logging tool's configuration
	 */
	void setLevel(String server, String level);
}
