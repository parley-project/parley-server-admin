package us.bringardner.parley.server.admin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import us.bringardner.parley.core.setting.SettingDescriptor;
import us.bringardner.parley.net.server.ParleyServer;

/**
 * What a server says about its settings, as plain data for the page. Everything in it comes from the server's own
 * descriptors: the admin adds nothing and knows nothing about any one kind of server.
 */
public final class ServerDescription {

	private ServerDescription() {
	}

	/**
	 * The settings a server gets when it is in a group: the group's shared settings (by bare key) for each setting the
	 * server has with that key, and the server's own values (by full name) over them. A setting in neither is left out,
	 * so it has the server's default.
	 *
	 * @param server a server that has not been started
	 * @param shared the group's settings by bare key, empty for none
	 * @param own    the server's own settings by full name
	 * @return the settings by full name
	 */
	public static Map<String, String> layered(ParleyServer server, Map<String, String> shared, Map<String, String> own) {
		Map<String, String> ret = new LinkedHashMap<>();
		for (SettingDescriptor d : server.getSettingDescriptors()) {
			String v = shared.get(d.getKey());
			if (v != null && !v.trim().isEmpty()) {
				ret.put(server.propertyName(d.getKey()), v.trim());
			}
		}
		ret.putAll(own);
		return ret;
	}

	/**
	 * @param server a server that has not been started
	 * @return the full names of its settings, each with its bare key
	 */
	public static Map<String, String> bareKeys(ParleyServer server) {
		Map<String, String> ret = new LinkedHashMap<>();
		for (SettingDescriptor d : server.getSettingDescriptors()) {
			ret.put(server.propertyName(d.getKey()), d.getKey());
		}
		return ret;
	}

	/**
	 * @param server a server that has not been started
	 * @return its settings in the order it lists them: full name, label, description, type, default, whether it is
	 *         required, whether it is advanced, and the words, range and unit if it has them, and the fields of a record
	 *         for a list of records
	 */
	public static List<Map<String, Object>> settings(ParleyServer server) {
		List<Map<String, Object>> ret = new ArrayList<>();
		for (SettingDescriptor d : server.getSettingDescriptors()) {
			Map<String, Object> m = describe(d);
			m.put("key", server.propertyName(d.getKey()));
			ret.add(m);
		}
		return ret;
	}

	/** what a person or a page needs to know about one setting; for a list of records, each field of a record the same way (in "fields") */
	private static Map<String, Object> describe(SettingDescriptor d) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("key", d.getKey());
		// the key without the server's prefix: what a group's shared setting is called
		m.put("name", d.getKey());
		m.put("label", d.getLabel());
		m.put("description", d.getDescription());
		m.put("type", d.getType().name().toLowerCase());
		m.put("default", d.getDefaultValue() == null ? "" : d.getDefaultValue());
		m.put("required", d.isRequired());
		m.put("advanced", d.isAdvanced());
		if (d.getAllowed() != null && !d.getAllowed().isEmpty()) {
			m.put("allowed", d.getAllowed());
		}
		if (d.getMin() != null) {
			m.put("min", d.getMin());
		}
		if (d.getMax() != null) {
			m.put("max", d.getMax());
		}
		if (d.getUnit() != null) {
			m.put("unit", d.getUnit().name().toLowerCase());
		}
		if (!d.getFields().isEmpty()) {
			List<Map<String, Object>> fields = new ArrayList<>();
			for (SettingDescriptor f : d.getFields()) {
				fields.add(describe(f));
			}
			m.put("fields", fields);
		}
		return m;
	}
}
