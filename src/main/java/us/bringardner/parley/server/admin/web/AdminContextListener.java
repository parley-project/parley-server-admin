package us.bringardner.parley.server.admin.web;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import us.bringardner.parley.server.admin.DeploySettings;
import us.bringardner.parley.server.admin.JmxManagerAccess;
import us.bringardner.parley.server.admin.ManagerAccess;
import us.bringardner.parley.server.admin.ManagerLauncher;

/**
 * Gives the application what whoever deployed it said ({@link DeploySettings}: the data store and the user registry, from the
 * settings file of the process that runs the servers, found through the one context parameter {@value DeploySettings#PARLEY_CONF}
 * or the folder that process uses), the way to reach that process, and the way to start one, unless they were put in the
 * context already. Nothing is written to a disk of this application's own: with a value missing the application does nothing and
 * says which.
 */
public class AdminContextListener implements ServletContextListener {

	@Override
	public void contextInitialized(ServletContextEvent event) {
		ServletContext context = event.getServletContext();
		if (context.getAttribute(DeploySettings.ATTRIBUTE) == null) {
			context.setAttribute(DeploySettings.ATTRIBUTE, DeploySettings.of(context.getInitParameter(DeploySettings.PARLEY_CONF)));
		}
		Object held = context.getAttribute(DeploySettings.ATTRIBUTE);
		DeploySettings settings = held instanceof DeploySettings ? (DeploySettings) held : null;
		if (context.getAttribute(ManagerAccess.ATTRIBUTE) == null) {
			String port = settings == null ? "9020" : settings.get(DeploySettings.JMX_PORT, "9020");
			context.setAttribute(ManagerAccess.ATTRIBUTE, new JmxManagerAccess(Integer.parseInt(port)));
		}
		if (context.getAttribute(ManagerLauncher.ATTRIBUTE) == null && settings != null
				&& context.getAttribute(ManagerAccess.ATTRIBUTE) instanceof JmxManagerAccess) {
			boolean system = Boolean.parseBoolean(settings.get(DeploySettings.SYSTEM_MANAGER, "false"));
			String real = context.getRealPath("/WEB-INF");
			context.setAttribute(ManagerLauncher.ATTRIBUTE, new ManagerLauncher(((JmxManagerAccess) context.getAttribute(ManagerAccess.ATTRIBUTE)).getPort(),
					settings, system, ManagerLauncher.classPathOf(real, getClass().getClassLoader())));
		}
		AdminFiles.install(context);
		AdminUsers.install(context);
		// the place that keeps what is installed is opened when it is first used (see ApiServlet)
	}

	@Override
	public void contextDestroyed(ServletContextEvent event) {
		Object users = event.getServletContext().getAttribute(AdminUsers.ATTRIBUTE);
		if (users instanceof AdminUsers) {
			((AdminUsers) users).close();
		}
	}
}
