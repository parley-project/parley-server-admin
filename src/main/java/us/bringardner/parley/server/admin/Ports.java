package us.bringardner.parley.server.admin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The added ports of a server as the server reads them: its {@code listeners} setting. The admin writes the named
 * form ({@code name=tls,port=8883,secure=true;name=lan,port=2121}); the older groups of
 * {@code name,port,address,secure} are still read, so a value written by hand is shown too.
 */
public final class Ports {

	/** the fields of a port, in the order they are written */
	public static final List<String> FIELDS = Collections.unmodifiableList(Arrays.asList(
			"name", "port", "address", "secure", "maxConnections", "required", "retryInterval"));

	private Ports() {
	}

	/** @return the ports of a setting, each a map of the fields it gives; a value that is not understood is an empty list */
	public static List<Map<String, String>> parse(String setting) {
		List<Map<String, String>> ret = new ArrayList<>();
		if (setting == null || setting.trim().isEmpty()) {
			return ret;
		}
		try {
			if (setting.indexOf('=') >= 0) {
				for (String port : setting.split(";", -1)) {
					if (port.trim().isEmpty()) {
						continue;
					}
					Map<String, String> f = new LinkedHashMap<>();
					for (String field : port.split(",", -1)) {
						int eq = field.indexOf('=');
						f.put(field.substring(0, eq).trim(), field.substring(eq + 1).trim());
					}
					ret.add(ordered(f));
				}
			} else {
				String[] f = setting.split(",", -1);
				for (int i = 0; i + 3 < f.length; i += 4) {
					Map<String, String> m = new LinkedHashMap<>();
					m.put("name", f[i].trim());
					m.put("port", f[i + 1].trim());
					m.put("address", f[i + 2].trim());
					m.put("secure", f[i + 3].trim());
					ret.add(ordered(m));
				}
			}
		} catch (RuntimeException e) {
			return new ArrayList<>();
		}
		return ret;
	}

	/** @return the setting for these ports, in the named form; a field with no value is left out */
	public static String format(List<Map<String, String>> ports) {
		StringBuilder ret = new StringBuilder();
		for (Map<String, String> port : ports) {
			StringBuilder one = new StringBuilder();
			for (String field : FIELDS) {
				String value = port.get(field);
				if (value != null && !value.trim().isEmpty()) {
					if (one.length() > 0) {
						one.append(',');
					}
					one.append(field).append('=').append(value.trim());
				}
			}
			if (ret.length() > 0) {
				ret.append(';');
			}
			ret.append(one);
		}
		return ret.toString();
	}

	/** the known fields first, in order; anything else after them so the server can refuse it by name */
	private static Map<String, String> ordered(Map<String, String> f) {
		Map<String, String> ret = new LinkedHashMap<>();
		for (String field : FIELDS) {
			if (f.containsKey(field)) {
				ret.put(field, f.get(field));
			}
		}
		f.forEach(ret::putIfAbsent);
		return ret;
	}
}
