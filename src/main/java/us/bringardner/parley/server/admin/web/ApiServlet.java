package us.bringardner.parley.server.admin.web;

import java.io.IOException;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import us.bringardner.parley.net.server.ServerManagerMBean;
import us.bringardner.parley.net.server.ServerManagerMBean.ProblemInfo;
import us.bringardner.parley.net.server.ServerManagerMBean.ServerTypeInfo;
import us.bringardner.parley.net.server.ServerManagerMBean.SetupInfo;
import us.bringardner.parley.net.server.ServerManagerMBean.UserInfo;
import us.bringardner.parley.server.admin.AdminSettings;
import us.bringardner.parley.server.admin.Group;
import us.bringardner.parley.server.admin.ManagerAccess;
import us.bringardner.parley.server.admin.ManagerException;
import us.bringardner.parley.server.admin.ServerModel;
import us.bringardner.parley.server.admin.Setup;
import us.bringardner.parley.server.admin.ManagerLauncher;
import us.bringardner.parley.server.admin.SetupStore;

/**
 * The JSON the page uses, under {@code /api/}. The admin knows nothing about a server except what the process that runs
 * the servers says (see {@link ManagerAccess}): the types of server, their settings, and whether a set of values can be
 * used all come from it, and the admin keeps the settings of what is installed and sends them there.
 * <ul>
 * <li>{@code GET manager}: {@code {"signedIn":true,"dataStoreChosen","dataStore","suggestedDataStore","usersChangeable"}}
 * or {@code {"signedIn":false,"status","message","firstAdministrator"}}, the last true when the process has no
 * administrator yet</li>
 * <li>{@code POST manager/signin}, body {@code {"user","password"}}: 200, or 401 or 503 with {@code {"message"}}
 * ({@code POST manager/signout} forgets it)</li>
 * <li>{@code POST manager/first-administrator}, body {@code {"user","password"}}: makes the process's first
 * administrator and signs them in; 200, or 401 (it has one already) or 503</li>
 * <li>{@code POST manager/data-store}, body {@code {"url","secret"}}: where the admin keeps what is installed, once, for
 * someone signed in; 200, 409 when it is chosen already, or 422 with {@code {"problems"}}. Everything that reads or
 * keeps what is installed answers 409 {@code {"message","dataStore":false}} until it is chosen.</li>
 * <li>{@code GET users}, {@code POST users} (body {@code {"name","password","administrator"}}), {@code PUT users/<name>}
 * (body {@code {"password"}}) and {@code DELETE users/<name>}: the users of the process's own registry, for the page's
 * Users section; 422 with {@code {"message"}} when the process refuses, 409 when its registry can't be changed</li>
 * <li>{@code GET servers}: {@code {"servers":[{"id","label","description"}]}}</li>
 * <li>{@code GET servers/<id>}: the server and its settings, {@code {"id","label","description","settings":[...]}}</li>
 * <li>{@code POST servers/<id>/check}, body {@code {"group","settings":{name:value}}}: {@code {"problems":[{"key","message"}]}}</li>
 * <li>{@code GET setups}: what is installed, {@code {"setups":[{"id","kind","name","group","groupName","state","on",
 * "restartNeeded"}]}}, the last three only while the process can be reached</li>
 * <li>{@code POST setups}, body {@code {"kind","name","group","settings"}}: installs; 201 with {@code {"id"}}, or 422
 * with {@code {"problems"}}</li>
 * <li>{@code GET setups/<uuid>}: {@code {"id","kind","name","group":{"id","name"}|null,"values":{...},
 * "inherited":{full name: the group's value},"server":{...as servers/<id>},"state":{...}|null}}</li>
 * <li>{@code PUT setups/<uuid>}, body {@code {"name","group","settings"}}: changes them; 200, or 422</li>
 * <li>{@code POST setups/<uuid>/<start|stop|restart|on|off>}: 200 with the new {@code state}, or 409 with
 * {@code {"message"}}</li>
 * <li>{@code GET groups}: {@code {"groups":[{"id","name","members"}]}}</li>
 * <li>{@code POST groups}, body {@code {"name","settings"}}: 201 with {@code {"id"}}, or 422</li>
 * <li>{@code GET groups/<uuid>}: {@code {"id","name","values":{bare key:value},"members":[{"id","name","kind"}],
 * "settings":[...]}}, the settings being the ones the members' servers have, each once, with the members it applies
 * to</li>
 * <li>{@code DELETE setups/<uuid>}: 204, 404, or 409 while its server is running</li>
 * <li>{@code DELETE groups/<uuid>}: 204, 404, or 409 with {@code {"message","members":[names]}} while servers are
 * still in the group</li>
 * <li>{@code PUT groups/<uuid>}, body {@code {"name","settings"}}: the shared settings are checked by each member's
 * server and sent to it; 200, or 422. Without {@code settings} it only renames.</li>
 * </ul>
 * What needs the process answers 401 (sign in) or 503 (can't be reached) with {@code {"message"}} while it can't be used.
 */
public class ApiServlet extends HttpServlet {

	private static final long serialVersionUID = 1L;
	private static final ObjectMapper JSON = new ObjectMapper();

	@Override
	protected void service(HttpServletRequest req, HttpServletResponse res) throws ServletException, IOException {
		try {
			super.service(req, res);
		} catch (ManagerException e) {
			send(res, e.getStatus(), Map.of("message", e.getMessage()));
		} catch (NoDataStore e) {
			send(res, 409, Map.of("message", e.getMessage(), "dataStore", false));
		} catch (UndeclaredThrowableException e) {
			lost(req, res, e);
		} catch (RuntimeException e) {
			if (isConnection(e)) {
				lost(req, res, e);
			} else {
				throw e;
			}
		}
	}

	/** the process went away after the person signed in: the sign in is no use any more */
	private void lost(HttpServletRequest req, HttpServletResponse res, Throwable e) throws IOException {
		access().signOut(req.getSession(true));
		send(res, 503, Map.of("message", "The process that runs the servers can't be reached: " + e.getCause()));
	}

	private static boolean isConnection(Throwable e) {
		for (Throwable t = e; t != null; t = t.getCause()) {
			if (t instanceof IOException) {
				return true;
			}
		}
		return false;
	}

	@Override
	protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		String[] p = path(req);
		if (p.length == 1 && p[0].equals("manager")) {
			try {
				ServerManagerMBean m = access().manager(req.getSession(true));
				Map<String, Object> out = new LinkedHashMap<>();
				out.put("signedIn", true);
				AdminSettings settings = settings();
				boolean chosen = getServletContext().getAttribute(SetupStore.ATTRIBUTE) instanceof SetupStore
						|| (settings != null && settings.isConfigured());
				out.put("dataStoreChosen", chosen);
				if (settings != null) {
					out.put("dataStore", settings.isConfigured() ? settings.getDataStoreForDisplay() : "");
					out.put("suggestedDataStore", settings.getSuggestedDataStore());
					out.put("settingsFile", settings.getLocation());
				}
				out.put("usersChangeable", m.isUsersChangeable());
				out.put("registryChosen", m.isRegistryChosen());
				out.put("registryType", m.getRegistryType());
				out.put("signedInAs", m.signedInAs());
				out.put("startedBy", m.getStartedBy());
				out.put("managerFolder", m.getFolder());
				out.put("primaryDomain", m.primaryDomain());
				out.put("primaryDomainAdministrator", m.isPrimaryDomainAdministrator());
				send(res, 200, out);
			} catch (ManagerException e) {
				Map<String, Object> out = new LinkedHashMap<>();
				out.put("signedIn", false);
				out.put("status", e.getStatus());
				out.put("message", e.getMessage());
				ManagerLauncher launcher = launcher();
				boolean reachable = launcher == null || launcher.isReachable();
				if (!reachable && launcher.canStart() && autoStart.compareAndSet(false, true)) {
					// nothing answers and nothing else is meant to start it: start it, once; the Start button tries again
					try {
						launcher.start();
						reachable = true;
					} catch (ManagerException started) {
						out.put("startProblem", started.getMessage());
					}
				}
				out.put("reachable", reachable);
				out.put("canStart", launcher != null && launcher.canStart());
				if (!reachable) {
					out.put("message", "The process that runs the servers is not running.");
				}
				// only a process that can be reached can have no administrator yet
				out.put("firstAdministrator", reachable && e.getStatus() == 401 && access().needsFirstAdministrator());
				send(res, 200, out);
			}
		} else if (p.length == 1 && p[0].equals("registries")) {
			List<Map<String, Object>> types = new ArrayList<>();
			for (ServerManagerMBean.ServerTypeInfo t : manager(req).registryTypes()) {
				types.add(Map.of("id", t.getId(), "label", t.getLabel()));
			}
			send(res, 200, Map.of("types", types));
		} else if (p.length == 2 && p[0].equals("registries")) {
			try {
				List<Map<String, Object>> settings = new ArrayList<>();
				for (ServerManagerMBean.SettingInfo i : manager(req).describeRegistry(p[1])) {
					Map<String, Object> m = new LinkedHashMap<>();
					m.put("key", i.getKey());
					m.put("label", i.getLabel());
					m.put("description", i.getDescription());
					m.put("type", i.getType().toLowerCase());
					m.put("default", i.getDefaultValue() == null ? "" : i.getDefaultValue());
					m.put("required", i.isRequired());
					m.put("advanced", i.isAdvanced());
					if (i.getAllowed() != null && !i.getAllowed().isEmpty()) {
						m.put("allowed", i.getAllowed());
					}
					settings.add(m);
				}
				send(res, 200, Map.of("settings", settings));
			} catch (IllegalArgumentException e) {
				send(res, 404, Map.of("message", e.getMessage()));
			}
		} else if (p.length == 1 && p[0].equals("users")) {
			try {
				List<Map<String, Object>> users = new ArrayList<>();
				for (UserInfo u : manager(req).users()) {
					Map<String, Object> m = new LinkedHashMap<>();
					m.put("name", u.getName());
					m.put("administrator", u.isAdministrator());
					m.put("enabled", u.isEnabled());
					users.add(m);
				}
				send(res, 200, Map.of("users", users));
			} catch (IllegalStateException e) {
				send(res, 409, Map.of("message", e.getMessage()));
			}
		} else if (p.length == 1 && p[0].equals("servers")) {
			servers(res, manager(req));
		} else if (p.length == 2 && p[0].equals("servers")) {
			ServerModel e = ServerModel.of(manager(req), p[1]);
			if (e == null) {
				res.sendError(404);
			} else {
				send(res, 200, describe(e));
			}
		} else if (p.length == 1 && p[0].equals("setups")) {
			// what is installed is known without the process; its state only while it can be reached
			Map<String, SetupInfo> states = states(req);
			List<Map<String, Object>> setups = new ArrayList<>();
			for (Setup s : store().list()) {
				Map<String, Object> m = new LinkedHashMap<>();
				Group g = store().getGroup(s.getGroup());
				m.put("id", s.getId());
				m.put("kind", s.getKind());
				m.put("name", s.getName());
				m.put("group", g == null ? "" : g.getId());
				m.put("groupName", g == null ? "" : g.getName());
				SetupInfo info = states.get(s.getId());
				if (info != null) {
					m.put("state", info.getState());
					m.put("on", info.isOn());
					m.put("restartNeeded", info.isRestartNeeded());
				}
				setups.add(m);
			}
			send(res, 200, Map.of("setups", setups, "location", store().getLocation()));
		} else if (p.length == 2 && p[0].equals("setups")) {
			setup(req, res, p[1]);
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
			group(req, res, p[1]);
		} else {
			res.sendError(404);
		}
	}

	@Override
	protected void doPost(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		String[] p = path(req);
		if (p.length == 2 && p[0].equals("manager") && p[1].equals("signin")) {
			Map<String, Object> body = body(req);
			access().signIn(req.getSession(true), text(body.get("user")), text(body.get("password")));
			send(res, 200, Map.of("signedIn", true));
		} else if (p.length == 2 && p[0].equals("manager") && p[1].equals("first-administrator")) {
			Map<String, Object> body = body(req);
			access().firstAdministrator(req.getSession(true), text(body.get("user")), text(body.get("password")));
			send(res, 200, Map.of("signedIn", true));
		} else if (p.length == 2 && p[0].equals("manager") && p[1].equals("start")) {
			ManagerLauncher launcher = launcher();
			if (launcher == null) {
				send(res, 409, Map.of("message", "This application can't start the process that runs the servers"));
				return;
			}
			send(res, 200, Map.of("started", launcher.start()));
		} else if (p.length == 2 && p[0].equals("manager") && p[1].equals("data-store")) {
			ServerManagerMBean m = manager(req); // only someone signed in says where it is kept
			if (!m.isPrimaryDomainAdministrator()) {
				send(res, 403, Map.of("message", "Only an administrator of the primary domain may choose or change the data store"));
				return;
			}
			dataStore(req, res, body(req), m);
		} else if (p.length == 3 && p[0].equals("registries")) {
			registry(req, res, p[1], p[2]);
		} else if (p.length == 1 && p[0].equals("users")) {
			Map<String, Object> body = body(req);
			ServerManagerMBean m = manager(req);
			try {
				m.addUser(text(body.get("name")), text(body.get("password")), Boolean.TRUE.equals(body.get("administrator")));
				send(res, 201, Map.of("name", text(body.get("name"))));
			} catch (IllegalArgumentException e) {
				send(res, 422, Map.of("message", e.getMessage()));
			} catch (IllegalStateException e) {
				send(res, 409, Map.of("message", e.getMessage()));
			}
		} else if (p.length == 2 && p[0].equals("manager") && p[1].equals("signout")) {
			access().signOut(req.getSession(true));
			send(res, 200, Map.of("signedIn", false));
		} else if (p.length == 3 && p[0].equals("servers") && p[2].equals("check")) {
			ServerModel e = ServerModel.of(manager(req), p[1]);
			if (e == null) {
				res.sendError(404);
				return;
			}
			Map<String, Object> body = body(req);
			send(res, 200, Map.of("problems", problems(e, null, values(body), groupValues(text(body.get("group"))))));
		} else if (p.length == 3 && p[0].equals("setups")) {
			action(req, res, p[1], p[2]);
		} else if (p.length == 1 && p[0].equals("setups")) {
			ServerManagerMBean m = manager(req);
			Map<String, Object> body = body(req);
			ServerModel e = ServerModel.of(m, text(body.get("kind")));
			if (e == null) {
				res.sendError(404, "That type of server is not available in the process that runs the servers");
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
			try {
				List<Map<String, String>> refused = push(m, e, s, groupValues(groupId));
				if (!refused.isEmpty()) {
					store().delete(s.getId());
					send(res, 422, Map.of("problems", refused));
					return;
				}
			} catch (RuntimeException ex) {
				// not in the process, so not installed here either
				store().delete(s.getId());
				throw ex;
			}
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
	protected void doDelete(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		String[] p = path(req);
		if (p.length == 2 && p[0].equals("users")) {
			ServerManagerMBean m = manager(req);
			try {
				m.removeUser(p[1]);
			} catch (IllegalArgumentException e) {
				send(res, 422, Map.of("message", e.getMessage()));
				return;
			} catch (IllegalStateException e) {
				send(res, 409, Map.of("message", e.getMessage()));
				return;
			}
		} else if (p.length == 2 && p[0].equals("setups")) {
			if (store().get(p[1]) == null) {
				res.sendError(404);
				return;
			}
			// the process lets it go first: a set-up that is running can't be deleted
			ServerManagerMBean m = manager(req);
			if (known(m, p[1])) {
				try {
					m.delete(p[1]);
				} catch (IllegalStateException e) {
					send(res, 409, Map.of("message", e.getMessage()));
					return;
				}
			}
			store().delete(p[1]);
		} else if (p.length == 2 && p[0].equals("groups")) {
			try {
				if (!store().deleteGroup(p[1])) {
					res.sendError(404);
					return;
				}
			} catch (IllegalStateException e) {
				List<String> members = new ArrayList<>();
				for (Setup s : store().list()) {
					if (s.getGroup().equals(p[1])) {
						members.add(s.getName());
					}
				}
				send(res, 409, Map.of("message", e.getMessage(), "members", members));
				return;
			}
		} else {
			res.sendError(404);
			return;
		}
		res.setStatus(204);
	}

	@Override
	protected void doPut(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		String[] p = path(req);
		if (p.length == 2 && p[0].equals("users")) {
			Map<String, Object> body = body(req);
			ServerManagerMBean m = manager(req);
			try {
				m.changePassword(p[1], text(body.get("password")));
				send(res, 200, Map.of("name", p[1]));
			} catch (IllegalArgumentException e) {
				send(res, 422, Map.of("message", e.getMessage()));
			} catch (IllegalStateException e) {
				send(res, 409, Map.of("message", e.getMessage()));
			}
			return;
		}
		if (p.length == 2 && p[0].equals("setups")) {
			Setup current = store().get(p[1]);
			if (current == null) {
				res.sendError(404);
				return;
			}
			ServerManagerMBean m = manager(req);
			ServerModel e = ServerModel.of(m, current.getKind());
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
			Setup changed = new Setup(current.getId(), current.getKind(), name.trim(), groupId,
					kept(e, values, groupValues(groupId)));
			// the process first: what it refuses is not saved
			List<Map<String, String>> refused = push(m, e, changed, groupValues(groupId));
			if (!refused.isEmpty()) {
				send(res, 422, Map.of("problems", refused));
				return;
			}
			store().update(changed.getId(), changed.getName(), groupId, changed.getValues());
			send(res, 200, Map.of("id", current.getId()));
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
			boolean settingsGiven = body.containsKey("settings");
			if (settingsGiven) {
				values(body).forEach((k, v) -> {
					if (!v.trim().isEmpty()) {
						shared.put(k, v.trim());
					}
				});
			} else {
				shared.putAll(current.getValues());
			}
			if (settingsGiven) {
				ServerManagerMBean m = manager(req);
				List<Map<String, String>> problems = groupProblems(m, current, name, shared);
				if (!problems.isEmpty()) {
					send(res, 422, Map.of("problems", problems));
					return;
				}
				// each member gets what it now has, before the group is saved
				for (Setup s : store().list()) {
					if (!s.getGroup().equals(current.getId())) {
						continue;
					}
					ServerModel e = ServerModel.of(m, s.getKind());
					if (e != null) {
						List<Map<String, String>> refused = push(m, e, s, shared);
						if (!refused.isEmpty()) {
							send(res, 422, Map.of("problems", refused));
							return;
						}
					}
				}
			} else if (name.trim().isEmpty()) {
				send(res, 422, Map.of("problems", List.of(Map.of("key", "name", "message", "needs a name"))));
				return;
			}
			store().updateGroup(current.getId(), name.trim(), shared);
			send(res, 200, Map.of("id", current.getId()));
		} else {
			res.sendError(404);
		}
	}

	// ---------------------------------------------------------------- the process

	/** @return whether the process has a set-up with that id */
	private static boolean known(ServerManagerMBean m, String id) {
		for (SetupInfo i : m.setups()) {
			if (i.getId().equals(id)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Send a set-up to the process, as it is now: the group's settings with its own on top. The process makes it, or
	 * changes it if it has it.
	 *
	 * @return what the process refuses, empty if it kept it
	 */
	private List<Map<String, String>> push(ServerManagerMBean m, ServerModel model, Setup s, Map<String, String> shared) {
		Map<String, String> merged = model.withDataStore(model.layered(shared, s.getValues()), m.dataFolder(s.getId()));
		List<ProblemInfo> refused = known(m, s.getId()) ? m.change(s.getId(), s.getName(), merged)
				: m.create(s.getId(), s.getKind(), s.getName(), merged);
		List<Map<String, String>> ret = new ArrayList<>();
		for (ProblemInfo p : refused) {
			ret.add(Map.of("key", p.getKey(), "message", p.getMessage()));
		}
		return ret;
	}

	/** the state of what the process has, by id; nothing when the person is not signed in or it can't be reached */
	private Map<String, SetupInfo> states(HttpServletRequest req) {
		Map<String, SetupInfo> ret = new LinkedHashMap<>();
		try {
			for (SetupInfo i : access().manager(req.getSession(true)).setups()) {
				ret.put(i.getId(), i);
			}
		} catch (ManagerException e) {
			// shown without
		} catch (RuntimeException e) {
			if (!isConnection(e)) {
				throw e;
			}
			access().signOut(req.getSession(true));
		}
		return ret;
	}

	private static Map<String, Object> state(SetupInfo i) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("state", i.getState());
		m.put("on", i.isOn());
		m.put("error", i.getError());
		m.put("started", i.getStarted());
		m.put("connections", i.getConnections());
		m.put("restartNeeded", i.isRestartNeeded());
		List<Map<String, Object>> listeners = new ArrayList<>();
		i.getListeners().forEach(l -> {
			Map<String, Object> lm = new LinkedHashMap<>();
			lm.put("name", l.getName());
			lm.put("address", l.getAddress());
			lm.put("port", l.getPort());
			lm.put("secure", l.isSecure());
			lm.put("open", l.isOpen());
			lm.put("maxConnections", l.getMaxConnections());
			lm.put("connections", l.getConnections());
			listeners.add(lm);
		});
		m.put("listeners", listeners);
		return m;
	}

	/** start, stop, restart, on or off for one installed server */
	private void action(HttpServletRequest req, HttpServletResponse res, String id, String what)
			throws IOException, ManagerException {
		Setup s = store().get(id);
		if (s == null || !List.of("start", "stop", "restart", "on", "off").contains(what)) {
			res.sendError(404);
			return;
		}
		ServerManagerMBean m = manager(req);
		ServerModel e = ServerModel.of(m, s.getKind());
		if (e == null) {
			send(res, 409, Map.of("message", "The process that runs the servers has no " + s.getKind()));
			return;
		}
		if (!known(m, id) || what.equals("start") || what.equals("restart")) {
			// installed before the process had it, or about to start: it is sent now, as it is now (the data store
			// the process gives it included), so a server saved before that is still started with one
			List<Map<String, String>> refused = push(m, e, s, groupValues(s.getGroup()));
			if (!refused.isEmpty()) {
				send(res, 422, Map.of("problems", refused));
				return;
			}
		}
		try {
			switch (what) {
			case "start":
				m.start(id);
				break;
			case "stop":
				m.stop(id);
				break;
			case "restart":
				m.restart(id);
				break;
			case "on":
				m.turnOn(id);
				break;
			default:
				m.turnOff(id);
				break;
			}
		} catch (IllegalStateException ex) {
			send(res, 409, Map.of("message", ex.getMessage(), "state", state(m.setup(id))));
			return;
		}
		send(res, 200, Map.of("state", state(m.setup(id))));
	}

	// ---------------------------------------------------------------- the pages' data

	private void setup(HttpServletRequest req, HttpServletResponse res, String id) throws IOException {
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
		Map<String, SetupInfo> states = states(req);
		m.put("state", states.containsKey(id) ? state(states.get(id)) : null);
		// without the process the settings can't be described, but the page can still say so
		ServerModel e = null;
		String unavailable = null;
		try {
			e = ServerModel.of(manager(req), s.getKind());
			if (e == null) {
				unavailable = "The process that runs the servers has no " + s.getKind();
			}
		} catch (ManagerException ex) {
			unavailable = ex.getMessage();
			m.put("needsLogin", ex.getStatus() == 401);
		}
		m.put("server", e == null ? null : describe(e));
		m.put("unavailable", unavailable);
		Map<String, String> inherited = new LinkedHashMap<>();
		if (e != null && g != null) {
			e.layered(g.getValues(), Map.of()).forEach(inherited::put);
		}
		m.put("inherited", inherited);
		send(res, 200, m);
	}

	private void group(HttpServletRequest req, HttpServletResponse res, String id) throws IOException, ManagerException {
		Group g = store().getGroup(id);
		if (g == null) {
			res.sendError(404);
			return;
		}
		List<Map<String, Object>> members = new ArrayList<>();
		// the settings the members' servers have, each once, with the members it applies to
		Map<String, Map<String, Object>> shared = new LinkedHashMap<>();
		ServerManagerMBean manager = null;
		for (Setup s : store().list()) {
			if (!s.getGroup().equals(id)) {
				continue;
			}
			members.add(new LinkedHashMap<>(Map.of("id", s.getId(), "name", s.getName(), "kind", s.getKind())));
			if (manager == null) {
				manager = manager(req);
			}
			ServerModel e = ServerModel.of(manager, s.getKind());
			if (e == null) {
				continue;
			}
			for (Map<String, Object> d : e.settings()) {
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

	private void servers(HttpServletResponse res, ServerManagerMBean m) throws IOException {
		List<Map<String, String>> servers = new ArrayList<>();
		for (ServerTypeInfo t : m.serverTypes()) {
			Map<String, String> map = new LinkedHashMap<>();
			map.put("id", t.getId());
			map.put("label", t.getLabel());
			map.put("description", t.getDescription());
			servers.add(map);
		}
		send(res, 200, Map.of("servers", servers));
	}

	private Map<String, Object> describe(ServerModel e) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", e.getId());
		m.put("label", e.getLabel());
		m.put("description", e.getDescription());
		m.put("settings", e.settings());
		return m;
	}

	/** what is wrong with a name and a set of values, by setting; the server says what is wrong with its own settings */
	private List<Map<String, String>> problems(ServerModel e, String name, Map<String, String> values,
			Map<String, String> shared) {
		List<Map<String, String>> ret = new ArrayList<>();
		if (name != null && name.trim().isEmpty()) {
			ret.add(Map.of("key", "name", "message", "needs a name"));
		}
		java.util.Set<String> known = e.bareKeys().keySet();
		for (String key : values.keySet()) {
			if (!known.contains(key)) {
				ret.add(Map.of("key", key, "message", "is not a setting of " + e.getLabel()));
			}
		}
		// what the server will have: the group's shared settings with its own on top
		for (ProblemInfo p : e.validate(e.layered(shared, values))) {
			boolean fromGroup = !values.containsKey(p.getKey());
			ret.add(Map.of("key", p.getKey(), "message", p.getMessage() + (fromGroup ? " (it comes from the group)" : "")));
		}
		return ret;
	}

	private List<Map<String, String>> setupProblems(ServerModel e, String name, String groupId, Map<String, String> values) {
		if (!groupId.isEmpty() && store().getGroup(groupId) == null) {
			return List.of(Map.of("key", "group", "message", "is not a group"));
		}
		return problems(e, name, values, groupValues(groupId));
	}

	/** what is wrong with a group's name and shared settings: each member's server checks what it would get */
	private List<Map<String, String>> groupProblems(ServerManagerMBean m, Group group, String name, Map<String, String> shared) {
		List<Map<String, String>> ret = new ArrayList<>();
		if (name.trim().isEmpty()) {
			ret.add(Map.of("key", "name", "message", "needs a name"));
		}
		java.util.Set<String> offered = new java.util.HashSet<>();
		List<String> reported = new ArrayList<>();
		for (Setup s : store().list()) {
			if (!s.getGroup().equals(group.getId())) {
				continue;
			}
			ServerModel e = ServerModel.of(m, s.getKind());
			if (e == null) {
				continue;
			}
			Map<String, String> bare = e.bareKeys();
			offered.addAll(bare.values());
			Map<String, String> effective = e.layered(shared, s.getValues());
			for (ProblemInfo p : e.validate(effective)) {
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

	private Map<String, String> groupValues(String groupId) {
		Group g = groupId.isEmpty() ? null : store().getGroup(groupId);
		return g == null ? Map.of() : g.getValues();
	}

	/** the values that differ from what the server would have anyway: the group's value, else the server's default */
	private Map<String, String> kept(ServerModel e, Map<String, String> values, Map<String, String> shared) {
		Map<String, String> bare = e.bareKeys();
		Map<String, String> baseline = new LinkedHashMap<>();
		for (Map<String, Object> d : e.settings()) {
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

	/** exists, create and use, for a registry type */
	private void registry(HttpServletRequest req, HttpServletResponse res, String type, String what) throws IOException, ManagerException {
		Map<String, Object> body = body(req);
		ServerManagerMBean m = manager(req);
		Map<String, String> settings = values(body);
		try {
			switch (what) {
			case "exists":
				send(res, 200, Map.of("exists", m.registryExists(type, settings)));
				break;
			case "create":
				m.createRegistry(type, settings, text(body.get("admin")), text(body.get("password")));
				send(res, 201, Map.of("created", true));
				break;
			case "use":
				m.useRegistry(type, settings, text(body.get("admin")), text(body.get("password")));
				// the person signed in to the old registry: sign in again, with an administrator of the new one
				access().signOut(req.getSession(true));
				send(res, 200, Map.of("signedOut", true));
				break;
			default:
				send(res, 404, Map.of("message", "There is no " + what));
			}
		} catch (SecurityException e) {
			send(res, 403, Map.of("message", e.getMessage()));
		} catch (IllegalArgumentException e) {
			send(res, 422, Map.of("message", e.getMessage()));
		} catch (IllegalStateException | java.io.UncheckedIOException e) {
			send(res, 409, Map.of("message", e.getMessage()));
		}
	}

	private ServerManagerMBean manager(HttpServletRequest req) throws ManagerException {
		return access().manager(req.getSession(true));
	}

	private ManagerAccess access() {
		Object attribute = getServletContext().getAttribute(ManagerAccess.ATTRIBUTE);
		if (attribute instanceof ManagerAccess) {
			return (ManagerAccess) attribute;
		}
		throw new IllegalStateException("The application has no way to reach the process that runs the servers");
	}

	/** What is installed can't be read or kept: the person has not said where the data store is */
	private static final class NoDataStore extends RuntimeException {
		private static final long serialVersionUID = 1L;

		NoDataStore(String message) {
			super(message);
		}
	}

	/** set once the application has tried to start the process that runs the servers on its own */
	private final java.util.concurrent.atomic.AtomicBoolean autoStart = new java.util.concurrent.atomic.AtomicBoolean();

	/** the way to start the process, only while the application reaches the process over JMX (it is not something else's to start otherwise) */
	private ManagerLauncher launcher() {
		Object attribute = getServletContext().getAttribute(ManagerLauncher.ATTRIBUTE);
		return attribute instanceof ManagerLauncher && access() instanceof us.bringardner.parley.server.admin.JmxManagerAccess
				? (ManagerLauncher) attribute : null;
	}

	private AdminSettings settings() {
		Object attribute = getServletContext().getAttribute(AdminSettings.ATTRIBUTE);
		return attribute instanceof AdminSettings ? (AdminSettings) attribute : null;
	}

	/** The data store, opened the first time it is used (so one that was not there at start can be chosen later) */
	private synchronized SetupStore store() {
		Object attribute = getServletContext().getAttribute(SetupStore.ATTRIBUTE);
		if (attribute instanceof SetupStore) {
			return (SetupStore) attribute;
		}
		AdminSettings settings = settings();
		if (settings == null || !settings.isConfigured()) {
			throw new NoDataStore("Say where to keep what is installed");
		}
		try {
			SetupStore opened = new SetupStore(settings.open());
			getServletContext().setAttribute(SetupStore.ATTRIBUTE, opened);
			return opened;
		} catch (IOException e) {
			throw new NoDataStore("The data store " + settings.getDataStoreForDisplay() + " can't be used: " + e.getMessage());
		}
	}

	/** Keep where the data store is, and open it; once it is chosen, this changes it, copying what is installed to the new one */
	private synchronized void dataStore(HttpServletRequest req, HttpServletResponse res, Map<String, Object> body, ServerManagerMBean m) throws IOException, ManagerException {
		AdminSettings settings = settings();
		if (settings == null) {
			throw new IllegalStateException("The application has nowhere to keep its settings");
		}
		try {
			Map<String, Object> out = new LinkedHashMap<>();
			if (settings.isConfigured()) {
				out.put("copied", settings.change(text(body.get("url")), text(body.get("secret"))));
				getServletContext().removeAttribute(SetupStore.ATTRIBUTE); // opened again, at the new place
			} else {
				settings.configure(text(body.get("url")), text(body.get("secret")));
			}
			store();
			out.put("dataStore", settings.getDataStoreForDisplay());
			// the process that runs the servers reads the settings again: it keeps what it runs, and the registry it holds, there
			String before = m.getRegistryType();
			boolean moved;
			try {
				moved = m.reloadStore();
			} catch (SecurityException | IllegalStateException e) {
				send(res, 422, Map.of("problems", List.of(Map.of("key", "url", "message",
						"The place is kept, but the process that runs the servers can't use it: " + e.getMessage()))));
				return;
			}
			out.put("processMoved", moved);
			if (moved && !before.equals(m.getRegistryType())) {
				// the data store holds a user registry: the person signs in again with one of its users
				access().signOut(req.getSession(true));
				out.put("signedOut", true);
			}
			send(res, 200, out);
		} catch (IllegalStateException e) {
			send(res, 409, Map.of("message", e.getMessage()));
		} catch (IllegalArgumentException | IOException e) {
			send(res, 422, Map.of("problems", List.of(Map.of("key", "url", "message", String.valueOf(e.getMessage())))));
		}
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
