package us.bringardner.parley.server.admin.web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import us.bringardner.parley.core.setting.SettingProblem;
import us.bringardner.parley.net.server.ParleyServer;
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
 * <li>{@code POST servers/<id>/check}, body {@code {"settings":{name:value}}}: {@code {"problems":[{"key","message"}]}}</li>
 * <li>{@code GET setups}: what is installed, {@code {"setups":[{"id","kind","name"}]}}</li>
 * <li>{@code POST setups}, body {@code {"kind","name","settings"}}: installs; 201 with {@code {"id"}}, or 422 with
 * {@code {"problems"}}</li>
 * <li>{@code GET setups/<uuid>}: {@code {"id","kind","name","values":{...},"server":{...as servers/<id>}}}</li>
 * <li>{@code PUT setups/<uuid>}, body {@code {"name","settings"}}: changes the name and the settings; 200, or 422</li>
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
				m.put("id", s.getId());
				m.put("kind", s.getKind());
				m.put("name", s.getName());
				setups.add(m);
			}
			send(res, 200, Map.of("setups", setups, "location", store().getLocation()));
		} else if (p.length == 2 && p[0].equals("setups")) {
			Setup s = store().get(p[1]);
			if (s == null) {
				res.sendError(404);
				return;
			}
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", s.getId());
			m.put("kind", s.getKind());
			m.put("name", s.getName());
			m.put("values", s.getValues());
			ServerEntry e = list().find(s.getKind());
			// a kind that is no longer on the class path can still be listed, but not described
			m.put("server", e == null ? null : describe(e));
			send(res, 200, m);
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
			send(res, 200, Map.of("problems", problems(e, null, values(body))));
		} else if (p.length == 1 && p[0].equals("setups")) {
			Map<String, Object> body = body(req);
			ServerEntry e = list().find(text(body.get("kind")));
			if (e == null) {
				res.sendError(404, "That kind of server is not installed here");
				return;
			}
			String name = text(body.get("name"));
			Map<String, String> values = values(body);
			List<Map<String, String>> problems = problems(e, name, values);
			if (!problems.isEmpty()) {
				send(res, 422, Map.of("problems", problems));
				return;
			}
			Setup s = store().create(e.getId(), name.trim(), kept(e, values));
			send(res, 201, Map.of("id", s.getId()));
		} else {
			res.sendError(404);
		}
	}

	@Override
	protected void doPut(HttpServletRequest req, HttpServletResponse res) throws IOException {
		String[] p = path(req);
		if (p.length != 2 || !p[0].equals("setups")) {
			res.sendError(404);
			return;
		}
		Setup current = store().get(p[1]);
		ServerEntry e = current == null ? null : list().find(current.getKind());
		if (e == null) {
			res.sendError(404);
			return;
		}
		Map<String, Object> body = body(req);
		String name = text(body.get("name"));
		Map<String, String> values = values(body);
		List<Map<String, String>> problems = problems(e, name, values);
		if (!problems.isEmpty()) {
			send(res, 422, Map.of("problems", problems));
			return;
		}
		store().update(current.getId(), name.trim(), kept(e, values));
		send(res, 200, Map.of("id", current.getId()));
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
		List<Map<String, String>> ret = new ArrayList<>();
		if (name != null && name.trim().isEmpty()) {
			ret.add(Map.of("key", "name", "message", "needs a name"));
		}
		ParleyServer server = e.newServer();
		java.util.Set<String> known = new java.util.HashSet<>();
		for (Map<String, Object> d : ServerDescription.settings(server)) {
			known.add((String) d.get("key"));
		}
		for (String key : values.keySet()) {
			if (!known.contains(key)) {
				ret.add(Map.of("key", key, "message", "is not a setting of " + e.getLabel()));
			}
		}
		for (SettingProblem p : server.validateSettings(values)) {
			ret.add(Map.of("key", p.getKey(), "message", p.getMessage()));
		}
		return ret;
	}

	/** the values that differ from the server's own defaults: a setting left at its default keeps following it */
	private Map<String, String> kept(ServerEntry e, Map<String, String> values) {
		Map<String, String> defaults = new LinkedHashMap<>();
		for (Map<String, Object> d : ServerDescription.settings(e.newServer())) {
			defaults.put((String) d.get("key"), (String) d.get("default"));
		}
		Map<String, String> ret = new LinkedHashMap<>();
		values.forEach((k, v) -> {
			if (!v.trim().isEmpty() && !v.trim().equals(defaults.get(k))) {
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
