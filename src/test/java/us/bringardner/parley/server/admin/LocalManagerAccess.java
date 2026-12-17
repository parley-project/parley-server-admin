package us.bringardner.parley.server.admin;

import jakarta.servlet.http.HttpSession;
import us.bringardner.parley.net.server.ServerManagerMBean;

/** A manager in this JVM, for the tests: no sign in, and the "process" can be made to look gone. */
public class LocalManagerAccess implements ManagerAccess {

	private final ServerManagerMBean manager;
	/** what the process would say of the caller, which a call in this JVM has no sign in to tell */
	volatile boolean primaryDomainAdministrator = true;
	/** false: the process still uses the registry it made for itself, so the first run asks which to use */
	volatile boolean registryChosen = true;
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
					case "isRegistryChosen":
						return registryChosen;
					case "signedInAs":
						return "alice@example.com";
					case "reloadStore":
						reloads++;
						if (reloadMoves) {
							movedType = registryTypeOnReload;
						}
						return reloadMoves;
					case "getRegistryType":
						return movedType != null ? movedType : method.invoke(manager, args);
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

	/** how many times the page asked the process to read where the data store is again */
	volatile int reloads;
	/** what the process says to being asked to read the data store again: true when it moves there */
	volatile boolean reloadMoves;
	/** when the process moves, the registry it then uses (a different one signs the person out) */
	volatile String registryTypeOnReload;
	private volatile String movedType;

	/** true makes {@link #needsFirstAdministrator()} say so, until one is made */
	volatile boolean noAdministrator;

	@Override
	public boolean needsFirstAdministrator() {
		return noAdministrator;
	}

	@Override
	public void firstAdministrator(HttpSession session, String user, String password) throws ManagerException {
		if (!noAdministrator) {
			throw new ManagerException(401, "Not let in");
		}
		if (user == null || user.trim().isEmpty() || password == null || password.isEmpty()) {
			throw new ManagerException(401, "A user name and password are needed");
		}
		noAdministrator = false;
		signedIn = true;
	}

	@Override
	public void signOut(HttpSession session) {
		signedIn = false;
	}
}
