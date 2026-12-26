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

import java.io.File;
import java.lang.management.ManagementFactory;
import java.net.Socket;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import javax.management.ObjectName;
import javax.management.StandardMBean;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/** A real second Java process, started with the agent, sends its lines */
public class LogHubTest {

	public interface MarkerMBean {
	}

	public static class Marker implements MarkerMBean {
	}

	/** Stands for a server's own process: it registers the bean the agent waits for, then logs until it is ended */
	public static class ServerProcess {
		public static void main(String[] args) throws Exception {
			ManagementFactory.getPlatformMBeanServer().registerMBean(new StandardMBean(new Marker(), MarkerMBean.class),
					new ObjectName("us.bringardner.parley:type=ServerRunner"));
			System.Logger log = System.getLogger("a.Server");
			while (true) {
				log.log(System.Logger.Level.DEBUG, "[FtpServer-7] detail");
				log.log(System.Logger.Level.ERROR, "[FtpServer-7] failed", new IllegalStateException("why"));
				Thread.sleep(50);
			}
		}
	}

	private static void await(BooleanSupplier done) throws InterruptedException {
		for (int i = 0; i < 600 && !done.getAsBoolean(); i++) {
			Thread.sleep(50);
		}
		assertTrue(done.getAsBoolean());
	}

	private static String lines(LogControl c, String least) {
		return c.lines(0, least, "FtpServer", "");
	}

	@Test
	public void aServerInItsOwnProcessIsSeenAndItsLevelSet() throws Exception {
		LogControl control = new LogControl(null, () -> Map.of("FtpServer", "FtpServer"), () -> "");
		Process p = null;
		try (LogHub hub = control.startHub()) {
			control.load();
			String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
			p = new ProcessBuilder(java, hub.javaOption(), "-cp", System.getProperty("java.class.path"),
					ServerProcess.class.getName()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
					.redirectError(ProcessBuilder.Redirect.DISCARD).start();

			await(() -> lines(control, "error").contains("failed"));
			assertTrue(lines(control, "error").contains("IllegalStateException: why"));
			assertTrue(!lines(control, "").contains("detail"), "no level chosen: debug is not written");
			control.setLevel("FtpServer", "debug");
			await(() -> lines(control, "").contains("detail"));
			assertEquals(1, new ObjectMapper().readTree(control.status()).get("processes").asInt());

			// something that does not know the secret is turned away and its lines are not taken
			int port = Integer.parseInt(hub.javaOption().replaceAll(".*=(\\d+),.*", "$1"));
			try (Socket stranger = new Socket("127.0.0.1", port)) {
				stranger.getOutputStream().write(new byte[64]);
				stranger.setSoTimeout(5_000);
				int answer;
				try {
					answer = stranger.getInputStream().read();
				} catch (java.net.SocketException reset) {
					answer = -1;
				}
				assertEquals(-1, answer);
			}

			p.destroy();
			assertTrue(p.waitFor(10, TimeUnit.SECONDS));
			await(() -> hub.processes() == 0);
		} finally {
			if (p != null) {
				p.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
			}
			control.stop();
		}
	}
}
