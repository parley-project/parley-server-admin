package us.bringardner.parley.server.admin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import us.bringardner.parley.files.FileSource;

/**
 * What whoever deploys the application says: where the data store is, and which user registry (with whatever it needs to
 * connect) decides who may sign in. Both are needed; without them the application does nothing and says which one is
 * missing. They are set where the deployer sets values for the environment: context parameters in the application's context
 * file outside the war (in Tomcat, {@code conf/Catalina/localhost/parley-server-admin.xml}), else system properties.
 * <p>
 * The names are the ones the process that runs the servers reads, so that one set of values means the same in both:
 * <ul>
 * <li>{@value #DATA_STORE}: the data store, a path or a file source address ({@code parley.manager.dataStore} there)</li>
 * <li>{@value #REGISTRY} and every setting that starts with {@value #REGISTRY}{@code .}: the user registry</li>
 * </ul>
 */
public final class DeploySettings {

	/** The servlet context attribute that holds the {@link DeploySettings} */
	public static final String ATTRIBUTE = "us.bringardner.parley.server.admin.DeploySettings";

	/** The setting that says where the data store is */
	public static final String DATA_STORE = "parley.admin.dataStore";

	/** The setting that names the user registry's class; its own settings start with this and a dot */
	public static final String REGISTRY = "parley.iam.registry";

	/** the name the process that runs the servers reads the data store under */
	public static final String MANAGER_DATA_STORE = "parley.manager.dataStore";

	private final String dataStore;
	private final Map<String, String> registry;

	/**
	 * @param dataStore where the data store is, or null or empty when it was not given
	 * @param registry the registry settings by full name, or none
	 */
	public DeploySettings(String dataStore, Map<String, String> registry) {
		this.dataStore = dataStore == null ? "" : dataStore.trim();
		Map<String, String> kept = new TreeMap<>();
		if (registry != null) {
			registry.forEach((k, v) -> {
				if (isRegistryName(k) && v != null && !v.trim().isEmpty()) {
					kept.put(k, v.trim());
				}
			});
		}
		this.registry = Collections.unmodifiableMap(kept);
	}

	/** @return true for the name of a registry setting */
	public static boolean isRegistryName(String name) {
		return name != null && (name.equals(REGISTRY) || name.startsWith(REGISTRY + "."));
	}

	/**
	 * The values a deployer gave: each name from a context parameter first, then from a system property.
	 *
	 * @param context the context's parameters by name
	 */
	public static DeploySettings of(Map<String, String> context) {
		Map<String, String> all = new LinkedHashMap<>();
		for (String name : System.getProperties().stringPropertyNames()) {
			if (name.equals(DATA_STORE) || isRegistryName(name)) {
				all.put(name, System.getProperty(name));
			}
		}
		for (Map.Entry<String, String> e : context.entrySet()) {
			if (e.getValue() != null && !e.getValue().trim().isEmpty()) {
				all.put(e.getKey(), e.getValue());
			}
		}
		return new DeploySettings(all.get(DATA_STORE), all);
	}

	/** @return the data store as it was written, empty when it was not given */
	public String getDataStore() {
		return dataStore;
	}

	/** @return the registry settings by full name, secrets included: they are never shown, only passed on */
	public Map<String, String> getRegistry() {
		return registry;
	}

	/** @return what is missing, in words, empty when both are given */
	public List<String> missing() {
		List<String> ret = new ArrayList<>();
		if (dataStore.isEmpty()) {
			ret.add("the setting " + DATA_STORE + " (where the data store is)");
		}
		if (!registry.containsKey(REGISTRY)) {
			ret.add("the setting " + REGISTRY + " (the user registry, with whatever it needs to connect)");
		}
		return ret;
	}

	/** @return true when both are given */
	public boolean isComplete() {
		return missing().isEmpty();
	}

	/** @return what is missing as one sentence, or empty when nothing is */
	public String missingMessage() {
		List<String> m = missing();
		return m.isEmpty() ? "" : "This application is not set up: " + String.join(" and ", m)
				+ " is missing. Set it in the application's context file and reload the application.";
	}

	/** @return the data store, opened */
	public FileSource open() throws IOException {
		return FileSource.of(dataStore);
	}

	/** The values the process that runs the servers is started with, by the names it reads them under */
	public Map<String, String> forManager() {
		Map<String, String> ret = new LinkedHashMap<>();
		if (!dataStore.isEmpty()) {
			ret.put(MANAGER_DATA_STORE, dataStore);
		}
		ret.putAll(registry);
		return ret;
	}

	/**
	 * Where this application's values differ from what the process that runs the servers says it runs with.
	 *
	 * @param managerDataStore the process's data store
	 * @param managerRegistry the process's registry settings, without any secret
	 * @return one sentence for each difference; empty when they are the same
	 */
	public List<String> differences(String managerDataStore, Map<String, String> managerRegistry) {
		List<String> ret = new ArrayList<>();
		if (!same(dataStore, managerDataStore)) {
			ret.add("the data store is " + shown(dataStore) + " here but " + shown(managerDataStore) + " in the process that runs the servers");
		}
		Map<String, String> theirs = managerRegistry == null ? Map.of() : managerRegistry;
		for (Map.Entry<String, String> e : new TreeMap<>(theirs).entrySet()) {
			String mine = registry.get(e.getKey());
			if (!same(mine, e.getValue())) {
				ret.add(e.getKey() + " is " + shown(mine) + " here but " + shown(e.getValue()) + " in the process that runs the servers");
			}
		}
		// a setting given here that the process does not report is a secret or one it does not run with: only the type is compared
		if (!theirs.containsKey(REGISTRY) && registry.containsKey(REGISTRY)) {
			ret.add(REGISTRY + " is " + shown(registry.get(REGISTRY)) + " here but not set in the process that runs the servers");
		}
		return ret;
	}

	private static boolean same(String a, String b) {
		return trimEnd(a).equals(trimEnd(b));
	}

	private static String trimEnd(String s) {
		String t = s == null ? "" : s.trim();
		while (t.length() > 1 && (t.endsWith("/") || t.endsWith("\\"))) {
			t = t.substring(0, t.length() - 1);
		}
		return t;
	}

	private static String shown(String s) {
		return s == null || s.trim().isEmpty() ? "not set" : s.trim();
	}
}
