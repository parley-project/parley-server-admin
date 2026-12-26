package us.bringardner.parley.server.admin;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import us.bringardner.parley.files.FileSource;

/**
 * The admin's own record of what is installed. A folder holds one file, {@value #INDEX}, with one line for each
 * installed server: {@code uuid,kind,name,group}, the name written so that it holds no comma or line break (URL
 * encoded) and the group the id of a group or empty, and one settings file, {@code <kind>-<uuid>.properties} (such as {@code ircserver-<uuid>.properties}), for each. The
 * groups are in {@value #GROUPS}, one line {@code uuid,name} for each, with one settings file {@code group-<uuid>.properties} for each as well. The global settings, which every installed server gets, are in {@value #GLOBAL}. The settings file holds only the settings that were set;
 * a setting that is not in it has the server's default. The UUID is the identity of an installed server, so a rename
 * changes the index and nothing else.
 */
public class SetupStore {

	/** The servlet context attribute that holds the {@link SetupStore} */
	public static final String ATTRIBUTE = "us.bringardner.parley.server.admin.SetupStore";

	/** The name of the index file */
	public static final String INDEX = "setups.txt";

	/** The name of the file that lists the groups */
	public static final String GROUPS = "groups.txt";

	/** The name of the file that holds the global settings: the ones every installed server gets, by bare key */
	public static final String GLOBAL = "global.properties";

	/** The name of the file that lists the VM names a person has created, one on each line */
	public static final String VM_NAMES = "vm-names.txt";

	/** The name of the file that lists the admin requests a person has hidden, one line {@code uuid,request id} for each */
	public static final String HIDDEN = "hidden-requests.txt";

	/**
	 * The name of the file that lists the admin requests a person has added, one line
	 * {@code uuid,request id,when,consumer,details check} for each
	 */
	public static final String ADDED = "added-requests.txt";

	/** An admin request a person has given to a consumer: to whom, when, and a check of the details given */
	public static final class Added {
		private final String to;
		private final long at;
		private final String check;

		private Added(String to, long at, String check) {
			this.to = to;
			this.at = at;
			this.check = check;
		}

		/** @return the name of the server it was given to */
		public String getTo() {
			return to;
		}

		/** @return when, in milliseconds since 1970 */
		public long getAt() {
			return at;
		}

		/** @return true if these are the details that were given; a request that changed has not been added */
		public boolean gave(String details) {
			return check.equals(check(details));
		}

		private static String check(String details) {
			return Integer.toHexString(details.hashCode());
		}
	}

	private final FileSource folder;

	/**
	 * What each file holds, once read or written (empty: there is no such file). This store is the only writer of its
	 * files, so it reads each one once and then keeps it up to date; a file changed by anything else is seen when the
	 * application starts again.
	 */
	private final Map<String, Optional<byte[]>> kept = new ConcurrentHashMap<>();

	/**
	 * @param folder where the admin keeps its files; made when the first server is installed
	 */
	public SetupStore(FileSource folder) {
		this.folder = folder;
	}

	/** @return what the file holds, null when there is none */
	private byte[] read(String name) throws IOException {
		Optional<byte[]> ret = kept.get(name);
		if (ret == null) {
			ret = Optional.empty();
			FileSource file = folder.getChild(name);
			if (file.exists()) {
				try (InputStream in = file.getInputStream()) {
					ret = Optional.of(in.readAllBytes());
				}
			}
			kept.put(name, ret);
		}
		return ret.orElse(null);
	}

	/** @return where the files are kept, for showing to the administrator */
	public String getLocation() {
		return us.bringardner.parley.files.FileSourceFactory.safe(folder.toString());
	}

	/** @return everything installed, in the order it was installed */
	public synchronized List<Setup> list() {
		try {
			List<Setup> ret = new ArrayList<>();
			for (String[] line : readIndex()) {
				ret.add(new Setup(line[0], line[1], line[2], line[3], readValues(setupFile(line[1], line[0])), line[4]));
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
		return create(kind, name, "", values);
	}

	/**
	 * Keep a new installed server.
	 *
	 * @param group the id of the group it is in, empty for none
	 * @see #create(String, String, Map)
	 */
	public synchronized Setup create(String kind, String name, String group, Map<String, String> values) {
		try {
			String id = UUID.randomUUID().toString();
			List<String[]> index = readIndex();
			writeValues(setupFile(kind, id), values);
			index.add(new String[] { id, kind, name, group == null ? "" : group, "" });
			writeIndex(index);
			return new Setup(id, kind, name, group, values);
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
		Setup s = get(id);
		return s == null ? null : update(id, name, s.getGroup(), values);
	}

	/**
	 * Change the name, the group and the settings of an installed server; its id and kind stay.
	 *
	 * @param group the id of its group, empty for none
	 * @return what was kept, null if there is no server with that id
	 */
	public synchronized Setup update(String id, String name, String group, Map<String, String> values) {
		try {
			List<String[]> index = readIndex();
			for (String[] line : index) {
				if (line[0].equals(id)) {
					writeValues(setupFile(line[1], id), values);
					line[2] = name;
					line[3] = group == null ? "" : group;
					writeIndex(index);
					return new Setup(id, line[1], name, line[3], values, line[4]);
				}
			}
			return null;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Keep the VM name of an installed server.
	 *
	 * @param vm the VM name, empty for none; letters, digits, - and _
	 */
	public synchronized void setVm(String id, String vm) {
		try {
			List<String[]> index = readIndex();
			for (String[] line : index) {
				if (line[0].equals(id)) {
					line[4] = vm == null ? "" : vm;
					writeIndex(index);
					return;
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** @return the VM names a person has created, in the order they were created */
	public synchronized List<String> listVmNames() {
		try {
			return readLines(VM_NAMES);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Keep a created VM name, or forget it */
	public synchronized void setVmName(String name, boolean created) {
		try {
			List<String> names = readLines(VM_NAMES);
			if (created == names.contains(name)) {
				return;
			}
			if (created) {
				names.add(name);
			} else {
				names.remove(name);
			}
			writeLines(VM_NAMES, "# VM names", names);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Take an installed server away: its line in the index and its settings file.
	 *
	 * @return false if there is no server with that id
	 */
	public synchronized boolean delete(String id) {
		try {
			List<String[]> index = readIndex();
			for (int i = 0; i < index.size(); i++) {
				if (index.get(i)[0].equals(id)) {
					String kind = index.get(i)[1];
					index.remove(i);
					writeIndex(index);
					removeValues(setupFile(kind, id));
					forgetRequests(id);
					return true;
				}
			}
			return false;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Take a group away. A group that still has servers in it is not deleted, because that would change the settings
	 * of every one of them.
	 *
	 * @return false if there is no group with that id
	 * @throws IllegalStateException naming the servers that are still in it
	 */
	public synchronized boolean deleteGroup(String id) {
		try {
			List<String[]> groups = readGroups();
			for (int i = 0; i < groups.size(); i++) {
				if (groups.get(i)[0].equals(id)) {
					List<String> members = new ArrayList<>();
					for (Setup s : list()) {
						if (s.getGroup().equals(id)) {
							members.add(s.getName());
						}
					}
					if (!members.isEmpty()) {
						throw new IllegalStateException("The group still has servers in it: " + String.join(", ", members));
					}
					groups.remove(i);
					writeGroups(groups);
					removeValues(groupFile(id));
					return true;
				}
			}
			return false;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * The name of the file that holds the settings of an installed server: its kind, so that a person looking at the
	 * folder knows what it is for, then its id, such as {@code ircserver-4ae476d8-....properties}. The kind is made lower case
	 * and keeps only letters, digits and {@code . _}.
	 */
	static String setupFile(String kind, String id) {
		String k = kind == null ? "" : kind.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._]", "");
		return (k.isEmpty() ? "server" : k) + "-" + id + ".properties";
	}

	/** The name of the file that holds the settings a group shares, such as {@code group-4ae476d8-....properties} */
	static String groupFile(String id) {
		return "group-" + id + ".properties";
	}

	private void removeValues(String fileName) throws IOException {
		FileSource file = folder.getChild(fileName);
		kept.remove(fileName); // read again if this fails
		if (file.exists() && !file.delete()) {
			throw new IOException("Can't delete " + file);
		}
		kept.put(fileName, Optional.empty());
	}

	/**
	 * @param setup   the id of the installed server that produces the request
	 * @param request the id it gives the request
	 * @return true if a person has hidden it
	 */
	public synchronized boolean isHidden(String setup, String request) {
		try {
			return readHidden().contains(hiddenLine(setup, request));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Hide an admin request, or show it again. */
	public synchronized void setHidden(String setup, String request, boolean hidden) {
		try {
			List<String> lines = readHidden();
			String line = hiddenLine(setup, request);
			if (hidden == lines.contains(line)) {
				return;
			}
			if (hidden) {
				lines.add(line);
			} else {
				lines.remove(line);
			}
			writeHidden(lines);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** @return what was done with an admin request, or null if it was never added */
	public synchronized Added added(String setup, String request) {
		String start = hiddenLine(setup, request) + ",";
		try {
			for (String line : readLines(ADDED)) {
				if (line.startsWith(start)) {
					String[] p = line.split(",", -1);
					return new Added(URLDecoder.decode(p[3], StandardCharsets.UTF_8), Long.parseLong(p[2]), p[4]);
				}
			}
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return null;
	}

	/** Remember that an admin request was given to a consumer now. */
	public synchronized void setAdded(String setup, String request, String consumer, String details) {
		String start = hiddenLine(setup, request) + ",";
		try {
			List<String> lines = readLines(ADDED);
			lines.removeIf(l -> l.startsWith(start));
			lines.add(start + System.currentTimeMillis() + "," + URLEncoder.encode(consumer, StandardCharsets.UTF_8) + ","
					+ Added.check(details));
			writeLines(ADDED, "# uuid,request id,when,consumer,details check", lines);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static String hiddenLine(String setup, String request) {
		return setup + "," + URLEncoder.encode(request, StandardCharsets.UTF_8);
	}

	/** what was hidden or added for a server that is gone */
	private void forgetRequests(String setup) throws IOException {
		List<String> lines = readLines(HIDDEN);
		if (lines.removeIf(l -> l.startsWith(setup + ","))) {
			writeHidden(lines);
		}
		lines = readLines(ADDED);
		if (lines.removeIf(l -> l.startsWith(setup + ","))) {
			writeLines(ADDED, "# uuid,request id,when,consumer,details check", lines);
		}
	}

	private List<String> readHidden() throws IOException {
		return readLines(HIDDEN);
	}

	private List<String> readLines(String name) throws IOException {
		List<String> ret = new ArrayList<>();
		byte[] bytes = read(name);
		if (bytes != null) {
			for (String line : new String(bytes, StandardCharsets.UTF_8).split("\n")) {
				if (!line.trim().isEmpty() && !line.startsWith("#")) {
					ret.add(line.trim());
				}
			}
		}
		return ret;
	}

	private void writeHidden(List<String> lines) throws IOException {
		writeLines(HIDDEN, "# uuid,request id", lines);
	}

	private void writeLines(String name, String heading, List<String> lines) throws IOException {
		StringBuilder buf = new StringBuilder(heading).append('\n');
		for (String line : lines) {
			buf.append(line).append('\n');
		}
		replace(folder.getChild(name), buf.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** @return the global settings, by bare key; empty when none was given */
	public synchronized Map<String, String> getGlobal() {
		try {
			return readValues(GLOBAL);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Keep the global settings, by bare key; they replace what was kept */
	public synchronized void setGlobal(Map<String, String> values) {
		try {
			writeValues(GLOBAL, values);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** @return every group, in the order they were made */
	public synchronized List<Group> listGroups() {
		try {
			List<Group> ret = new ArrayList<>();
			for (String[] line : readGroups()) {
				ret.add(new Group(line[0], line[1], readValues(groupFile(line[0]))));
			}
			return ret;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** @return the group with that id, null if there is none */
	public synchronized Group getGroup(String id) {
		for (Group g : listGroups()) {
			if (g.getId().equals(id)) {
				return g;
			}
		}
		return null;
	}

	/**
	 * Keep a new group.
	 *
	 * @param values the settings its members share, by bare key
	 */
	public synchronized Group createGroup(String name, Map<String, String> values) {
		try {
			String id = UUID.randomUUID().toString();
			List<String[]> groups = readGroups();
			writeValues(groupFile(id), values);
			groups.add(new String[] { id, name });
			writeGroups(groups);
			return new Group(id, name, values);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** @return what was kept, null if there is no group with that id */
	public synchronized Group updateGroup(String id, String name, Map<String, String> values) {
		try {
			List<String[]> groups = readGroups();
			for (String[] line : groups) {
				if (line[0].equals(id)) {
					writeValues(groupFile(id), values);
					line[1] = name;
					writeGroups(groups);
					return new Group(id, name, values);
				}
			}
			return null;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private List<String[]> readGroups() throws IOException {
		List<String[]> ret = new ArrayList<>();
		byte[] bytes = read(GROUPS);
		if (bytes == null) {
			return ret;
		}
		String text = new String(bytes, StandardCharsets.UTF_8);
		for (String line : text.split("\n")) {
			if (line.trim().isEmpty() || line.startsWith("#")) {
				continue;
			}
			String[] f = line.split(",", 2);
			if (f.length < 2) {
				throw new IOException("A line of " + folder.getChild(GROUPS) + " is not uuid,name: " + line);
			}
			ret.add(new String[] { f[0], URLDecoder.decode(f[1].trim(), StandardCharsets.UTF_8) });
		}
		return ret;
	}

	private void writeGroups(List<String[]> groups) throws IOException {
		StringBuilder buf = new StringBuilder("# uuid,name\n");
		for (String[] line : groups) {
			buf.append(line[0]).append(',').append(URLEncoder.encode(line[1], StandardCharsets.UTF_8)).append('\n');
		}
		replace(folder.getChild(GROUPS), buf.toString().getBytes(StandardCharsets.UTF_8));
	}

	private List<String[]> readIndex() throws IOException {
		List<String[]> ret = new ArrayList<>();
		byte[] bytes = read(INDEX);
		if (bytes == null) {
			return ret;
		}
		String text = new String(bytes, StandardCharsets.UTF_8);
		for (String line : text.split("\n")) {
			if (line.trim().isEmpty() || line.startsWith("#")) {
				continue;
			}
			String[] f = line.split(",", -1);
			if (f.length < 3) {
				throw new IOException("A line of " + folder.getChild(INDEX) + " is not uuid,kind,name,group: " + line);
			}
			// a line from before there were groups has no fourth field
			ret.add(new String[] { f[0], f[1], URLDecoder.decode(f[2].trim(), StandardCharsets.UTF_8),
					f.length > 3 ? f[3].trim() : "", f.length > 4 ? f[4].trim() : "" });
		}
		return ret;
	}

	private void writeIndex(List<String[]> index) throws IOException {
		StringBuilder buf = new StringBuilder("# uuid,kind,name,group,vm\n");
		for (String[] line : index) {
			buf.append(line[0]).append(',').append(line[1]).append(',')
					.append(URLEncoder.encode(line[2], StandardCharsets.UTF_8)).append(',').append(line[3]).append(',').append(line[4]).append('\n');
		}
		replace(folder.getChild(INDEX), buf.toString().getBytes(StandardCharsets.UTF_8));
	}

	private Map<String, String> readValues(String fileName) throws IOException {
		Map<String, String> ret = new LinkedHashMap<>();
		byte[] bytes = read(fileName);
		if (bytes != null) {
			Properties p = new Properties();
			p.load(new java.io.InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8));
			for (String key : new java.util.TreeSet<>(p.stringPropertyNames())) {
				ret.put(key, p.getProperty(key));
			}
		}
		return ret;
	}

	private void writeValues(String fileName, Map<String, String> values) throws IOException {
		Properties p = new Properties();
		values.forEach(p::setProperty);
		java.io.StringWriter w = new java.io.StringWriter();
		p.store(w, null);
		replace(folder.getChild(fileName), w.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** write beside the file and move it into place, so a file is never half written */
	private void replace(FileSource file, byte[] bytes) throws IOException {
		if (!folder.exists() && !folder.mkdirs()) {
			throw new IOException("Can't make " + folder);
		}
		FileSource temp = folder.getChild("." + file.getName() + ".new");
		String name = file.getName();
		kept.remove(name); // read again if this fails
		try (OutputStream out = temp.getOutputStream()) {
			out.write(bytes);
		}
		if (!temp.renameTo(file, true)) {
			temp.delete();
			throw new IOException("Can't replace " + file);
		}
		kept.put(name, Optional.of(bytes));
	}
}
