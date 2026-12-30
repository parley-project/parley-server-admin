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
	/** where the files the settings name are, or null when this model has none (the values are then used as they are) */
	private DataStoreFiles files;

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

	/** The id the settings every server has are listed under */
	public static final String COMMON = "ParleyServer";

	/**
	 * @param manager the process
	 * @return the settings every type of server has: what a plain ParleyServer describes, which each type adds to
	 */
	public static ServerModel common(ServerManagerMBean manager) {
		return new ServerModel(manager, new ServerTypeInfo(COMMON, "Every server", ""), manager.describeCommon());
	}

	/**
	 * Say where the files the settings name are, so a path inside the data store's files folder is given to the server as the file it
	 * names (decision T248) and a path that is not inside it is refused.
	 *
	 * @return this model
	 */
	public ServerModel withFiles(DataStoreFiles where) {
		this.files = where;
		return this;
	}

	/**
	 * @param values the settings by full name
	 * @return the settings to give the server: the same, with each value of a file path setting made into the file it names
	 */
	public Map<String, String> forServer(Map<String, String> values) {
		if (files == null) {
			return values;
		}
		Map<String, String> ret = new LinkedHashMap<>(values);
		for (SettingInfo s : settings) {
			if (!"file_path".equals(s.getType().toLowerCase())) {
				continue;
			}
			String v = ret.get(s.getKey());
			if (v != null && !v.trim().isEmpty() && DataStoreFiles.problem(v) == null) {
				ret.put(s.getKey(), files.forServer(v));
			}
		}
		return ret;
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
	 *         whether it is required, whether it is advanced, whether a group may share it, and the words, range and unit if it has them, and the fields
	 *         of a record for a list of records
	 */
	public List<Map<String, Object>> settings() {
		List<Map<String, Object>> ret = new ArrayList<>();
		for (SettingInfo s : settings) {
			Map<String, Object> m = describe(s);
			m.put("key", s.getKey());
			m.put("name", s.getName());
			if (!s.getSuggestedValue().isEmpty()) {
				m.put("suggested", s.getSuggestedValue());
			}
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
		m.put("sharable", d.isSharable());
		if (d.getSection() != null && !d.getSection().isEmpty()) {
			m.put("section", d.getSection());
		}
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

	/** @return the bare keys of its settings that hold one value for each server, so a group can't share them */
	public java.util.Set<String> notSharable() {
		java.util.Set<String> ret = new java.util.LinkedHashSet<>();
		for (SettingInfo s : settings) {
			if (!s.isSharable()) {
				ret.add(s.getName());
			}
		}
		return ret;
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
			// a setting that holds one value for each server is not shared: a value a group holds for it is not used
			if (!s.isSharable()) {
				continue;
			}
			String v = shared.get(s.getName());
			if (v != null && !v.trim().isEmpty()) {
				ret.put(s.getKey(), v.trim());
			}
		}
		ret.putAll(own);
		return ret;
	}

	/**
	 * The ports a server listens on, as its settings say: its own port (the setting {@code port}, or its default) and one for
	 * each listener the {@code listeners} setting adds. It says nothing about what is open now.
	 *
	 * @param effective the settings the server would have, by full name
	 * @return each port as {@code {"port": number, "secure": true or false}}, the server's own first
	 */
	public List<Map<String, Object>> ports(Map<String, String> effective) {
		List<Map<String, Object>> ret = new ArrayList<>();
		boolean secure = false;
		for (SettingInfo s : settings) {
			if ("secure".equals(s.getName())) {
				secure = Boolean.parseBoolean(valueOf(s, effective));
			}
		}
		for (SettingInfo s : settings) {
			if ("port".equals(s.getName())) {
				add(ret, valueOf(s, effective), secure);
			}
		}
		for (SettingInfo s : settings) {
			if ("listeners".equals(s.getName())) {
				String text = effective.get(s.getKey());
				if (text != null) {
					for (String record : text.split("[;\\n]")) {
						String port = null;
						boolean tls = false;
						for (String pair : record.split(",")) {
							int eq = pair.indexOf('=');
							if (eq > 0) {
								String k = pair.substring(0, eq).trim();
								String v = pair.substring(eq + 1).trim();
								if (k.equals("port")) {
									port = v;
								} else if (k.equals("secure")) {
									tls = Boolean.parseBoolean(v);
								}
							}
						}
						add(ret, port, tls);
					}
				}
			}
		}
		return ret;
	}

	private static String valueOf(SettingInfo s, Map<String, String> effective) {
		String v = effective.get(s.getKey());
		return v == null || v.trim().isEmpty() ? s.getDefaultValue() : v.trim();
	}

	private static void add(List<Map<String, Object>> ports, String text, boolean secure) {
		try {
			int port = Integer.parseInt(text == null ? "" : text.trim());
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("port", port);
			m.put("secure", secure);
			ports.add(m);
		} catch (NumberFormatException e) {
			// not a port: nothing to show
		}
	}

	/**
	 * @param effective the settings the server would have, by full name
	 * @return what the server says is wrong with them, empty if they can be used
	 */
	public List<ProblemInfo> validate(Map<String, String> effective) {
		List<ProblemInfo> ret = fileProblems(effective, false);
		if (!ret.isEmpty()) {
			return ret;
		}
		ret.addAll(manager.check(type.getId(), forServer(effective)));
		return ret;
	}

	/**
	 * @param values the settings, by full name or (when {@code bare}) by the name a group or the global settings keep them under
	 * @param bare   whether the names are the shorter ones
	 * @return each value of a file path setting that is not a path inside the data store's files folder, with why; empty when this
	 *         model has no data store to check against
	 */
	public List<ProblemInfo> fileProblems(Map<String, String> values, boolean bare) {
		List<ProblemInfo> ret = new ArrayList<>();
		if (files == null) {
			return ret;
		}
		Map<String, String> names = bareKeys();
		for (SettingInfo s : settings) {
			if ("file_path".equals(s.getType().toLowerCase())) {
				String key = bare ? names.get(s.getKey()) : s.getKey();
				String why = key == null ? null : DataStoreFiles.problem(values.get(key));
				if (why != null) {
					ret.add(new ProblemInfo(key, why));
				}
			}
		}
		return ret;
	}
}
