package us.bringardner.parley.server.admin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceFactory;

/**
 * The most the admin keeps on the disk of the machine it runs on: two files, in one folder.
 * <ol>
 * <li>The settings file ({@value #FILE_NAME} unless the context parameter or system property
 * {@value #SETTINGS_PROPERTY} names another), which holds one setting, {@value #DATA_STORE}: where everything else
 * the admin keeps (what is installed, the groups, the settings of each server) is kept, as a path or a
 * {@code filesource:} URL, so it can be on any file system Parley reaches.</li>
 * <li>The secret file ({@value #SECRET_FILE_NAME}, beside the settings file), only when that URL needs a secret (a
 * password, say). The URL names it with Parley's credential reference, {@code password=@file:<path>}, and the file
 * holds the secret and nothing else, readable by its owner only.</li>
 * </ol>
 * Without the settings file nothing is configured: a person who has signed in is asked for the data store.
 */
public class AdminSettings {

	/** The servlet context attribute that holds the {@link AdminSettings} */
	public static final String ATTRIBUTE = "us.bringardner.parley.server.admin.AdminSettings";

	/** The system property (or context parameter) that names the settings file */
	public static final String SETTINGS_PROPERTY = "parley.admin.settings";

	/** The settings file's name, in the {@code .parley-server-admin} folder in the home folder, when no other is named */
	public static final String FILE_NAME = "settings.properties";

	/** The secret file's name, beside the settings file */
	public static final String SECRET_FILE_NAME = "data-store.secret";

	/** The setting that holds where the admin keeps what it knows */
	public static final String DATA_STORE = "dataStore";

	/** The name of the data store's secret setting in a {@code filesource:} URL */
	public static final String SECRET_SETTING = "password";

	private final FileSource file;

	/** @param file the settings file; it need not exist */
	public AdminSettings(FileSource file) {
		this.file = file;
	}

	/** @return the settings file the application is told of, else {@code .parley-server-admin/settings.properties} in the home folder of the user running it */
	public static AdminSettings of(String named) throws IOException {
		if (named == null || named.trim().isEmpty()) {
			named = System.getProperty("user.home") + "/.parley-server-admin/" + FILE_NAME;
		}
		return new AdminSettings(FileSource.of(named.trim()));
	}

	/** @return where the settings file is, for showing to the administrator */
	public String getLocation() {
		return file.toString();
	}

	/** @return the data store as the settings file has it, null when there is none (or no file) */
	public synchronized String getDataStore() {
		try {
			if (!file.exists()) {
				return null;
			}
			Properties p = new Properties();
			try (InputStream in = file.getInputStream()) {
				p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
			}
			String value = p.getProperty(DATA_STORE);
			return value == null || value.trim().isEmpty() ? null : value.trim();
		} catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	/** @return the data store with no secret in view, for showing: a URL's settings are hidden */
	public String getDataStoreForDisplay() {
		String store = getDataStore();
		return store == null ? null : FileSourceFactory.safe(store);
	}

	/** @return true when the settings file says where the data store is */
	public boolean isConfigured() {
		return getDataStore() != null;
	}

	/** @return a folder beside the settings file, to suggest to a person who has no preference */
	public String getSuggestedDataStore() {
		try {
			FileSource parent = file.getAbsoluteFile().getParentFile();
			return parent == null ? "" : parent.getChild("data").getAbsolutePath();
		} catch (IOException | RuntimeException e) {
			return "";
		}
	}

	/** @return the data store, opened as a folder */
	public FileSource open() throws IOException {
		String store = getDataStore();
		if (store == null) {
			throw new IOException("The data store has not been chosen");
		}
		FileSource folder = FileSource.of(store);
		if (!folder.exists() && !folder.mkdirs()) {
			throw new IOException("Can't make the data store folder " + FileSourceFactory.safe(store));
		}
		if (!folder.isDirectory()) {
			throw new IOException(FileSourceFactory.safe(store) + " is not a folder");
		}
		return folder;
	}

	/**
	 * Keep where the data store is, and its secret if it needs one, once: the data store of a configured admin is not
	 * changed here, since what is installed would be left behind in the old one.
	 * <p>
	 * The data store is tried first (opened, and made if it is a folder that is not there yet); nothing is written when it
	 * can't be used. With a secret the URL gets {@code password=@file:<secret file>} and the secret goes in that file,
	 * readable by its owner only.
	 *
	 * @param url a path, or a {@code filesource:} URL when a secret is given
	 * @param secret the secret the URL needs, or null or empty for none; never kept anywhere but the secret file
	 * @throws IllegalStateException if a data store is already chosen
	 * @throws IllegalArgumentException if the URL is empty, or a secret is given without a {@code filesource:} URL or the
	 *         URL has a password of its own
	 * @throws IOException if the data store can't be used or a file can't be written
	 */
	public synchronized void configure(String url, String secret) throws IOException {
		if (isConfigured()) {
			throw new IllegalStateException("The data store is already chosen. To use another, change " + file
					+ " and restart the application; what is installed is not moved.");
		}
		if (url == null || url.trim().isEmpty()) {
			throw new IllegalArgumentException("Say where to keep what is installed");
		}
		String store = url.trim();
		boolean hasSecret = secret != null && !secret.isEmpty();
		FileSource secretFile = null;
		if (hasSecret) {
			if (!store.startsWith("filesource:")) {
				throw new IllegalArgumentException("A secret goes with a filesource: URL, which says what kind of file system it is");
			}
			if (store.contains(SECRET_SETTING + "=")) {
				throw new IllegalArgumentException("The URL has a " + SECRET_SETTING + " already: leave the secret out, or the " + SECRET_SETTING + " out of the URL");
			}
			secretFile = file.getParentFile().getChild(SECRET_FILE_NAME);
			store = store + (store.contains("?") ? "&" : "?") + SECRET_SETTING + "=@file:" + secretFile.getAbsolutePath();
		}
		FileSource parent = file.getParentFile();
		if (parent != null && !parent.exists() && !parent.mkdirs()) {
			throw new IOException("Can't make the folder " + parent);
		}
		boolean secretMade = false;
		try {
			if (hasSecret) {
				write(secretFile, secret);
				secretMade = true;
			}
			// the data store has to work before it is kept
			FileSource folder = FileSource.of(store);
			if (!folder.exists() && !folder.mkdirs()) {
				throw new IOException("Can't make the data store folder " + FileSourceFactory.safe(store));
			}
			if (!folder.isDirectory()) {
				throw new IOException(FileSourceFactory.safe(store) + " is not a folder");
			}
			Properties p = new Properties();
			p.setProperty(DATA_STORE, store);
			java.io.StringWriter text = new java.io.StringWriter();
			p.store(text, "Parley Server Admin: where it keeps what is installed");
			write(file, text.toString());
			secretMade = false;
		} finally {
			if (secretMade && secretFile.exists()) {
				secretFile.delete();
			}
		}
	}

	/** writes the text and lets only the owner read and change the file */
	private static void write(FileSource f, String text) throws IOException {
		if (!f.exists()) {
			try (OutputStream out = f.getOutputStream()) {
				// made empty first, so it is owner-only before it holds anything
			}
			f.setGroupReadable(false);
			f.setGroupWritable(false);
			f.setOtherReadable(false);
			f.setOtherWritable(false);
		}
		try (OutputStream out = f.getOutputStream()) {
			out.write(text.getBytes(StandardCharsets.UTF_8));
		}
	}
}
