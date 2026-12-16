package us.bringardner.parley.server.admin;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A purpose the administrator names (the mail suite, say) for installed servers, with settings its members share. A
 * shared setting is kept by its bare key (such as {@code dataStore}) and applies to each member that has a setting with
 * that key; a member's own value for it wins.
 */
public final class Group {

	private final String id;
	private final String name;
	private final Map<String, String> values;

	public Group(String id, String name, Map<String, String> values) {
		this.id = id;
		this.name = name;
		this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
	}

	/** @return the id the admin made for it (a UUID), used only inside the admin */
	public String getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	/** @return the shared settings, by bare key */
	public Map<String, String> getValues() {
		return values;
	}
}
