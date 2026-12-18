package us.bringardner.parley.server.admin.web;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import us.bringardner.parley.server.admin.DeploySettings;
import us.bringardner.parley.server.admin.JmxManagerAccess;
import us.bringardner.parley.server.admin.ManagerAccess;
import us.bringardner.parley.server.admin.ManagerLauncher;

/**
 * Gives the application what whoever deployed it said ({@link DeploySettings}: the data store and the user registry, from
 * the context parameters of the application's context file, else system properties), the way to reach the process that runs
 * the servers, and the way to start one, unless they were put in the context already. Nothing is read from, or written to,
 * a disk of this application's own: with a value missing the application does nothing and says which.
 */
public class AdminContextListener implements ServletContextListener {

	/** The system property (or context parameter) that names the port of the JMX connector of the process that runs the servers (9020) */
	public static final String MANAGER_PORT_PROPERTY = "parley.admin.managerPort";

	@Override
	public void contextInitialized(ServletContextEvent event) {
		ServletContext context = event.getServletContext();
		if (context.getAttribute(ManagerAccess.ATTRIBUTE) == null) {
			// a context parameter first, then the system property
			String port = context.getInitParameter(MANAGER_PORT_PROPERTY);
			if (port == null || port.trim().isEmpty()) {
				port = System.getProperty(MANAGER_PORT_PROPERTY, "9020");
			}
			context.setAttribute(ManagerAccess.ATTRIBUTE, new JmxManagerAccess(Integer.parseInt(port.trim())));
		}
		if (context.getAttribute(DeploySettings.ATTRIBUTE) == null) {
			Map<String, String> given = new LinkedHashMap<>();
			for (String name : Collections.list(context.getInitParameterNames())) {
				if (name.equals(DeploySettings.DATA_STORE) || DeploySettings.isRegistryName(name)) {
					given.put(name, context.getInitParameter(name));
				}
			}
			context.setAttribute(DeploySettings.ATTRIBUTE, DeploySettings.of(given));
		}
		if (context.getAttribute(ManagerLauncher.ATTRIBUTE) == null && context.getAttribute(DeploySettings.ATTRIBUTE) instanceof DeploySettings
				&& context.getAttribute(ManagerAccess.ATTRIBUTE) instanceof JmxManagerAccess) {
			String system = context.getInitParameter(ManagerLauncher.SYSTEM_MANAGER_PROPERTY);
			if (system == null || system.trim().isEmpty()) {
				system = System.getProperty(ManagerLauncher.SYSTEM_MANAGER_PROPERTY, "false");
			}
			DeploySettings settings = (DeploySettings) context.getAttribute(DeploySettings.ATTRIBUTE);
			String real = context.getRealPath("/WEB-INF");
			context.setAttribute(ManagerLauncher.ATTRIBUTE, new ManagerLauncher(((JmxManagerAccess) context.getAttribute(ManagerAccess.ATTRIBUTE)).getPort(),
					settings, Boolean.parseBoolean(system.trim()), ManagerLauncher.classPathOf(real, getClass().getClassLoader())));
		}
		AdminFiles.install(context);
		// the place that keeps what is installed is opened when it is first used (see ApiServlet)
	}
}
