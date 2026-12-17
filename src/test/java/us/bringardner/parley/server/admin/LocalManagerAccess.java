package us.bringardner.parley.server.admin;

import jakarta.servlet.http.HttpSession;
import us.bringardner.parley.net.server.ServerManagerMBean;

/** A manager in this JVM, for the tests: no sign in, and the "process" can be made to look gone. */
public class LocalManagerAccess implements ManagerAccess {

	private final ServerManagerMBean manager;
	volatile boolean gone;
	volatile boolean signedIn = true;

	public LocalManagerAccess(ServerManagerMBean manager) {
		this.manager = manager;
	}

	@Override
	public ServerManagerMBean manager(HttpSession session) throws ManagerException {
		if (gone) {
			throw new ManagerException(503, "The process that runs the servers can't be reached");
		}
		if (!signedIn) {
			throw new ManagerException(401, "Sign in");
		}
		return manager;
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
