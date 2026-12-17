package us.bringardner.parley.server.admin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import us.bringardner.parley.net.server.ServerManagerMBean;
import us.bringardner.parley.net.server.ServerManagerMBean.FieldInfo;
import us.bringardner.parley.net.server.ServerManagerMBean.ProblemInfo;
import us.bringardner.parley.net.server.ServerManagerMBean.ServerTypeInfo;
import us.bringardner.parley.net.server.ServerManagerMBean.SettingInfo;

/**
 * What the process that runs the servers says about one type of server (such as {@code IrcServer}), as plain data for the
 * page. Everything in it comes from the process: the admin adds nothing and knows nothing about any one type of server.
 */
public final class ServerModel {

	private final ServerManagerMBean manager;
	private final ServerTypeInfo type;
	private final List<SettingInfo> settings;

	private ServerModel(ServerManagerMBean manager, ServerTypeInfo type, List<SettingInfo> settings) {
		this.manager = manager;
		this.type = type;
		this.settings = settings;
	}

	/**
	 * @param manager the process
	 * @param id      the type's id
	 * @return the type as the process describes it, null if it has no such type
	 */
	public static ServerModel of(ServerManagerMBean manager, String id) {
		for (ServerTypeInfo t : manager.serverTypes()) {
			if (t.getId().equals(id)) {
				return new ServerModel(manager, t, manager.describe(id));
			}
		}
		return null;
	}

	public String getId() {
		return type.getId();
	}

	public String getLabel() {
		return type.getLabel();
	}

	public String getDescription() {
		return type.getDescription();
	}

	/**
	 * @return its settings in the order it lists them: full name (key), bare name, label, description, type, default,
	 *         whether it is required, whether it is advanced, and the words, range and unit if it has them, and the fields
	 *         of a record for a list of records
	 */
	public List<Map<String, Object>> settings() {
		List<Map<String, Object>> ret = new ArrayList<>();
		for (SettingInfo s : settings) {
			Map<String, Object> m = describe(s);
			m.put("key", s.getKey());
			m.put("name", s.getName());
			if (!s.getFields().isEmpty()) {
				List<Map<String, Object>> fields = new ArrayList<>();
				for (FieldInfo f : s.getFields()) {
					Map<String, Object> fm = describe(f);
					fm.put("key", f.getKey());
					fm.put("name", f.getKey());
					fields.add(fm);
				}
				m.put("fields", fields);
			}
			ret.add(m);
		}
		return ret;
	}

	private static Map<String, Object> describe(FieldInfo d) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("key", d.getKey());
		m.put("name", d.getKey());
		m.put("label", d.getLabel());
		m.put("description", d.getDescription());
		m.put("type", d.getType().toLowerCase());
		m.put("default", d.getDefaultValue() == null ? "" : d.getDefaultValue());
		m.put("required", d.isRequired());
		m.put("advanced", d.isAdvanced());
		if (d.getAllowed() != null && !d.getAllowed().isEmpty()) {
			m.put("allowed", d.getAllowed());
		}
		if (d.getMin() != null && !d.getMin().isEmpty()) {
			m.put("min", d.getMin());
		}
		if (d.getMax() != null && !d.getMax().isEmpty()) {
			m.put("max", d.getMax());
		}
		if (d.getUnit() != null && !d.getUnit().isEmpty()) {
			m.put("unit", d.getUnit().toLowerCase());
		}
		return m;
	}

	/** @return the full names of its settings, each with its bare key */
	public Map<String, String> bareKeys() {
		Map<String, String> ret = new LinkedHashMap<>();
		for (SettingInfo s : settings) {
			ret.put(s.getKey(), s.getName());
		}
		return ret;
	}

	/**
	 * The settings a server gets when it is in a group: the group's shared settings (by bare key) for each setting the
	 * server has with that key, and the server's own values (by full name) over them. A setting in neither is left out,
	 * so it has the server's default.
	 *
	 * @param shared the group's settings by bare key, empty for none
	 * @param own    the server's own settings by full name
	 * @return the settings by full name
	 */
	public Map<String, String> layered(Map<String, String> shared, Map<String, String> own) {
		Map<String, String> ret = new LinkedHashMap<>();
		for (SettingInfo s : settings) {
			String v = shared.get(s.getName());
			if (v != null && !v.trim().isEmpty()) {
				ret.put(s.getKey(), v.trim());
			}
		}
		ret.putAll(own);
		return ret;
	}

	/** The bare key of the setting for where a server keeps its data (the framework's {@code dataStore}) */
	public static final String DATA_STORE_KEY = "dataStore";

	/**
	 * A server that keeps its data in a data store needs one (decision T66), and the person need not give it: when the type
	 * has that setting and the settings have no value for it, the process's own folder for the set-up is plugged in (decision
	 * T67). A value the person gave is left alone.
	 *
	 * @param effective the settings the server would have, by full name
	 * @param folder    the process's data folder for this set-up (see {@code ServerManagerMBean.dataFolder})
	 * @return the settings with the data store, a new map
	 */
	public Map<String, String> withDataStore(Map<String, String> effective, String folder) {
		Map<String, String> ret = new LinkedHashMap<>(effective);
		for (SettingInfo s : settings) {
			if (DATA_STORE_KEY.equals(s.getName())) {
				String v = ret.get(s.getKey());
				if (v == null || v.trim().isEmpty()) {
					ret.put(s.getKey(), folder);
				}
			}
		}
		return ret;
	}

	/**
	 * @param effective the settings the server would have, by full name
	 * @return what the server says is wrong with them, empty if they can be used
	 */
	public List<ProblemInfo> validate(Map<String, String> effective) {
		return manager.check(type.getId(), effective);
	}
}
