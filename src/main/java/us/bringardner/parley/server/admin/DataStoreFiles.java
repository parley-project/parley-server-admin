package us.bringardner.parley.server.admin;

import java.io.IOException;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceFactory;
import us.bringardner.parley.net.server.ServerManager;

/**
 * Where the files the settings name are. Decisions T246, T248, T250: every setting that names a file holds a path
 * inside the {@value ServerManager#FILES_FOLDER} folder of the administration's data store, such as
 * {@code tls/server.p12}. A file that is somewhere else is moved or uploaded there first. The path is only the name
 * inside that folder: this class makes what the servers are given, a path on the machine for a data store that is a
 * folder, and a {@code filesource:} URL for any other data store, so the servers need to know nothing about the folder.
 *
 * @since 2.0.1
 */
public final class DataStoreFiles {

	private final String dataStore;

	/** @param dataStore the data store as it was written (a path or a {@code filesource:} URL) */
	public DataStoreFiles(String dataStore) {
		this.dataStore = dataStore == null ? "" : dataStore.trim();
	}

	/**
	 * Why a value can't be a path inside the folder, or null when it can.
	 *
	 * @param value what the setting holds
	 */
	public static String problem(String value) {
		String v = value == null ? "" : value.trim();
		if (v.isEmpty()) {
			return null;
		}
		String how = " Choose the file with Browse, or upload it there, and use its path inside the folder, such as tls/server.p12.";
		if (FileSourceFactory.isUrl(v)) {
			return "A file must be inside the " + ServerManager.FILES_FOLDER + " folder of the data store, not a file system address." + how;
		}
		if (v.startsWith("/") || v.startsWith("\\") || v.startsWith("~") || v.matches("^[A-Za-z]:.*")) {
			return "A file must be inside the " + ServerManager.FILES_FOLDER + " folder of the data store, so its path can't start from the root of the machine." + how;
		}
		for (String part : v.split("[/\\\\]")) {
			if (part.equals("..")) {
				return "A file must be inside the " + ServerManager.FILES_FOLDER + " folder of the data store; '..' leaves it." + how;
			}
		}
		return null;
	}

	/**
	 * @param relative a path inside the folder, already accepted by {@link #problem(String)}
	 * @return the file as the servers are given it
	 */
	public String forServer(String relative) {
		String v = relative.trim().replace('\\', '/');
		while (v.startsWith("./")) {
			v = v.substring(2);
		}
		while (v.startsWith("/")) {
			v = v.substring(1);
		}
		String query = "";
		String base = dataStore;
		if (FileSourceFactory.isUrl(base)) {
			int q = base.indexOf('?');
			if (q >= 0) {
				query = base.substring(q);
				base = base.substring(0, q);
			}
		}
		if (!base.endsWith("/") && !base.endsWith("\\")) {
			base += "/";
		}
		return base + ServerManager.FILES_FOLDER + "/" + v + query;
	}

	/**
	 * The folder every file a setting names is in, made when it is not there.
	 *
	 * @throws IOException if the data store can't be opened or the folder can't be made
	 */
	public FileSource folder() throws IOException {
		FileSource ret = FileSource.of(dataStore).getChild(ServerManager.FILES_FOLDER);
		if (!ret.exists() && !ret.mkdirs()) {
			throw new IOException("The " + ServerManager.FILES_FOLDER + " folder can't be made in the data store.");
		}
		return ret;
	}
}
