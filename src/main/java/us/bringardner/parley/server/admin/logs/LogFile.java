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

import java.io.File;
import java.io.IOException;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import us.bringardner.parley.logging.ParleyLogger;

/**
 * The file the lines of the Logs page are also written to, those of the servers in their own Java process included.
 * Only the process that runs the servers writes it, so it can be renamed safely when it grows too large. It never
 * logs: what it is given comes from the logging tool.
 */
class LogFile implements AutoCloseable {

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSxxx")
			.withZone(ZoneId.systemDefault());

	private final String path;
	private final ParleyLogger.LogFileStream out;

	LogFile(String path, long maxSize, int count) throws IOException {
		File file = new File(path).getAbsoluteFile();
		File folder = file.getParentFile();
		if (!folder.isDirectory() && !folder.mkdirs()) {
			throw new IOException("The folder " + folder + " can't be made");
		}
		this.path = file.getPath();
		out = new ParleyLogger.LogFileStream(file, maxSize, count);
	}

	String path() {
		return path;
	}

	/** One line, and its stack trace when there is one, in one write so it is never split between two files */
	void write(long time, Level level, String logger, String thread, String message, String trace) {
		StringBuilder line = new StringBuilder();
		line.append(TIME.format(Instant.ofEpochMilli(time))).append(" [").append(thread).append("] ")
				.append(level == Level.WARNING ? "WARN" : level.name()).append(' ').append(logger).append(" - ")
				.append(message).append('\n');
		if (trace != null) {
			line.append(trace);
			if (!trace.endsWith("\n")) {
				line.append('\n');
			}
		}
		try {
			out.write(line.toString().getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			// the stream reports it; the page still has the line
		}
	}

	@Override
	public void close() {
		try {
			out.close();
		} catch (IOException e) {
			// ending anyway
		}
	}
}
