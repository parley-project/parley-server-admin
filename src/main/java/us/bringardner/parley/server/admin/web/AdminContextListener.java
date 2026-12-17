package us.bringardner.parley.server.admin.web;

import java.io.IOException;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import us.bringardner.parley.server.admin.AdminSettings;
import us.bringardner.parley.server.admin.JmxManagerAccess;
import us.bringardner.parley.server.admin.ManagerAccess;
import us.bringardner.parley.server.admin.ManagerLauncher;

/**
 * Gives the application the way to reach the process that runs the servers and its settings file, unless they were put in
 * the context already. The settings file is the one named by the context parameter or the system property
 * {@value AdminSettings#SETTINGS_PROPERTY}, or {@code .parley-server-admin/settings.properties} in the home folder of
 * the user that runs the application; it says where the data store is ({@link AdminSettings}).
 */
public class AdminContextListener implements ServletContextListener {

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
		if (context.getAttribute(AdminSettings.ATTRIBUTE) == null) {
			try {
				// a context parameter first (Tomcat sets one in the application's context file, with no restart), then the
				// system property; else the settings file in the home folder of the user that runs the application
				String named = context.getInitParameter(AdminSettings.SETTINGS_PROPERTY);
				if (named == null || named.trim().isEmpty()) {
					named = System.getProperty(AdminSettings.SETTINGS_PROPERTY);
				}
				AdminSettings settings = AdminSettings.of(named);
				// where a data store on this disk may be: a context parameter first, then the system property (folders
				// separated as in a class path); only whoever installs the application can widen it
				String roots = context.getInitParameter(AdminSettings.ROOTS_PROPERTY);
				if (roots == null || roots.trim().isEmpty()) {
					roots = System.getProperty(AdminSettings.ROOTS_PROPERTY);
				}
				if (roots != null && !roots.trim().isEmpty()) {
					settings.setPermittedRoots(java.util.Arrays.asList(roots.split(java.io.File.pathSeparator)));
				}
				settings.setForbiddenFolder(context.getRealPath("/"));
				context.setAttribute(AdminSettings.ATTRIBUTE, settings);
			} catch (IOException e) {
				throw new IllegalStateException("The settings file can't be reached: " + e, e);
			}
		}
		if (context.getAttribute(ManagerLauncher.ATTRIBUTE) == null && context.getAttribute(AdminSettings.ATTRIBUTE) instanceof AdminSettings
				&& context.getAttribute(ManagerAccess.ATTRIBUTE) instanceof JmxManagerAccess) {
			String system = context.getInitParameter(ManagerLauncher.SYSTEM_MANAGER_PROPERTY);
			if (system == null || system.trim().isEmpty()) {
				system = System.getProperty(ManagerLauncher.SYSTEM_MANAGER_PROPERTY, "false");
			}
			AdminSettings settings = (AdminSettings) context.getAttribute(AdminSettings.ATTRIBUTE);
			String real = context.getRealPath("/WEB-INF");
			context.setAttribute(ManagerLauncher.ATTRIBUTE, new ManagerLauncher(((JmxManagerAccess) context.getAttribute(ManagerAccess.ATTRIBUTE)).getPort(),
					settings.getFilePath(), Boolean.parseBoolean(system.trim()), ManagerLauncher.classPathOf(real, getClass().getClassLoader())));
		}
		// the place that keeps what is installed is opened when it is first used (see ApiServlet), after the person
		// has signed in and, with no settings file yet, has said where it is
	}
}
