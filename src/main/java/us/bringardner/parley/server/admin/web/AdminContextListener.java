package us.bringardner.parley.server.admin.web;

import java.io.IOException;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.server.admin.ServerList;
import us.bringardner.parley.server.admin.ServiceServerList;
import us.bringardner.parley.server.admin.SetupStore;

/**
 * Gives the application the list of servers it can install and the place it keeps what is installed, unless they were
 * put in the context already. The place is the folder named by the context parameter or the system property
 * {@value #FOLDER_PROPERTY}, or {@code .parley-server-admin} in the home folder of the user that runs the application.
 */
public class AdminContextListener implements ServletContextListener {

	/** The system property that names the folder where the admin keeps what is installed */
	public static final String FOLDER_PROPERTY = "parley.admin.folder";

	@Override
	public void contextInitialized(ServletContextEvent event) {
		ServletContext context = event.getServletContext();
		if (context.getAttribute(ServerList.ATTRIBUTE) == null) {
			context.setAttribute(ServerList.ATTRIBUTE, new ServiceServerList());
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
