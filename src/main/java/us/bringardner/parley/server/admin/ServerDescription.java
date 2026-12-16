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
	 * @param server a server that has not been started
	 * @return its settings in the order it lists them: full name, label, description, type, default, whether it is
	 *         required, whether it is advanced, and the words, range and unit if it has them
	 */
	public static List<Map<String, Object>> settings(ParleyServer server) {
		List<Map<String, Object>> ret = new ArrayList<>();
		for (SettingDescriptor d : server.getSettingDescriptors()) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("key", server.propertyName(d.getKey()));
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
			ret.add(m);
		}
		return ret;
	}
}
