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

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * What a separate Java process and the process that runs the servers say to each other ({@link LogAgent} and
 * {@link LogHub}). Text is sent as its length and UTF-8 bytes: a stack trace can be longer than
 * {@link DataOutputStream#writeUTF} allows.
 */
final class LogWire {

	/** A message or stack trace longer than this is cut before it is sent */
	static final int MAX_CHARS = 10_000;
	/** Nothing longer than this is read, so a broken or unknown sender can't use up the memory */
	private static final int MAX_BYTES = MAX_CHARS * 4;

	static void write(DataOutputStream out, String text) throws IOException {
		String s = text == null ? "" : text;
		byte[] bytes = (s.length() > MAX_CHARS ? s.substring(0, MAX_CHARS) : s).getBytes(StandardCharsets.UTF_8);
		out.writeInt(bytes.length);
		out.write(bytes);
	}

	static String read(DataInputStream in) throws IOException {
		int length = in.readInt();
		if (length < 0 || length > MAX_BYTES) {
			throw new IOException("Not a log connection");
		}
		byte[] bytes = new byte[length];
		in.readFully(bytes);
		return new String(bytes, StandardCharsets.UTF_8);
	}

	private LogWire() {
	}
}
