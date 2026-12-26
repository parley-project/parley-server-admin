package us.bringardner.parley.server.admin.web;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import us.bringardner.parley.files.viewer.web.ViewerSettings;
import us.bringardner.parley.iam.ParleyPrincipal;
import us.bringardner.parley.iam.UserRegistry;
import us.bringardner.parley.net.server.ServerManagerMBean;
import us.bringardner.parley.server.admin.DeploySettings;
import us.bringardner.parley.server.admin.ManagerAccess;
import us.bringardner.parley.server.admin.ManagerException;
import us.bringardner.parley.users.web.RefusedException;
import us.bringardner.parley.users.web.UsersAccess;
import us.bringardner.parley.users.web.UsersExtension;
import us.bringardner.parley.users.web.UsersHost;
import us.bringardner.parley.users.web.UsersWeb;

/**
 * The Domains and users pages in this application: for the administrators of the primary domain, on the user
 * registry this application is deployed with, acting as the person signed in.
 */
public final class AdminUsers implements UsersHost, AutoCloseable {

	/** The servlet context attribute that holds the {@link AdminUsers} */
	public static final String ATTRIBUTE = AdminUsers.class.getName();

	private final ServletContext context;
	/** made when first used */
	private UserRegistry registry;

	private AdminUsers(ServletContext context) {
		this.context = context;
	}

	/** Plugs the pages into the web application; call it when the application starts */
	public static void install(ServletContext context) {
		AdminUsers users = new AdminUsers(context);
		UsersWeb.install(context, users, ViewerSettings.fromContext(context).getOrigins());
		context.setAttribute(ATTRIBUTE, users);
	}

	@Override
	public UsersAccess access(HttpServletRequest request) throws IOException {
		HttpSession session = request.getSession(false);
		Object manager = context.getAttribute(ManagerAccess.ATTRIBUTE);
		if (session == null || !(manager instanceof ManagerAccess)) {
			return null;
		}
		Object held = context.getAttribute(DeploySettings.ATTRIBUTE);
		if (!(held instanceof DeploySettings) || !((DeploySettings) held).isComplete()) {
			throw new RefusedException(409, "This application is not set up: it has no user registry");
		}
		DeploySettings settings = (DeploySettings) held;
		String user;
		List<String> differences;
		try {
			ServerManagerMBean m = ((ManagerAccess) manager).manager(session);
			if (!m.isPrimaryDomainAdministrator()) {
				throw new RefusedException(403, "Only administrators of the primary domain may manage domains and users here");
			}
			user = m.signedInAs();
			differences = settings.differences(m.getDataStore(), m.getRegistryValues());
		} catch (ManagerException e) {
			if (e.getStatus() == 401) {
				return null;
			}
			throw new RefusedException(e.getStatus(), e.getMessage());
		}
		boolean reads = request.getMethod().equals("GET") || request.getMethod().equals("HEAD");
		if (!reads && !differences.isEmpty()) {
			// a change made here must be a change to what the servers read
			throw new RefusedException(409, "Nothing can be changed here: " + String.join("; ", differences));
		}
		UserRegistry r = registry(settings);
		ParleyPrincipal actor = r.findPrincipal(user);
		if (actor == null) {
			throw new RefusedException(403, "The user registry of this application has no user " + user);
		}
		return new UsersAccess(r, actor, AdminFiles.csrfToken(session), UsersExtension.NONE);
	}

	/**
	 * The registry the deployment names, as the process that runs the servers makes it: its settings are system
	 * properties, so those the application read from the settings file are set (one already set wins).
	 */
	private synchronized UserRegistry registry(DeploySettings settings) throws IOException {
		if (registry == null) {
			for (Map.Entry<String, String> e : settings.getRegistry().entrySet()) {
				if (System.getProperty(e.getKey()) == null) {
					System.setProperty(e.getKey(), e.getValue());
				}
			}
			String type = settings.getRegistry().get(DeploySettings.REGISTRY);
			UserRegistry made;
			try {
				made = (UserRegistry) Class.forName(type).getDeclaredConstructor().newInstance();
			} catch (ReflectiveOperationException | ClassCastException e) {
				throw new IOException("Can't make the user registry " + type + ": " + e, e);
			}
			boolean started = false;
			try {
				made.initialize();
				started = true;
			} finally {
				if (!started) {
					close(made);
				}
			}
			registry = made;
		}
		return registry;
	}

	@Override
	public synchronized void close() {
		if (registry != null) {
			close(registry);
			registry = null;
		}
	}

	private void close(UserRegistry r) {
		try {
			r.close();
		} catch (IOException | RuntimeException e) {
			context.log("The user registry didn't close: " + e.getMessage());
		}
	}
}
