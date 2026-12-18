package us.bringardner.parley.server.admin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceFactory;
import us.bringardner.parley.net.server.ServerManagerMain;
import us.bringardner.parley.plugin.PluginFolders;

/**
 * What whoever deploys the application says: where the data store is, and which user registry (with whatever it needs to
 * connect) decides who may sign in. Both are needed; without them the application does nothing and says which one is
 * missing.
 * <p>
 * They are read from the file the process that runs the servers reads them from, {@value ServerManagerMain#SETTINGS_FILE} in
 * Parley's settings folder, so that one set of values is one file for both. The context file of the application has at most one
 * parameter, {@value #PARLEY_CONF}, the same as the environment variable of that name the process reads: the Parley file, whose
 * folder holds the settings files. Without it the folder is the one the process uses (the environment variable, else the
 * system's default). A system property ({@code -Dname=value}) wins over the file, as it does for the process.
 * <ul>
 * <li>{@value #DATA_STORE}: the data store, a path or a file source address</li>
 * <li>{@value #REGISTRY} and every setting that starts with {@value #REGISTRY}{@code .}: the user registry</li>
 * <li>{@value #JMX_PORT}: the port of the process that runs the servers (9020)</li>
 * <li>{@value #SYSTEM_MANAGER}: {@code true} when a system service starts that process, so this application never does</li>
 * </ul>
 */
public final class DeploySettings {

	/** The servlet context attribute that holds the {@link DeploySettings} */
	public static final String ATTRIBUTE = "us.bringardner.parley.server.admin.DeploySettings";

	/** The context parameter that names the Parley file, as the environment variable of the same name does for the process */
	public static final String PARLEY_CONF = PluginFolders.ENV_CONF;

	/** The setting that says where the data store is */
	public static final String DATA_STORE = ServerManagerMain.PROPERTY_DATA_STORE;

	/** The setting that says which port the process that runs the servers listens on */
	public static final String JMX_PORT = ServerManagerMain.PROPERTY_JMX_PORT;

	/** The setting that says a system service starts the process that runs the servers, so this application never does */
	public static final String SYSTEM_MANAGER = "parley.admin.systemManager";

	/** The setting that names the user registry's class; its own settings start with this and a dot */
	public static final String REGISTRY = "parley.iam.registry";

	private final String dataStore;
	private final Map<String, String> registry;
	private final Map<String, String> file;
	private final String source;

	/**
	 * @param dataStore where the data store is, or null or empty when it was not given
	 * @param registry the registry settings by full name, or none
	 */
	public DeploySettings(String dataStore, Map<String, String> registry) {
		this(dataStore, registry, Map.of(), "");
	}

	/**
	 * @param dataStore where the data store is, or null or empty when it was not given
	 * @param registry the registry settings by full name, or none
	 * @param file every setting of the file they were read from, by name
	 * @param source where they were read from, in words, empty when not from a file
	 */
	private DeploySettings(String dataStore, Map<String, String> registry, Map<String, String> file, String source) {
		this.file = Collections.unmodifiableMap(new LinkedHashMap<>(file));
		this.source = source == null ? "" : source;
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
	 * The values a deployer gave, from the file {@value ServerManagerMain#SETTINGS_FILE} in the settings folder, each name
	 * overridden by a system property of that name.
	 *
	 * @param conf the Parley file the context file names ({@value #PARLEY_CONF}), a path or a file source address, whose folder
	 *        holds the settings files (the file itself need not exist, only its folder matters);
	 *        null or empty for the folder the process that runs the servers uses
	 */
	public static DeploySettings of(String conf) {
		Properties p = new Properties();
		String where = "";
		String problem = "";
		try {
			// a path or a file source address, whichever the deployer wrote
			FileSource folder = conf == null || conf.trim().isEmpty()
					? FileSource.of(PluginFolders.confDir()) : FileSource.of(conf.trim()).getParentFile();
			FileSource file = folder.getChild(ServerManagerMain.SETTINGS_FILE);
			where = FileSourceFactory.safe(file.toString());
			if (file.isFile()) {
				try (InputStream in = file.getInputStream()) {
					p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
				}
			}
		} catch (IOException | RuntimeException e) {
			problem = " (it can't be read: " + e.getMessage() + ")";
		}
		Map<String, String> all = new LinkedHashMap<>();
		for (String name : p.stringPropertyNames()) {
			all.put(name, p.getProperty(name).trim());
		}
		// the command line wins over the file, as for the process
		for (String name : System.getProperties().stringPropertyNames()) {
			if (name.equals(DATA_STORE) || name.equals(JMX_PORT) || name.equals(SYSTEM_MANAGER) || isRegistryName(name)) {
				all.put(name, System.getProperty(name));
			}
		}
		return new DeploySettings(all.get(DATA_STORE), all, all, where + problem);
	}

	/** @return the value of a setting: a system property, else the file, else the default */
	public String get(String name, String dflt) {
		String v = System.getProperty(name);
		if (v == null || v.trim().isEmpty()) {
			v = file.get(name);
		}
		return v == null || v.trim().isEmpty() ? dflt : v.trim();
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
				+ " is missing. Set it in " + (source.isEmpty() ? "the settings file of the process that runs the servers" : source)
				+ " and reload the application.";
	}

	/** @return the data store, opened */
	public FileSource open() throws IOException {
		return FileSource.of(dataStore);
	}

	/** The values the process that runs the servers is started with, by the names it reads them under */
	public Map<String, String> forManager() {
		Map<String, String> ret = new LinkedHashMap<>();
		if (!dataStore.isEmpty()) {
			ret.put(DATA_STORE, dataStore);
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
