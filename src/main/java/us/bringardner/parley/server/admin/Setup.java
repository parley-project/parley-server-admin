package us.bringardner.parley.server.admin;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One installed server: the id the admin made for it (a UUID, used only inside the admin), the kind of server it is,
 * the name the administrator gave it, and the settings that were set. A setting that is not in the map has the server's
 * own default.
 */
public final class Setup {

	private final String id;
	private final String kind;
	private final String name;
	private final String group;
	private final Map<String, String> values;
	private final String vm;

	public Setup(String id, String kind, String name, Map<String, String> values) {
		this(id, kind, name, "", values);
	}

	/**
	 * @param group the id of the {@link Group} it is in, empty for none
	 */
	public Setup(String id, String kind, String name, String group, Map<String, String> values) {
		this(id, kind, name, group, values, "");
	}

	/**
	 * @param vm the VM name it runs under, empty for the process that runs the servers
	 */
	public Setup(String id, String kind, String name, String group, Map<String, String> values, String vm) {
		this.vm = vm == null ? "" : vm;
		this.id = id;
		this.kind = kind;
		this.name = name;
		this.group = group == null ? "" : group;
		this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
	}

	public String getId() {
		return id;
	}

	/** @return the id of the kind of server, as {@link ServerEntry#getId()} gives it */
	public String getKind() {
		return kind;
	}

	/** @return the name the administrator gave it; it names nothing else, so a rename changes no file */
	public String getName() {
		return name;
	}

	/** @return the id of the group it is in, empty if it is in none */
	public String getGroup() {
		return group;
	}

	/** @return the VM name: servers with the same one run together in a separate Java virtual machine; empty for none */
	public String getVm() {
		return vm;
	}

	/** @return the settings that were set, by full name */
	public Map<String, String> getValues() {
		return values;
	}
}
