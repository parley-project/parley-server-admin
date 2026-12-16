package us.bringardner.parley.server.admin;

import us.bringardner.parley.net.server.ParleyServer;

/**
 * One kind of server that can be installed, as the drop down shows it: an id, a label and one line about it, and the
 * class that is the server, so the admin can make one to ask it about its settings.
 */
public final class ServerEntry {

	private final String id;
	private final String label;
	private final String description;
	private final Class<? extends ParleyServer> type;

	public ServerEntry(String id, String label, String description) {
		this(id, label, description, null);
	}

	/**
	 * @param type the server's class, null when it is only listed
	 */
	public ServerEntry(String id, String label, String description, Class<? extends ParleyServer> type) {
		this.id = id;
		this.label = label;
		this.description = description == null ? "" : description;
		this.type = type;
	}

	public String getId() {
		return id;
	}

	public String getLabel() {
		return label;
	}

	public String getDescription() {
		return description;
	}

	/** @return the server's class, null if the entry was made without one */
	public Class<? extends ParleyServer> getType() {
		return type;
	}

	/**
	 * Make a server of this kind. It is not started: it is only asked what its settings are and whether a set of values
	 * can be used. A server's constructor does no real work, so making one opens nothing.
	 *
	 * @return a new server
	 * @throws IllegalStateException if the entry has no class or the server can't be made
	 */
	public ParleyServer newServer() {
		if (type == null) {
			throw new IllegalStateException(id + " has no class to make a server from");
		}
		try {
			return type.getDeclaredConstructor().newInstance();
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(id + " can't be made: " + e, e);
		}
	}
}
