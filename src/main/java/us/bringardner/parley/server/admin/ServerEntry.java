package us.bringardner.parley.server.admin;

/** One kind of server that can be installed, as the drop down shows it: an id, a label and one line about it. */
public final class ServerEntry {

	private final String id;
	private final String label;
	private final String description;

	public ServerEntry(String id, String label, String description) {
		this.id = id;
		this.label = label;
		this.description = description == null ? "" : description;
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
}
