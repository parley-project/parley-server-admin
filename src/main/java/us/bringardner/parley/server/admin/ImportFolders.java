package us.bringardner.parley.server.admin;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import us.bringardner.parley.files.FileSource;

/**
 * Folders on the server's own disk that a file may be imported from, such as the one that holds the certificate. Whoever
 * deploys the application names them in the setting {@value #SETTING}, separated by commas; without it there are none.
 * A file chosen in one is copied into the data store, so a setting still holds a path inside it (decisions T246, T248,
 * T250), and after the file is renewed it is imported again.
 * <p>
 * The folders are read as the account this application runs under. An import takes nothing outside them, whatever a symbolic
 * link in them points to.
 *
 * @since 2.0.1
 */
public final class ImportFolders {

	/** The deployment setting that names the folders */
	public static final String SETTING = "parley.admin.importFolders";

	/** The folder, inside the servers folder of the data store, that imported files are kept in */
	public static final String IMPORTED = "imported";

	/** A different file of that name was imported before: it is replaced only when the person says so */
	public static final class AlreadyThere extends IOException {
		private static final long serialVersionUID = 1L;

		AlreadyThere(String message) {
			super(message);
		}
	}

	private ImportFolders() {
	}

	/** @return the folders that are named and are there, none when the setting is not given */
	public static List<String> of(DeploySettings settings) {
		List<String> ret = new ArrayList<>();
		if (settings == null) {
			return ret;
		}
		for (String folder : settings.get(SETTING, "").split(",")) {
			String f = folder.trim();
			if (!f.isEmpty() && Paths.get(f).isAbsolute() && Files.isDirectory(Paths.get(f))) {
				ret.add(f);
			}
		}
		return ret;
	}

	/**
	 * Copies a file of one of the folders into the data store.
	 *
	 * @param settings what was deployed, which names the folders
	 * @param store where the files the settings name are
	 * @param folder one of the {@link #of folders}
	 * @param path the file's path inside it
	 * @param replace true to replace a different file of that name imported before
	 * @return what a setting holds: the file's path inside the servers folder
	 */
	public static String importFile(DeploySettings settings, DataStoreFiles store, String folder, String path, boolean replace)
			throws IOException {
		if (!of(settings).contains(folder)) {
			throw new IOException("Files can't be imported from that folder.");
		}
		String inside = path == null ? "" : path.replaceAll("^[/\\\\]+", "");
		byte[] content;
		String name;
		try {
			Path root = Paths.get(folder).toRealPath();
			Path file = root.resolve(inside).toRealPath();
			if (!file.startsWith(root) || !Files.isRegularFile(file)) {
				throw new IOException("Choose a file inside " + folder + ".");
			}
			name = Paths.get(inside).getFileName().toString();
			content = Files.readAllBytes(file);
		} catch (InvalidPathException | java.nio.file.NoSuchFileException e) {
			throw new IOException("Choose a file inside " + folder + ".", e);
		} catch (java.nio.file.AccessDeniedException e) {
			throw new IOException("The account this application runs under may not read that file.", e);
		}
		FileSource dir = store.folder().getChild(IMPORTED);
		if (!dir.exists() && !dir.mkdirs()) {
			throw new IOException("The " + IMPORTED + " folder can't be made in the data store.");
		}
		FileSource target = dir.getChild(name);
		if (target.exists()) {
			byte[] held;
			try (InputStream in = target.getInputStream()) {
				held = in.readAllBytes();
			}
			if (Arrays.equals(held, content)) {
				return IMPORTED + "/" + name;
			}
			if (!replace) {
				throw new AlreadyThere("A different " + name + " was imported before.");
			}
		}
		try (OutputStream out = target.getOutputStream()) {
			out.write(content);
		}
		return IMPORTED + "/" + name;
	}
}
