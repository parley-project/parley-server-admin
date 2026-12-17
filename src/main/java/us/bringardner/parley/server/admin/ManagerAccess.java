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
	 * Sign in to the process with a Parley user account that holds the {@code parley-admin} permission. The password
	 * is used for this one sign in and is not kept.
	 *
	 * @throws ManagerException 401 when the account is not accepted, 503 when the process can't be reached
	 */
	void signIn(HttpSession session, String user, String password) throws ManagerException;

	/**
	 * @return true when the process has no administrator yet, so the first person to ask makes the first one
	 *         ({@link #firstAdministrator}); false when it has one, or can't be asked
	 */
	boolean needsFirstAdministrator();

	/**
	 * Make the first administrator of the process, with the name and password given, and sign that user in. It works
	 * once: the process refuses it when it has an administrator. The password is used for this one call and is not kept.
	 *
	 * @throws ManagerException 401 when the process does not take it (it has an administrator, or does not accept the
	 *         name or password), 503 when the process can't be reached
	 */
	void firstAdministrator(HttpSession session, String user, String password) throws ManagerException;

	/** Forget the sign in of a session, and close its connection */
	void signOut(HttpSession session);
}
