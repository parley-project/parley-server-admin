package us.bringardner.parley.server.admin;

import java.util.List;

/**
 * Where the application gets the kinds of server it can install. The web application asks it each time the page is
 * loaded, so it needs no restart when the list changes. The application is given one through the servlet context
 * attribute {@value #ATTRIBUTE}; with none it offers nothing.
 */
@FunctionalInterface
public interface ServerList {

	/** The servlet context attribute that holds the {@link ServerList} */
	String ATTRIBUTE = "us.bringardner.parley.server.admin.ServerList";

	/** @return the kinds of server that can be installed, in the order to show them */
	List<ServerEntry> list();

	/**
	 * @param id a server's id, as {@link ServerEntry#getId()} gives it
	 * @return the entry, null if there is none with that id
	 */
	default ServerEntry find(String id) {
		for (ServerEntry e : list()) {
			if (e.getId().equals(id)) {
				return e;
			}
		}
		return null;
	}
}
