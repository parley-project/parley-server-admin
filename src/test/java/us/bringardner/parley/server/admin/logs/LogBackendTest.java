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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import us.bringardner.parley.logging.ParleyLogger;

/** Each tool: the lines arrive, and a server's level turns its lines up or down and leaves the others alone */
public class LogBackendTest {

	private static final List<String> EXPECTED = List.of("[Ftp-1] ftp debug", "[Smtp-1] smtp error", "other warn");

	private static List<String> run(LogBackend tool, Runnable lines) {
		List<String> got = new ArrayList<>();
		ServerLevels levels = new ServerLevels();
		tool.attach((time, level, logger, thread, message, error) -> {
			if (logger.startsWith("backendtest")) {
				got.add(message);
			}
		}, levels);
		try {
			levels.set("Ftp", Level.DEBUG);
			levels.set("Smtp", Level.ERROR);
			lines.run();
		} finally {
			tool.detach();
		}
		return got;
	}

	@Test
	public void parley() {
		ParleyLogger log = new ParleyLogger("backendtest.parley", Level.WARNING);
		log.setOut(new PrintStream(new ByteArrayOutputStream()));
		log.setErr(log.getOut());
		assertEquals(EXPECTED, run(new ParleyBackend(), () -> {
			log.log(Level.DEBUG, "[Ftp-1] ftp debug");
			log.log(Level.WARNING, "[Smtp-1] smtp warn");
			log.log(Level.ERROR, "[Smtp-1] smtp error");
			log.log(Level.DEBUG, "other debug");
			log.log(Level.WARNING, "other warn");
		}));
	}

	@Test
	public void logback() {
		ch.qos.logback.classic.LoggerContext context = (ch.qos.logback.classic.LoggerContext) LoggerFactory.getILoggerFactory();
		context.reset(); // no appenders: nothing is printed
		context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).setLevel(ch.qos.logback.classic.Level.WARN);
		org.slf4j.Logger log = LoggerFactory.getLogger("backendtest.logback");
		LogbackBackend tool = new LogbackBackend();
		List<String> got = run(tool, () -> {
			assertTrue(log.isDebugEnabled());
			log.debug("[Ftp-1] ftp debug");
			log.warn("[Smtp-1] smtp warn");
			log.error("[Smtp-1] smtp error");
			log.debug("other debug");
			// a configuration that is read again keeps feeding the page
			context.reset();
			context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).setLevel(ch.qos.logback.classic.Level.WARN);
			log.warn("other warn");
		});
		assertEquals(EXPECTED, got);
	}

	@Test
	public void log4j() {
		org.apache.logging.log4j.core.config.Configurator.setRootLevel(org.apache.logging.log4j.Level.WARN);
		org.apache.logging.log4j.Logger log = LogManager.getLogger("backendtest.log4j");
		assertEquals(EXPECTED, run(new Log4jBackend(), () -> {
			assertTrue(log.isDebugEnabled());
			log.debug("[Ftp-1] ftp debug");
			log.warn("[Smtp-1] smtp warn");
			log.error("[Smtp-1] smtp error", new Exception("x"));
			log.debug("other debug");
			log.warn("other warn");
		}));
	}
}
