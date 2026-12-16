package us.bringardner.parley.server.admin;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import us.bringardner.parley.files.FileSource;

/**
 * The admin's own record of what is installed. A folder holds one file, {@value #INDEX}, with one line for each
 * installed server: {@code uuid,kind,name}, the name written so that it holds no comma or line break (URL encoded),
 * and one settings file, {@code <uuid>.properties}, for each. The settings file holds only the settings that were set;
 * a setting that is not in it has the server's default. The UUID is the identity of an installed server, so a rename
 * changes the index and nothing else.
 */
public class SetupStore {

	/** The servlet context attribute that holds the {@link SetupStore} */
	public static final String ATTRIBUTE = "us.bringardner.parley.server.admin.SetupStore";

	/** The name of the index file */
	public static final String INDEX = "setups.txt";

	private final FileSource folder;

	/**
	 * @param folder where the admin keeps its files; made when the first server is installed
	 */
	public SetupStore(FileSource folder) {
		this.folder = folder;
	}

	/** @return where the files are kept, for showing to the administrator */
	public String getLocation() {
		return folder.toString();
	}

	/** @return everything installed, in the order it was installed */
	public synchronized List<Setup> list() {
		try {
			List<Setup> ret = new ArrayList<>();
			for (String[] line : readIndex()) {
				ret.add(new Setup(line[0], line[1], line[2], readValues(line[0])));
			}
			return ret;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** @return the installed server with that id, null if there is none */
	public synchronized Setup get(String id) {
		for (Setup s : list()) {
			if (s.getId().equals(id)) {
				return s;
			}
		}
		return null;
	}

	/**
	 * Keep a new installed server.
	 *
	 * @param kind   the id of the kind of server
	 * @param name   what the administrator calls it
	 * @param values the settings that were set, by full name
	 * @return what was kept, with the id that was made for it
	 */
	public synchronized Setup create(String kind, String name, Map<String, String> values) {
		try {
			String id = UUID.randomUUID().toString();
			List<String[]> index = readIndex();
			writeValues(id, values);
			index.add(new String[] { id, kind, name });
			writeIndex(index);
			return new Setup(id, kind, name, values);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Change the name and the settings of an installed server; its id and kind stay.
	 *
	 * @return what was kept, null if there is no server with that id
	 */
	public synchronized Setup update(String id, String name, Map<String, String> values) {
		try {
			List<String[]> index = readIndex();
			for (String[] line : index) {
				if (line[0].equals(id)) {
					writeValues(id, values);
					line[2] = name;
					writeIndex(index);
					return new Setup(id, line[1], name, values);
				}
			}
			return null;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private List<String[]> readIndex() throws IOException {
		List<String[]> ret = new ArrayList<>();
		FileSource file = folder.getChild(INDEX);
		if (!file.exists()) {
			return ret;
		}
		String text;
		try (InputStream in = file.getInputStream()) {
			text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		for (String line : text.split("\n")) {
			if (line.trim().isEmpty() || line.startsWith("#")) {
				continue;
			}
			String[] f = line.split(",", 3);
			if (f.length < 3) {
				throw new IOException("A line of " + file + " is not uuid,kind,name: " + line);
			}
			ret.add(new String[] { f[0], f[1], URLDecoder.decode(f[2].trim(), StandardCharsets.UTF_8) });
		}
		return ret;
	}

	private void writeIndex(List<String[]> index) throws IOException {
		StringBuilder buf = new StringBuilder("# uuid,kind,name\n");
		for (String[] line : index) {
			buf.append(line[0]).append(',').append(line[1]).append(',')
					.append(URLEncoder.encode(line[2], StandardCharsets.UTF_8)).append('\n');
		}
		replace(folder.getChild(INDEX), buf.toString().getBytes(StandardCharsets.UTF_8));
	}

	private Map<String, String> readValues(String id) throws IOException {
		Map<String, String> ret = new LinkedHashMap<>();
		FileSource file = folder.getChild(id + ".properties");
		if (file.exists()) {
			Properties p = new Properties();
			try (InputStream in = file.getInputStream()) {
				p.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
			}
			for (String key : new java.util.TreeSet<>(p.stringPropertyNames())) {
				ret.put(key, p.getProperty(key));
			}
		}
		return ret;
	}

	private void writeValues(String id, Map<String, String> values) throws IOException {
		Properties p = new Properties();
		values.forEach(p::setProperty);
		java.io.StringWriter w = new java.io.StringWriter();
		p.store(w, null);
		replace(folder.getChild(id + ".properties"), w.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** write beside the file and move it into place, so a file is never half written */
	private void replace(FileSource file, byte[] bytes) throws IOException {
		if (!folder.exists() && !folder.mkdirs()) {
			throw new IOException("Can't make " + folder);
		}
		FileSource temp = folder.getChild("." + file.getName() + ".new");
		try (OutputStream out = temp.getOutputStream()) {
			out.write(bytes);
		}
		if (!temp.renameTo(file, true)) {
			temp.delete();
			throw new IOException("Can't replace " + file);
		}
	}
}
