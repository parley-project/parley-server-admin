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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class LogControlTest {

	private static final Map<String, String> NAMES = Map.of("FtpServer", "FtpServer", "DnsServer", "DNS-Server");

	/** A tool that only remembers what it was attached with */
	private static class FakeBackend implements LogBackend {
		Sink sink;
		ServerLevels levels;
		boolean detached;

		@Override
		public String toolName() {
			return "Fake";
		}

		@Override
		public void attach(Sink to, ServerLevels chosen) {
			sink = to;
			levels = chosen;
		}

		@Override
		public List<String> files() {
			return List.of();
		}

		@Override
		public void detach() {
			detached = true;
		}
	}

	private static List<String> messages(LogControl c, String least, String servers, String text) throws Exception {
		List<String> ret = new ArrayList<>();
		for (JsonNode l : new ObjectMapper().readTree(c.lines(0, least, servers, text)).get("lines")) {
			ret.add(l.get("server").asText() + "|" + l.get("message").asText());
		}
		return ret;
	}

	@Test
	public void linesBelongToServersBySessionThenThread() throws Exception {
		FakeBackend tool = new FakeBackend();
		LogControl c = new LogControl(tool, () -> NAMES, () -> "");
		c.start();
		try {
			c.load();
			tool.sink.line(1, Level.INFO, "us.bringardner.parley.net.server.X", "virtual-1", "[DNS-Server-12] query", null);
			tool.sink.line(2, Level.WARNING, "a.B", "FtpServer-listener-retry", "no session", new Exception("why"));
			tool.sink.line(3, Level.DEBUG, "a.B", "main", "[not a session] text", null);
			assertEquals(List.of("DNS-Server|[DNS-Server-12] query", "FtpServer|no session", "|[not a session] text"), messages(c, "", "", ""));
			assertEquals(List.of("FtpServer|no session"), messages(c, "warn", "", ""));
			assertEquals(List.of("DNS-Server|[DNS-Server-12] query"), messages(c, "", "DNS-Server", ""));
			assertEquals(List.of("FtpServer|no session"), messages(c, "", "", "WHY"));
		} finally {
			c.stop();
		}
		assertTrue(tool.detached);
	}

	@Test
	public void aServersLevelIsKeptForTheNextStart(@TempDir java.nio.file.Path dir) {
		String store = dir.toUri().toString().startsWith("file:") ? dir.toString() : null;
		LogControl c = new LogControl(new FakeBackend(), () -> NAMES, () -> store);
		c.setLevel("FtpServer", "debug");
		FakeBackend next = new FakeBackend();
		LogControl again = new LogControl(next, () -> NAMES, () -> store);
		again.start();
		again.load();
		assertEquals(Boolean.TRUE, next.levels.decide(Level.DEBUG, "t", "[FtpServer-1] x"));
		assertNull(next.levels.decide(Level.DEBUG, "t", "[DNS-Server-1] x"));
		again.setLevel("FtpServer", "error");
		assertEquals(Boolean.FALSE, next.levels.decide(Level.WARNING, "t", "[FtpServer-1] x"));
		again.setLevel("FtpServer", "");
		assertNull(next.levels.decide(Level.WARNING, "t", "[FtpServer-1] x"));
		assertThrows(IllegalArgumentException.class, () -> again.setLevel("Nobody", "debug"));
		assertThrows(IllegalArgumentException.class, () -> again.setLevel("FtpServer", "loud"));
		assertTrue(again.status().contains("\"tool\":\"Fake\""));
	}

	@Test
	public void theStoreKeepsOnlyTheNewest() {
		LogStore s = new LogStore(3);
		for (int i = 1; i <= 5; i++) {
			s.add(i, Level.INFO, null, "l", "t", "m" + i, null);
		}
		assertEquals(3, s.query(0, Level.TRACE, Set.of(), "", 10).size());
		assertEquals("m5", s.query(4, Level.TRACE, Set.of(), "", 10).get(0).message);
	}

	@Test
	public void linesGoToAFileThatCanBeReadBack(@TempDir java.nio.file.Path folder) throws Exception {
		FakeBackend tool = new FakeBackend();
		LogControl c = new LogControl(tool, () -> NAMES, () -> "");
		java.nio.file.Path file = folder.resolve("sub").resolve("manager.log");
		java.nio.file.Files.writeString(folder.resolve("other.txt"), "not a log");
		c.writeTo(file.toString(), 200, 2);
		c.start();
		try {
			c.load();
			for (int i = 0; i < 6; i++) {
				tool.sink.line(1, Level.WARNING, "a.B", "main", "line " + i + " " + "x".repeat(60), null);
			}
			c.add(2, Level.ERROR, "a.C", "child", "from another process", "java.io.IOException: why");

			JsonNode files = new ObjectMapper().readTree(c.files());
			List<String> names = new ArrayList<>();
			files.forEach(f -> names.add(f.get("path").asText().substring(f.get("path").asText().lastIndexOf('/') + 1)));
			assertEquals(List.of("manager.log", "manager.log.1", "manager.log.2"), names);

			String newest = new String(c.read(file.toString(), 0, LogControlMBean.MAX_READ), "UTF-8");
			assertTrue(newest.contains("[child] ERROR a.C - from another process\njava.io.IOException: why\n"), newest);
			assertEquals(newest.substring(5), new String(c.read(file.toString(), 5, LogControlMBean.MAX_READ), "UTF-8"));
			assertThrows(IllegalArgumentException.class, () -> c.read(folder.resolve("other.txt").toString(), 0, 10));
			assertThrows(IllegalArgumentException.class, () -> c.read(file + "/../../other.txt", 0, 10));
		} finally {
			c.stop();
		}
	}
}
