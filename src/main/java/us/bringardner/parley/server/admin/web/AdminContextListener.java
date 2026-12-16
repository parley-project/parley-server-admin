package us.bringardner.parley.server.admin.web;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import us.bringardner.parley.server.admin.ServerList;
import us.bringardner.parley.server.admin.ServiceServerList;

/** Gives the application the list of servers it can install, unless one was put in the context already. */
public class AdminContextListener implements ServletContextListener {

	@Override
	public void contextInitialized(ServletContextEvent event) {
		ServletContext context = event.getServletContext();
		if (context.getAttribute(ServerList.ATTRIBUTE) == null) {
			context.setAttribute(ServerList.ATTRIBUTE, new ServiceServerList());
		}
	}
}
