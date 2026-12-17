package us.bringardner.parley.server.admin;

import jakarta.servlet.http.HttpSession;
import us.bringardner.parley.net.server.ServerManagerMBean;

/**
 * How the application reaches the process that runs the servers (a {@code ServerManagerMain}). The admin knows nothing
 * about a server but what that process says. The application is given one through the servlet context attribute
 * {@value #ATTRIBUTE}.
 */
public interface ManagerAccess {

	/** The servlet context attribute that holds the {@link ManagerAccess} */
	String ATTRIBUTE = "us.bringardner.parley.server.admin.ManagerAccess";

	/**
	 * @param session the person's session
	 * @return the process, as the person signed in
	 * @throws ManagerException 401 when the person has not signed in, 503 when the process can't be reached
	 */
	ServerManagerMBean manager(HttpSession session) throws ManagerException;

	/**
	 * Sign in to the process with a Parley user account that holds the {@code admin} permission. The password
	 * is used for this one sign in and is not kept.
	 *
	 * @throws ManagerException 401 when the account is not accepted, 503 when the process can't be reached or is not set up
	 *         (the message says which setting it lacks)
	 */
	void signIn(HttpSession session, String user, String password) throws ManagerException;

	/** Forget the sign in of a session, and close its connection */
	void signOut(HttpSession session);
}
