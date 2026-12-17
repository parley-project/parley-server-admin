package us.bringardner.parley.server.admin.web;

import java.io.IOException;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.server.admin.JmxManagerAccess;
import us.bringardner.parley.server.admin.ManagerAccess;
import us.bringardner.parley.server.admin.SetupStore;

/**
 * Gives the application the way to reach the process that runs the servers and the place it keeps what is installed, unless they were
 * put in the context already. The place is the folder named by the context parameter or the system property
 * {@value #FOLDER_PROPERTY}, or {@code .parley-server-admin} in the home folder of the user that runs the application.
 */
public class AdminContextListener implements ServletContextListener {

	/** The system property that names the folder where the admin keeps what is installed */
	public static final String FOLDER_PROPERTY = "parley.admin.folder";
	/** The system property (or context parameter) that names the port of the JMX connector of the process that runs the servers (9020) */
	public static final String MANAGER_PORT_PROPERTY = "parley.admin.managerPort";

	@Override
	public void contextInitialized(ServletContextEvent event) {
		ServletContext context = event.getServletContext();
		if (context.getAttribute(ManagerAccess.ATTRIBUTE) == null) {
			// a context parameter first, then the system property, as for the folder
			String port = context.getInitParameter(MANAGER_PORT_PROPERTY);
			if (port == null || port.trim().isEmpty()) {
				port = System.getProperty(MANAGER_PORT_PROPERTY, "9020");
			}
			context.setAttribute(ManagerAccess.ATTRIBUTE, new JmxManagerAccess(Integer.parseInt(port.trim())));
		}
		if (context.getAttribute(SetupStore.ATTRIBUTE) == null) {
			try {
				// a context parameter first (Tomcat sets one in the application's context file, with no restart), then the
				// system property
				String folder = context.getInitParameter(FOLDER_PROPERTY);
				if (folder == null || folder.trim().isEmpty()) {
					folder = System.getProperty(FOLDER_PROPERTY);
				}
				if (folder == null || folder.trim().isEmpty()) {
					folder = System.getProperty("user.home") + "/.parley-server-admin";
				}
				context.setAttribute(SetupStore.ATTRIBUTE, new SetupStore(FileSource.of(folder)));
			} catch (IOException e) {
				throw new IllegalStateException("The folder for what is installed can't be reached: " + e, e);
			}
		}
	}
}
