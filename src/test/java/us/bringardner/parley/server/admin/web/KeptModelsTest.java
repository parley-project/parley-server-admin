package us.bringardner.parley.server.admin.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.servlet.http.HttpSession;

import org.junit.jupiter.api.Test;

import us.bringardner.parley.net.server.ServerManagerMBean;
import us.bringardner.parley.net.server.ServerManagerMBean.ServerTypeInfo;
import us.bringardner.parley.server.admin.ServerModel;

class KeptModelsTest {

	@Test
	void aTypeIsAskedForOnceForEachConnection() {
		AtomicInteger described = new AtomicInteger();
		ServerManagerMBean first = manager(described);
		HttpSession session = session();

		ServerModel model = KeptModels.of(session, first, "FtpServer");
		assertSame(model, KeptModels.of(session, first, "FtpServer"));
		assertEquals(1, described.get());
		assertNull(KeptModels.of(session, first, "NoSuchServer"));

		// signed in again, as after the process started again
		KeptModels.of(session, manager(described), "FtpServer");
		assertEquals(2, described.get());
	}

	private static ServerManagerMBean manager(AtomicInteger described) {
		return (ServerManagerMBean) Proxy.newProxyInstance(ServerManagerMBean.class.getClassLoader(),
				new Class<?>[] { ServerManagerMBean.class }, (proxy, method, args) -> {
					if (method.getName().equals("serverTypes")) {
						return List.of(new ServerTypeInfo("FtpServer", "FtpServer", ""));
					}
					if (method.getName().equals("describe")) {
						described.incrementAndGet();
						return List.of();
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}

	/** only the attributes, which is all that is used */
	private static HttpSession session() {
		Map<String, Object> attributes = new HashMap<>();
		return (HttpSession) Proxy.newProxyInstance(HttpSession.class.getClassLoader(), new Class<?>[] { HttpSession.class },
				(proxy, method, args) -> {
					if (method.getName().equals("getAttribute")) {
						return attributes.get(args[0]);
					}
					if (method.getName().equals("setAttribute")) {
						attributes.put((String) args[0], args[1]);
						return null;
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}
}
