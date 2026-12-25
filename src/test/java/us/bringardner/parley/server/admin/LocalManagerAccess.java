package us.bringardner.parley.server.admin;

import us.bringardner.parley.server.admin.logs.LogControlMBean;

import java.util.Map;

import jakarta.servlet.http.HttpSession;
import us.bringardner.parley.net.server.ServerManagerMBean;

/** A manager in this JVM, for the tests: no sign in, and the "process" can be made to look gone. */
public class LocalManagerAccess implements ManagerAccess {

	private final ServerManagerMBean manager;
	/** what the process would say of the caller, which a call in this JVM has no sign in to tell */
	volatile boolean primaryDomainAdministrator = true;
	/** the data store the process says it runs with */
	volatile String dataStore = "";
	/** the registry settings the process says it runs with */
	volatile Map<String, String> registryValues = Map.of();
	private final ServerManagerMBean seen;
	volatile boolean gone;
	volatile boolean signedIn = true;

	public LocalManagerAccess(ServerManagerMBean manager) {
		this.manager = manager;
		this.seen = (ServerManagerMBean) java.lang.reflect.Proxy.newProxyInstance(ServerManagerMBean.class.getClassLoader(),
				new Class<?>[] { ServerManagerMBean.class }, (proxy, method, args) -> {
					switch (method.getName()) {
					case "isPrimaryDomainAdministrator":
						return primaryDomainAdministrator;
					case "signedInAs":
						return "alice@example.com";
					case "primaryDomain":
						return "example.com";
					case "getDataStore":
						return dataStore;
					case "getRegistryValues":
						return registryValues;
					default:
						try {
							return method.invoke(manager, args);
						} catch (java.lang.reflect.InvocationTargetException e) {
							throw e.getCause();
						}
					}
				});
	}

	@Override
	public ServerManagerMBean manager(HttpSession session) throws ManagerException {
		if (gone) {
			throw new ManagerException(503, "The process that runs the servers can't be reached");
		}
		if (!signedIn) {
			throw new ManagerException(401, "Sign in");
		}
		return seen;
	}

	/** the log control of this "process"; null for one started without */
	volatile LogControlMBean logControl;

	@Override
	public LogControlMBean logs(HttpSession session) throws ManagerException {
		manager(session);
		if (logControl == null) {
			throw new ManagerException(409, NO_LOG_CONTROL);
		}
		return logControl;
	}

	@Override
	public void signIn(HttpSession session, String user, String password) throws ManagerException {
		if (gone) {
			throw new ManagerException(503, "The process that runs the servers can't be reached");
		}
		if (!"admin".equals(user) || !"secret".equals(password)) {
			throw new ManagerException(401, "That user and password are not accepted");
		}
		signedIn = true;
	}

	@Override
	public void signOut(HttpSession session) {
		signedIn = false;
	}
}
