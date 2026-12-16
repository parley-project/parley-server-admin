package us.bringardner.parley.server.admin.web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import us.bringardner.parley.core.setting.SettingProblem;
import us.bringardner.parley.net.server.ParleyServer;
import us.bringardner.parley.server.admin.Group;
import us.bringardner.parley.server.admin.Ports;
import us.bringardner.parley.server.admin.ServerDescription;
import us.bringardner.parley.server.admin.ServerEntry;
import us.bringardner.parley.server.admin.ServerList;
import us.bringardner.parley.server.admin.Setup;
import us.bringardner.parley.server.admin.SetupStore;

/**
 * The JSON the page uses, under {@code /api/}. The admin knows nothing about a server except what the server says: the
 * settings come from a server of that kind that is made and not started.
 * <ul>
 * <li>{@code GET servers}: {@code {"servers":[{"id","label","description"}]}}</li>
 * <li>{@code GET servers/<id>}: the server and its settings, {@code {"id","label","description","settings":[...]}}</li>
 * <li>{@code POST servers/<id>/check}, body {@code {"group","settings":{name:value}}}: {@code {"problems":[{"key","message"}]}}</li>
 * <li>{@code GET setups}: what is installed, {@code {"setups":[{"id","kind","name","group","groupName"}]}}</li>
 * <li>{@code POST setups}, body {@code {"kind","name","group","settings"}}: installs; 201 with {@code {"id"}}, or 422
 * with {@code {"problems"}}</li>
 * <li>{@code GET setups/<uuid>}: {@code {"id","kind","name","group":{"id","name"}|null,"values":{...},
 * "inherited":{full name: the group's value},"server":{...as servers/<id>}}}</li>
 * <li>{@code PUT setups/<uuid>}, body {@code {"name","group","settings"}}: changes them; 200, or 422</li>
 * <li>{@code GET setups/<uuid>} also gives {@code "ports"}: the added ports, each {@code {"name","port","address","secure",
 * "maxConnections","required","retryInterval"}} with the fields it has (they are the server's {@code listeners} setting)</li>
 * <li>{@code PUT setups/<uuid>/ports}, body {@code {"ports":[...]}}: replaces the added ports, the server checking them;
 * 200 with {@code {"ports"}}, or 422. Saving the settings leaves the ports as they are.</li>
 * <li>{@code GET groups}: {@code {"groups":[{"id","name","members"}]}}</li>
 * <li>{@code POST groups}, body {@code {"name","settings"}}: 201 with {@code {"id"}}, or 422</li>
 * <li>{@code GET groups/<uuid>}: {@code {"id","name","values":{bare key:value},"members":[{"id","name","kind"}],
 * "settings":[...]}}, the settings being the ones the members' servers have, each once, with the members it applies
 * to</li>
 * <li>{@code PUT groups/<uuid>}, body {@code {"name","settings"}}: the shared settings are checked by each member's
 * server; 200, or 422. Without {@code settings} it only renames.</li>
 * </ul>
 */
public class ApiServlet extends HttpServlet {

	private static final long serialVersionUID = 1L;
	private static final ObjectMapper JSON = new ObjectMapper();

	@Override
	protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
		String[] p = path(req);
		if (p.length == 1 && p[0].equals("servers")) {
			servers(res);
		} else if (p.length == 2 && p[0].equals("servers")) {
			ServerEntry e = list().find(p[1]);
			if (e == null) {
				res.sendError(404);
			} else {
				send(res, 200, describe(e));
			}
		} else if (p.length == 1 && p[0].equals("setups")) {
			List<Map<String, Object>> setups = new ArrayList<>();
			for (Setup s : store().list()) {
				Map<String, Object> m = new LinkedHashMap<>();
				Group g = store().getGroup(s.getGroup());
				m.put("id", s.getId());
				m.put("kind", s.getKind());
				m.put("name", s.getName());
				m.put("group", g == null ? "" : g.getId());
				m.put("groupName", g == null ? "" : g.getName());
				setups.add(m);
			}
			send(res, 200, Map.of("setups", setups, "location", store().getLocation()));
		} else if (p.length == 2 && p[0].equals("setups")) {
			setup(res, p[1]);
		} else if (p.length == 1 && p[0].equals("groups")) {
			List<Map<String, Object>> groups = new ArrayList<>();
			List<Setup> all = store().list();
			for (Group g : store().listGroups()) {
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("id", g.getId());
				m.put("name", g.getName());
				m.put("members", all.stream().filter(s -> s.getGroup().equals(g.getId())).count());
				groups.add(m);
			}
			send(res, 200, Map.of("groups", groups));
		} else if (p.length == 2 && p[0].equals("groups")) {
			group(res, p[1]);
		} else {
			res.sendError(404);
		}
	}

	@Override
	protected void doPost(HttpServletRequest req, HttpServletResponse res) throws IOException {
		String[] p = path(req);
		if (p.length == 3 && p[0].equals("servers") && p[2].equals("check")) {
			ServerEntry e = list().find(p[1]);
			if (e == null) {
				res.sendError(404);
				return;
			}
			Map<String, Object> body = body(req);
			send(res, 200, Map.of("problems", problems(e, null, values(body), groupValues(text(body.get("group"))))));
		} else if (p.length == 1 && p[0].equals("setups")) {
			Map<String, Object> body = body(req);
			ServerEntry e = list().find(text(body.get("kind")));
			if (e == null) {
				res.sendError(404, "That kind of server is not installed here");
				return;
			}
			String name = text(body.get("name"));
			String groupId = text(body.get("group"));
			Map<String, String> values = values(body);
			List<Map<String, String>> problems = setupProblems(e, name, groupId, values);
			if (!problems.isEmpty()) {
				send(res, 422, Map.of("problems", problems));
				return;
			}
			Setup s = store().create(e.getId(), name.trim(), groupId, kept(e, values, groupValues(groupId)));
			send(res, 201, Map.of("id", s.getId()));
		} else if (p.length == 1 && p[0].equals("groups")) {
			Map<String, Object> body = body(req);
			String name = text(body.get("name"));
			if (name.trim().isEmpty()) {
				send(res, 422, Map.of("problems", List.of(Map.of("key", "name", "message", "needs a name"))));
				return;
			}
			Group g = store().createGroup(name.trim(), Map.of());
			send(res, 201, Map.of("id", g.getId()));
		} else {
			res.sendError(404);
		}
	}

	@Override
	protected void doPut(HttpServletRequest req, HttpServletResponse res) throws IOException {
		String[] p = path(req);
		if (p.length == 2 && p[0].equals("setups")) {
			Setup current = store().get(p[1]);
			ServerEntry e = current == null ? null : list().find(current.getKind());
			if (e == null) {
				res.sendError(404);
				return;
			}
			Map<String, Object> body = body(req);
			String name = text(body.get("name"));
			String groupId = text(body.get("group"));
			Map<String, String> values = values(body);
			List<Map<String, String>> problems = setupProblems(e, name, groupId, values);
			if (!problems.isEmpty()) {
				send(res, 422, Map.of("problems", problems));
				return;
			}
			Map<String, String> keep = kept(e, values, groupValues(groupId));
			// the ports are changed on their own (PUT setups/<uuid>/ports): saving the settings leaves them as they are
			String ports = current.getValues().get(listenersKey(e));
			if (ports != null) {
				keep.put(listenersKey(e), ports);
			}
			store().update(current.getId(), name.trim(), groupId, keep);
			send(res, 200, Map.of("id", current.getId()));
		} else if (p.length == 3 && p[0].equals("setups") && p[2].equals("ports")) {
			Setup current = store().get(p[1]);
			ServerEntry e = current == null ? null : list().find(current.getKind());
			if (e == null) {
				res.sendError(404);
				return;
			}
			Object given = body(req).get("ports");
			List<Map<String, String>> ports = new ArrayList<>();
			if (given instanceof List) {
				for (Object o : (List<?>) given) {
					Map<String, String> port = new LinkedHashMap<>();
					if (o instanceof Map) {
						((Map<?, ?>) o).forEach((k, v) -> port.put(String.valueOf(k), v == null ? "" : String.valueOf(v).trim()));
					}
					ports.add(port);
				}
			}
			List<Map<String, String>> problems = portProblems(e, ports);
			if (!problems.isEmpty()) {
				send(res, 422, Map.of("problems", problems));
				return;
			}
			Map<String, String> values = new LinkedHashMap<>(current.getValues());
			String text = Ports.format(ports);
			if (text.isEmpty()) {
				values.remove(listenersKey(e));
			} else {
				values.put(listenersKey(e), text);
			}
			store().update(current.getId(), current.getName(), current.getGroup(), values);
			send(res, 200, Map.of("ports", Ports.parse(text)));
		} else if (p.length == 2 && p[0].equals("groups")) {
			Group current = store().getGroup(p[1]);
			if (current == null) {
				res.sendError(404);
				return;
			}
			Map<String, Object> body = body(req);
			String name = text(body.get("name"));
			// a body with no settings only renames: the shared settings stay as they are
			Map<String, String> shared = new LinkedHashMap<>();
			if (body.containsKey("settings")) {
				values(body).forEach((k, v) -> {
					if (!v.trim().isEmpty()) {
						shared.put(k, v.trim());
					}
				});
			} else {
				shared.putAll(current.getValues());
			}
			List<Map<String, String>> problems = groupProblems(current, name, shared);
			if (!problems.isEmpty()) {
				send(res, 422, Map.of("problems", problems));
				return;
			}
			store().updateGroup(current.getId(), name.trim(), shared);
			send(res, 200, Map.of("id", current.getId()));
		} else {
			res.sendError(404);
		}
	}

	private void setup(HttpServletResponse res, String id) throws IOException {
		Setup s = store().get(id);
		if (s == null) {
			res.sendError(404);
			return;
		}
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", s.getId());
		m.put("kind", s.getKind());
		m.put("name", s.getName());
		Group g = store().getGroup(s.getGroup());
		m.put("group", g == null ? null : Map.of("id", g.getId(), "name", g.getName()));
		m.put("values", s.getValues());
		ServerEntry e = list().find(s.getKind());
		// a kind that is no longer on the class path can still be listed, but not described
		m.put("server", e == null ? null : describe(e));
		Map<String, String> inherited = new LinkedHashMap<>();
		if (e != null && g != null) {
			ServerDescription.layered(e.newServer(), g.getValues(), Map.of()).forEach(inherited::put);
		}
		m.put("inherited", inherited);
		m.put("ports", e == null ? List.of() : Ports.parse(s.getValues().get(listenersKey(e))));
		send(res, 200, m);
	}

	private void group(HttpServletResponse res, String id) throws IOException {
		Group g = store().getGroup(id);
		if (g == null) {
			res.sendError(404);
			return;
		}
		List<Map<String, Object>> members = new ArrayList<>();
		// the settings the members' servers have, each once, with the members it applies to
		Map<String, Map<String, Object>> shared = new LinkedHashMap<>();
		for (Setup s : store().list()) {
			if (!s.getGroup().equals(id)) {
				continue;
			}
			members.add(new LinkedHashMap<>(Map.of("id", s.getId(), "name", s.getName(), "kind", s.getKind())));
			ServerEntry e = list().find(s.getKind());
			if (e == null) {
				continue;
			}
			for (Map<String, Object> d : ServerDescription.settings(e.newServer())) {
				String bare = (String) d.get("name");
				Map<String, Object> m = shared.get(bare);
				if (m == null) {
					m = new LinkedHashMap<>(d);
					m.put("key", bare);
					m.put("appliesTo", new ArrayList<String>());
					shared.put(bare, m);
				} else {
					// servers that do not agree on a default have none to show; it is advanced only if it is for all
					if (!m.get("default").equals(d.get("default"))) {
						m.put("default", "");
					}
					m.put("advanced", (Boolean) m.get("advanced") && (Boolean) d.get("advanced"));
				}
				@SuppressWarnings("unchecked")
				List<String> applies = (List<String>) m.get("appliesTo");
				applies.add(s.getName());
			}
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", g.getId());
		out.put("name", g.getName());
		out.put("values", g.getValues());
		out.put("members", members);
		out.put("settings", new ArrayList<>(shared.values()));
		send(res, 200, out);
	}

	private void servers(HttpServletResponse res) throws IOException {
		List<Map<String, String>> servers = new ArrayList<>();
		for (ServerEntry e : list().list()) {
			Map<String, String> m = new LinkedHashMap<>();
			m.put("id", e.getId());
			m.put("label", e.getLabel());
			m.put("description", e.getDescription());
			servers.add(m);
		}
		send(res, 200, Map.of("servers", servers));
	}

	private Map<String, Object> describe(ServerEntry e) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", e.getId());
		m.put("label", e.getLabel());
		m.put("description", e.getDescription());
		m.put("settings", ServerDescription.settings(e.newServer()));
		return m;
	}

	/** what is wrong with a name and a set of values, by setting; the server says what is wrong with its own settings */
	private List<Map<String, String>> problems(ServerEntry e, String name, Map<String, String> values) {
		return problems(e, name, values, Map.of());
	}

	private List<Map<String, String>> problems(ServerEntry e, String name, Map<String, String> values,
			Map<String, String> shared) {
		List<Map<String, String>> ret = new ArrayList<>();
		if (name != null && name.trim().isEmpty()) {
			ret.add(Map.of("key", "name", "message", "needs a name"));
		}
		ParleyServer server = e.newServer();
		Set<String> known = ServerDescription.bareKeys(server).keySet();
		for (String key : values.keySet()) {
			if (!known.contains(key)) {
				ret.add(Map.of("key", key, "message", "is not a setting of " + e.getLabel()));
			}
		}
		// what the server will have: the group's shared settings with its own on top
		for (SettingProblem p : server.validateSettings(ServerDescription.layered(server, shared, values))) {
			boolean fromGroup = !values.containsKey(p.getKey());
			ret.add(Map.of("key", p.getKey(), "message", p.getMessage() + (fromGroup ? " (it comes from the group)" : "")));
		}
		return ret;
	}

	private List<Map<String, String>> setupProblems(ServerEntry e, String name, String groupId, Map<String, String> values) {
		if (!groupId.isEmpty() && store().getGroup(groupId) == null) {
			return List.of(Map.of("key", "group", "message", "is not a group"));
		}
		return problems(e, name, values, groupValues(groupId));
	}

	/** what is wrong with a group's name and shared settings: each member's server checks what it would get */
	private List<Map<String, String>> groupProblems(Group group, String name, Map<String, String> shared) {
		List<Map<String, String>> ret = new ArrayList<>();
		if (name.trim().isEmpty()) {
			ret.add(Map.of("key", "name", "message", "needs a name"));
		}
		Set<String> offered = new java.util.HashSet<>();
		List<String> reported = new ArrayList<>();
		for (Setup s : store().list()) {
			if (!s.getGroup().equals(group.getId())) {
				continue;
			}
			ServerEntry e = list().find(s.getKind());
			if (e == null) {
				continue;
			}
			ParleyServer server = e.newServer();
			Map<String, String> bare = ServerDescription.bareKeys(server);
			offered.addAll(bare.values());
			Map<String, String> effective = ServerDescription.layered(server, shared, s.getValues());
			for (SettingProblem p : server.validateSettings(effective)) {
				// only a problem with a value that comes from the group; a member's own value wins over it
				String key = bare.get(p.getKey());
				if (key != null && shared.containsKey(key) && !s.getValues().containsKey(p.getKey())
						&& !reported.contains(key + "|" + p.getMessage())) {
					reported.add(key + "|" + p.getMessage());
					ret.add(Map.of("key", key, "message", p.getMessage() + " (for " + s.getName() + ")"));
				}
			}
		}
		for (String key : shared.keySet()) {
			if (!offered.contains(key)) {
				ret.add(Map.of("key", key, "message", "is not a setting of any server in this group"));
			}
		}
		return ret;
	}

	/** the name the server reads its ports under, e.g. parley.irc.listeners */
	private String listenersKey(ServerEntry e) {
		return e.newServer().propertyName(ParleyServer.PROPERTY_LISTENERS);
	}

	/** what the server says is wrong with these ports; each has to give at least a name and a port */
	private List<Map<String, String>> portProblems(ServerEntry e, List<Map<String, String>> ports) {
		List<Map<String, String>> ret = new ArrayList<>();
		for (Map<String, String> port : ports) {
			for (String field : port.keySet()) {
				if (!Ports.FIELDS.contains(field)) {
					ret.add(Map.of("key", "ports", "message", "'" + field + "' is not one of " + String.join(", ", Ports.FIELDS)));
					return ret;
				}
			}
			if (Ports.format(List.of(port)).isEmpty()) {
				ret.add(Map.of("key", "ports", "message", "a port needs at least a name and a port number"));
				return ret;
			}
		}
		String text = Ports.format(ports);
		if (!text.isEmpty()) {
			ParleyServer server = e.newServer();
			String key = server.propertyName(ParleyServer.PROPERTY_LISTENERS);
			for (SettingProblem p : server.validateSettings(Map.of(key, text))) {
				ret.add(Map.of("key", "ports", "message", p.getMessage()));
			}
		}
		return ret;
	}

	private Map<String, String> groupValues(String groupId) {
		Group g = groupId.isEmpty() ? null : store().getGroup(groupId);
		return g == null ? Map.of() : g.getValues();
	}

	/** the values that differ from what the server would have anyway: the group's value, else the server's default */
	private Map<String, String> kept(ServerEntry e, Map<String, String> values, Map<String, String> shared) {
		ParleyServer server = e.newServer();
		Map<String, String> bare = ServerDescription.bareKeys(server);
		Map<String, String> baseline = new LinkedHashMap<>();
		for (Map<String, Object> d : ServerDescription.settings(server)) {
			String key = (String) d.get("key");
			String fromGroup = shared.get(bare.get(key));
			baseline.put(key, fromGroup != null && !fromGroup.trim().isEmpty() ? fromGroup.trim() : (String) d.get("default"));
		}
		Map<String, String> ret = new LinkedHashMap<>();
		values.forEach((k, v) -> {
			if (!v.trim().isEmpty() && !v.trim().equals(baseline.get(k))) {
				ret.put(k, v.trim());
			}
		});
		return ret;
	}

	private ServerList list() {
		Object attribute = getServletContext().getAttribute(ServerList.ATTRIBUTE);
		return attribute instanceof ServerList ? (ServerList) attribute : () -> List.of();
	}

	private SetupStore store() {
		Object attribute = getServletContext().getAttribute(SetupStore.ATTRIBUTE);
		if (attribute instanceof SetupStore) {
			return (SetupStore) attribute;
		}
		throw new IllegalStateException("The application has nowhere to keep what is installed");
	}

	private static String[] path(HttpServletRequest req) {
		String path = req.getPathInfo() == null ? "" : req.getPathInfo();
		return path.replaceAll("^/+|/+$", "").isEmpty() ? new String[0] : path.replaceAll("^/+|/+$", "").split("/");
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> body(HttpServletRequest req) throws IOException {
		return JSON.readValue(req.getInputStream(), Map.class);
	}

	private static String text(Object o) {
		return o == null ? "" : o.toString();
	}

	private static Map<String, String> values(Map<String, Object> body) {
		Map<String, String> ret = new LinkedHashMap<>();
		Object settings = body.get("settings");
		if (settings instanceof Map) {
			((Map<?, ?>) settings).forEach((k, v) -> ret.put(k.toString(), text(v)));
		}
		return ret;
	}

	private static void send(HttpServletResponse res, int status, Object body) throws IOException {
		res.setStatus(status);
		res.setContentType("application/json");
		res.setCharacterEncoding("UTF-8");
		res.setHeader("Cache-Control", "no-store");
		JSON.writeValue(res.getOutputStream(), body);
	}
}
