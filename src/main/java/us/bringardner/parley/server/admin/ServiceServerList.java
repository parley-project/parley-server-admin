package us.bringardner.parley.server.admin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

import us.bringardner.parley.net.server.AbstractNetServer;
import us.bringardner.parley.plugin.Plugins;

/**
 * The servers that can be installed are the ones the jars on the class path (and the plugins) list in
 * {@code META-INF/services/us.bringardner.parley.net.server.AbstractNetServer}, the way file systems list their
 * {@code FileSourceFactory}. A server's id and its label in the drop down are the last part of its class name, as it
 * is written ({@code FtpServer}). The servers are not made to list them: only their classes are read.
 */
public class ServiceServerList implements ServerList {

	/** @return the id of a server class, the last part of its canonical name */
	public static String idOf(Class<?> type) {
		String name = type.getCanonicalName();
		if (name == null) {
			name = type.getName();
		}
		return name.substring(name.lastIndexOf('.') + 1);
	}

	@Override
	public List<ServerEntry> list() {
		Map<String, ServerEntry> found = new LinkedHashMap<>();
		ServiceLoader<AbstractNetServer> loader = Plugins.services(AbstractNetServer.class);
		for (java.util.Iterator<ServiceLoader.Provider<AbstractNetServer>> it = loader.stream().iterator();;) {
			try {
				if (!it.hasNext()) {
					break;
				}
				Class<? extends AbstractNetServer> type = it.next().type();
				String id = idOf(type);
				found.putIfAbsent(id, new ServerEntry(id, id, ""));
			} catch (ServiceConfigurationError | LinkageError e) {
				// a server that can't be loaded is left out; the others are still offered
				System.getLogger(ServiceServerList.class.getName()).log(System.Logger.Level.WARNING,
						"A server can't be loaded: " + e.getMessage(), e);
			}
		}
		return new ArrayList<>(found.values());
	}
}
