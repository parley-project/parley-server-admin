package us.bringardner.parley.server.admin.web;

import us.bringardner.parley.files.viewer.web.ViewerSettings;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.IdentityHashMap;
import java.util.Collections;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import us.bringardner.parley.net.server.AdminRequest;
import us.bringardner.parley.net.server.ServerManagerMBean;
import us.bringardner.parley.net.server.ServerManagerMBean.ProblemInfo;
import us.bringardner.parley.net.server.ServerManagerMBean.ServerTypeInfo;
import us.bringardner.parley.net.server.ServerManagerMBean.SetupInfo;
import us.bringardner.parley.net.server.WebInterface;
import us.bringardner.parley.server.admin.DataStoreFiles;
import us.bringardner.parley.server.admin.DeploySettings;
import us.bringardner.parley.server.admin.ImportFolders;
import us.bringardner.parley.server.admin.Group;
import us.bringardner.parley.server.admin.ManagerAccess;
import us.bringardner.parley.server.admin.ManagerException;
import us.bringardner.parley.server.admin.ServerModel;
import us.bringardner.parley.server.admin.Setup;
import us.bringardner.parley.server.admin.ManagerLauncher;
import us.bringardner.parley.server.admin.SetupStore;
import us.bringardner.parley.server.admin.logs.LogControlMBean;

/**
 * The JSON the page uses, under {@code /api/}. The admin knows nothing about a server except what the process that runs
 * the servers says (see {@link ManagerAccess}): the types of server, their settings, and whether a set of values can be
 * used all come from it, and the admin keeps the settings of what is installed and sends them there.
 * <ul>
 * <li>{@code GET manager}: {@code {"signedIn":true,"signedInAs","startedBy","primaryDomain","dataStore","differences":[...]}},
 * the last being what differs between the values this application was deployed with and the ones the process that runs
 * the servers runs with; or {@code {"signedIn":false,"status","message","reachable","canStart"}}; or, while a deployed value
 * is missing, {@code {"signedIn":false,"notSetUp":true,"missing":[...],"message"}}. Every other call answers 409
 * {@code {"message","notSetUp":true}} while a deployed value is missing.</li>
 * <li>{@code POST manager/signin}, body {@code {"user","password"}}: 200, or 401, 403 (not an administrator of the primary
 * domain) or 503 with {@code {"message"}} ({@code POST manager/signout} forgets it)</li>
 * <li>{@code POST manager/start}: starts the process that runs the servers when nothing else is meant to</li>
 * <li>{@code POST manager/shutdown}: ends the process that runs the servers, and signs out; only when this page started it
 * (409 {@code {"message"}} when the system did, since the system's service would start it again)</li>
 * <li>{@code GET servers}: {@code {"servers":[{"id","label","description"}]}}</li>
 * <li>{@code GET servers/<id>}: the server and its settings, {@code {"id","label","description","settings":[...]}}</li>
 * <li>{@code POST servers/<id>/check}, body {@code {"group","settings":{name:value}}}: {@code {"problems":[{"key","message"}]}}</li>
 * <li>{@code GET setups}: what is installed, {@code {"setups":[{"id","kind","name","group","groupName","state","on",
 * "restartNeeded","connections","error","ports":[{"port","secure"}]}]}}, the five before ports only while the process can be reached; the ports are
 * the server's own and its extra ones, as its settings say</li>
 * <li>{@code POST setups}, body {@code {"kind","name","group","settings"}}: installs; 201 with {@code {"id"}}, or 422
 * with {@code {"problems"}}</li>
 * <li>{@code GET setups/<uuid>}: {@code {"id","kind","name","group":{"id","name"}|null,"values":{...},
 * "inherited":{full name: the group's value},"server":{...as servers/<id>},"state":{...}|null}}</li>
 * <li>{@code PUT setups/<uuid>}, body {@code {"name","group","settings"}}: changes them; 200, or 422</li>
 * <li>{@code POST setups/<uuid>/<start|stop|restart|on|off>}: 200 with the new {@code state}, or 409 with
 * {@code {"message"}}</li>
 * <li>{@code GET requests}: the admin requests of the running servers, {@code {"requests":[{"from","fromName","id",
 * "label","summary","details","consumers":[{"id","name"}]}],"hidden":[...the same]}}; the consumers are the running
 * servers that consume the label; one that was added also has {@code "added":{"to","at"}}</li>
 * <li>{@code POST requests/add}, body {@code {"from","id","consumer"}}: gives the request to a consumer (the only one,
 * when none is named); 200, or 409 with {@code {"message"}}</li>
 * <li>{@code POST requests/<hide|unhide>}, body {@code {"from","id"}}: 200</li>
 * <li>{@code GET groups}: {@code {"groups":[{"id","name","members","ports"}]}}, the ports being those of all the members</li>
 * <li>{@code POST groups}, body {@code {"name","settings"}}: 201 with {@code {"id"}}, or 422</li>
 * <li>{@code GET groups/<uuid>}: {@code {"id","name","values":{bare key:value},"members":[{"id","name","kind"}],
 * "settings":[...]}}, the settings being the ones the members' servers have, each once, with the members it applies
 * to</li>
 * <li>{@code DELETE setups/<uuid>}: 204, 404, or 409 while its server is running</li>
 * <li>{@code DELETE groups/<uuid>}: 204, 404, or 409 with {@code {"message","members":[names]}} while servers are
 * still in the group</li>
 * <li>{@code GET global}: {@code {"values":{bare key:value},"settings":[...],"servers"}}, the settings being the ones every
 * server has that a group can share</li>
 * <li>{@code PUT global}, body {@code {"settings"}}: every installed server checks what it would get and is sent it; 200, or 422</li>
 * <li>{@code PUT groups/<uuid>}, body {@code {"name","settings"}}: the shared settings are checked by each member's
 * server and sent to it; 200, or 422. Without {@code settings} it only renames.</li>
 * <li>{@code GET setups/<uuid>/web/<page.js|page.css>}: a file of the page the running server supplies for itself
 * ({@code WebInterface}), 404 when it is not running or has none</li>
 * <li>{@code POST setups/<uuid>/web}, body (sent as JSON) {@code {"method","path","body"}}: a request from that page,
 * answered as the server answers it, or 400 or 409 with {@code {"message"}}</li>
 * <li>{@code GET logs/status}, {@code GET logs}, {@code POST logs/level}: the servers' logs and levels, for an
 * administrator of the primary domain</li>
 * </ul>
 * Everything but {@code manager/...} needs a sign in, and answers 401 (sign in) or 503 (the process that checks sign ins can't be
 * reached) with {@code {"message"}} while it can't be used.
 */
public class ApiServlet extends HttpServlet {

	private static final long serialVersionUID = 1L;
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final System.Logger LOG = System.getLogger(ApiServlet.class.getName());

	/** Sent with every request that changes something: another site's form can't add a header */
	static final String HEADER_WEB = "X-Admin-Web";
	/** The session's token: given with every answer to a signed in person, sent back with every change */
	static final String HEADER_CSRF = "X-Admin-Csrf";

	@Override
	protected void service(HttpServletRequest req, HttpServletResponse res) throws ServletException, IOException {
		try {
			DeploySettings deployed = deploySettings();
			if (deployed != null && !deployed.isComplete() && !isManagerStatus(req)) {
				// nothing is done without the data store and the user registry: say which is missing
				send(res, 409, Map.of("message", deployed.missingMessage(), "notSetUp", true));
				return;
			}
			boolean change = !List.of("GET", "HEAD", "OPTIONS").contains(req.getMethod());
			if (change && !isFromThisPage(req)) {
				send(res, 403, Map.of("message", "Not from this application's page"));
				return;
			}
			if (!isSignInCall(req)) {
				// everything else, what is installed and the groups included, is for people who have signed in:
				// 401 when this session has not, 503 when the process that checks sign ins can't be reached
				manager(req);
			}
			// signing in and starting the process come before there is a token
			if (!isBeforeSignIn(req) && (!isSignInCall(req) || change && isSignedIn(req))) {
				String token = AdminFiles.csrfToken(req.getSession(true));
				if (change && !isToken(token, req.getHeader(HEADER_CSRF))) {
					send(res, 403, Map.of("message", "The page\u2019s token is wrong: load the page again"));
					return;
				}
				res.setHeader(HEADER_CSRF, token);
			}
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

	/**
	 * Did this application's own page send this? It adds a header, and a browser names the site of the page that sends a
	 * change. A site behind a proxy that changes the host names its origin in the setting parley.files.web.origins, as for
	 * the file browser.
	 */
	private boolean isFromThisPage(HttpServletRequest req) {
		if (!"1".equals(req.getHeader(HEADER_WEB))) {
			return false;
		}
		String origin = req.getHeader("Origin");
		if (origin == null || origin.equals("null")) {
			return true;
		}
		String host = req.getHeader("Host");
		if (host != null && (origin.equalsIgnoreCase("http://" + host) || origin.equalsIgnoreCase("https://" + host))) {
			return true;
		}
		String base = req.getScheme() + "://" + req.getServerName();
		int port = req.getServerPort();
		boolean standard = req.isSecure() ? port == 443 : port == 80;
		if (origin.equalsIgnoreCase(standard || port <= 0 ? base : base + ":" + port)) {
			return true;
		}
		for (String o : ViewerSettings.fromContext(getServletContext()).getOrigins().split(",")) {
			if (!o.trim().isEmpty() && o.trim().equalsIgnoreCase(origin)) {
				return true;
			}
		}
		return false;
	}

	private static boolean isToken(String token, String sent) {
		return sent != null && MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8), sent.getBytes(StandardCharsets.UTF_8));
	}

	private static boolean isBeforeSignIn(HttpServletRequest req) {
		String[] p = path(req);
		return p.length == 2 && p[0].equals("manager") && (p[1].equals("signin") || p[1].equals("start"));
	}

	private boolean isSignedIn(HttpServletRequest req) {
		try {
			manager(req);
			return true;
		} catch (ManagerException e) {
			return false;
		}
	}

	/** what a person needs before they have signed in: the status of the process, signing in and out, starting it */
	private static boolean isSignInCall(HttpServletRequest req) {
		String[] p = path(req);
		return p.length >= 1 && p[0].equals("manager");
	}

	private static boolean isManagerStatus(HttpServletRequest req) {
		String[] p = path(req);
		return "GET".equals(req.getMethod()) && p.length == 1 && p[0].equals("manager");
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
			DeploySettings deployed = deploySettings();
			if (deployed != null && !deployed.isComplete()) {
				Map<String, Object> out = new LinkedHashMap<>();
				out.put("signedIn", false);
				out.put("notSetUp", true);
				out.put("missing", deployed.missing());
				out.put("message", deployed.missingMessage());
				send(res, 200, out);
				return;
			}
			try {
				ServerManagerMBean m = access().manager(req.getSession(true));
				Map<String, Object> out = new LinkedHashMap<>();
				out.put("signedIn", true);
				out.put("signedInAs", m.signedInAs());
				out.put("startedBy", m.getStartedBy());
				out.put("primaryDomain", m.primaryDomain());
				out.put("dataStore", deployed == null ? "" : deployed.getDataStore());
				// the process that runs the servers may have been started with other values than these
				out.put("differences", deployed == null ? List.of() : deployed.differences(m.getDataStore(), m.getRegistryValues()));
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
				send(res, 200, out);
			}
		} else if (p.length == 1 && p[0].equals("servers")) {
			servers(res, manager(req));
		} else if (p.length == 2 && p[0].equals("servers")) {
			ServerModel e = model(manager(req), p[1]);
			if (e == null) {
				res.sendError(404);
			} else {
				send(res, 200, describe(e));
			}
		} else if (p.length == 4 && p[0].equals("setups") && p[2].equals("web")) {
			pageFile(req, res, p[1], p[3]);
		} else if (p.length == 1 && p[0].equals("requests")) {
			requests(req, res);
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
				m.put("vm", s.getVm());
				m.put("group", g == null ? "" : g.getId());
				m.put("groupName", g == null ? "" : g.getName());
				SetupInfo info = states.get(s.getId());
				if (info != null) {
					m.put("state", info.getState());
					m.put("on", info.isOn());
					m.put("restartNeeded", info.isRestartNeeded());
					m.put("connections", info.getConnections());
					m.put("error", info.getError());
				}
				m.put("ports", portsOf(req, s));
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
				List<Setup> members = all.stream().filter(s -> s.getGroup().equals(g.getId())).collect(java.util.stream.Collectors.toList());
				m.put("members", members.size());
				int ports = 0;
				for (Setup s : members) {
					ports += portsOf(req, s).size();
				}
				m.put("ports", ports);
				groups.add(m);
			}
			send(res, 200, Map.of("groups", groups));
		} else if (p.length == 1 && p[0].equals("logs")) {
			logLines(req, res);
		} else if (p.length == 2 && p[0].equals("logs") && p[1].equals("status")) {
			logStatus(req, res);
		} else if (p.length == 2 && p[0].equals("logs") && p[1].equals("files")) {
			send(res, 200, JSON.readTree(logs(req).files()));
		} else if (p.length == 2 && p[0].equals("logs") && p[1].equals("file")) {
			logDownload(req, res);
		} else if (p.length == 1 && p[0].equals("java")) {
			send(res, 200, java(manager(req).javaSettings(), store()));
		} else if (p.length == 1 && p[0].equals("browse")) {
			browse(req, res);
		} else if (p.length == 1 && p[0].equals("global")) {
			global(req, res);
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
			// the registry let the user in; only an administrator of the primary domain may use this application
			if (!access().manager(req.getSession(true)).isPrimaryDomainAdministrator()) {
				access().signOut(req.getSession(true));
				throw new ManagerException(403, "Only administrators of the primary domain can sign in here");
			}
			send(res, 200, Map.of("signedIn", true));
		} else if (p.length == 3 && p[0].equals("setups") && p[2].equals("web")) {
			pageRequest(req, res, p[1]);
		} else if (p.length == 2 && p[0].equals("tls") && p[1].equals("check")) {
			checkKeyStore(req, res);
		} else if (p.length == 1 && p[0].equals("import")) {
			importFile(req, res);
		} else if (p.length == 2 && p[0].equals("logs") && p[1].equals("level")) {
			logLevel(req, res);
		} else if (p.length == 2 && p[0].equals("manager") && p[1].equals("start")) {
			ManagerLauncher launcher = launcher();
			if (launcher == null) {
				send(res, 409, Map.of("message", "This application can't start the process that runs the servers"));
				return;
			}
			send(res, 200, Map.of("started", launcher.start()));
		} else if (p.length == 2 && p[0].equals("manager") && p[1].equals("shutdown")) {
			ServerManagerMBean m = manager(req);
			if (!"admin".equals(m.getStartedBy())) {
				send(res, 409, Map.of("message", "The system started the process that runs the servers, so the system ends it: stop its service"));
				return;
			}
			try {
				m.shutdown();
			} catch (IllegalStateException e) {
				send(res, 409, Map.of("message", e.getMessage()));
				return;
			}
			access().signOut(req.getSession(true));
			send(res, 200, Map.of("signedIn", false, "ended", true));
		} else if (p.length == 2 && p[0].equals("manager") && p[1].equals("signout")) {
			access().signOut(req.getSession(true));
			send(res, 200, Map.of("signedIn", false));
		} else if (p.length == 3 && p[0].equals("servers") && p[2].equals("check")) {
			ServerModel e = model(manager(req), p[1]);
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
			ServerModel e = model(m, text(body.get("kind")));
			if (e == null) {
				res.sendError(404, "That type of server is not available in the process that runs the servers");
				return;
			}
			String name = text(body.get("name"));
			String groupId = text(body.get("group"));
			Map<String, String> values = values(body);
			String vm = text(body.get("vm")).trim();
			List<Map<String, String>> problems = new ArrayList<>(setupProblems(e, name, "", groupId, values));
			problems.addAll(vmProblems(vm));
			problems.addAll(notCreated(m, vm));
			if (!problems.isEmpty()) {
				send(res, 422, Map.of("problems", problems));
				return;
			}
			keepSecrets(m, "setup-" + name.trim(), values);
			Setup s = store().create(e.getId(), name.trim(), groupId, kept(e, values, groupValues(groupId)));
			store().setVm(s.getId(), vm);
			s = store().get(s.getId());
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
		} else if (p.length == 2 && p[0].equals("java") && p[1].equals("check")) {
			ServerManagerMBean.JavaCheckInfo check = manager(req).checkJava(text(body(req).get("java")));
			send(res, 200, Map.of("ok", check.isOk(), "message", check.getMessage()));
		} else if (p.length == 2 && p[0].equals("requests") && p[1].equals("add")) {
			addRequest(req, res);
		} else if (p.length == 2 && p[0].equals("requests") && (p[1].equals("hide") || p[1].equals("unhide"))) {
			Map<String, Object> body = body(req);
			String from = text(body.get("from"));
			String id = text(body.get("id"));
			if (store().get(from) == null || id.isEmpty()) {
				res.sendError(404);
				return;
			}
			hide(manager(req), from, id, p[1].equals("hide"));
			send(res, 200, Map.of("hidden", p[1].equals("hide")));
		} else if (p.length == 1 && p[0].equals("groups")) {
			Map<String, Object> body = body(req);
			String name = text(body.get("name"));
			if (name.trim().isEmpty()) {
				send(res, 422, Map.of("problems", List.of(Map.of("key", "name", "message", "needs a name"))));
				return;
			}
			List<Map<String, String>> taken = nameTaken(name, "", true);
			if (!taken.isEmpty()) {
				send(res, 422, Map.of("problems", taken));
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
		if (p.length == 2 && p[0].equals("java")) {
			ServerManagerMBean m = manager(req);
			if (!vmNames(m).contains(p[1])) {
				res.sendError(404);
				return;
			}
			List<String> users = serversOf(store(), p[1]);
			if (!users.isEmpty()) {
				send(res, 409, Map.of("message", "Servers still use it: " + String.join(", ", users)));
				return;
			}
			m.setJavaSettings(p[1], "", "");
			store().setVmName(p[1], false);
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
		if (p.length == 1 && p[0].equals("java")) {
			Map<String, Object> body = body(req);
			String vm = text(body.get("vm")).trim();
			List<Map<String, String>> problems = vmProblems(vm);
			if (problems.isEmpty()) {
				problems = new ArrayList<>();
				for (ProblemInfo x : manager(req).setJavaSettings(vm, text(body.get("java")), text(body.get("options")))) {
					problems.add(Map.of("key", x.getKey(), "message", x.getMessage()));
				}
			}
			if (problems.isEmpty()) {
				if (!vm.isEmpty()) {
					store().setVmName(vm, true);
				}
				send(res, 200, java(manager(req).javaSettings(), store()));
			} else {
				send(res, 422, Map.of("problems", problems));
			}
		} else if (p.length == 1 && p[0].equals("global")) {
			saveGlobal(req, res);
		} else if (p.length == 2 && p[0].equals("setups")) {
			Setup current = store().get(p[1]);
			if (current == null) {
				res.sendError(404);
				return;
			}
			ServerManagerMBean m = manager(req);
			ServerModel e = model(m, current.getKind());
			if (e == null) {
				res.sendError(404);
				return;
			}
			Map<String, Object> body = body(req);
			String name = text(body.get("name"));
			String groupId = text(body.get("group"));
			Map<String, String> values = values(body);
			// a body that says nothing about it leaves the VM name as it is
			String vm = body.containsKey("vm") ? text(body.get("vm")).trim() : current.getVm();
			List<Map<String, String>> problems = new ArrayList<>(setupProblems(e, name, current.getId(), groupId, values));
			problems.addAll(vmProblems(vm));
			if (!vm.equals(current.getVm())) {
				problems.addAll(notCreated(m, vm));
			}
			if (!problems.isEmpty()) {
				send(res, 422, Map.of("problems", problems));
				return;
			}
			keepSecrets(m, "setup-" + current.getId(), values);
			Setup changed = new Setup(current.getId(), current.getKind(), name.trim(), groupId,
					kept(e, values, groupValues(groupId)), vm);
			// the process first: what it refuses is not saved
			List<Map<String, String>> refused = push(m, e, changed, groupValues(groupId));
			if (!refused.isEmpty()) {
				send(res, 422, Map.of("problems", refused));
				return;
			}
			store().update(changed.getId(), changed.getName(), groupId, changed.getValues());
			store().setVm(changed.getId(), vm);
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
				dropNotSharable(m, current, shared);
				List<Map<String, String>> problems = groupProblems(m, current, name, shared);
				if (!problems.isEmpty()) {
					send(res, 422, Map.of("problems", problems));
					return;
				}
				keepSecrets(m, "group-" + current.getId(), shared);
				// each member gets what it now has, before the group is saved
				for (Setup s : store().list()) {
					if (!s.getGroup().equals(current.getId())) {
						continue;
					}
					ServerModel e = model(m, s.getKind());
					if (e != null) {
						List<Map<String, String>> refused = push(m, e, s, withGlobal(shared, store().getGlobal()));
						if (!refused.isEmpty()) {
							send(res, 422, Map.of("problems", refused));
							return;
						}
					}
				}
			} else {
				List<Map<String, String>> problems = name.trim().isEmpty()
						? List.of(Map.of("key", "name", "message", "needs a name")) : nameTaken(name, current.getId(), true);
				if (!problems.isEmpty()) {
					send(res, 422, Map.of("problems", problems));
					return;
				}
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
		Map<String, String> merged = model.forServer(model.layered(shared, s.getValues()));
		List<ProblemInfo> refused = known(m, s.getId()) ? m.change(s.getId(), s.getName(), merged)
				: m.create(s.getId(), s.getKind(), s.getName(), merged);
		List<Map<String, String>> ret = new ArrayList<>();
		for (ProblemInfo p : refused) {
			ret.add(Map.of("key", p.getKey(), "message", p.getMessage()));
		}
		if (ret.isEmpty() && !m.setup(s.getId()).getVmName().equals(s.getVm())) {
			m.setVmName(s.getId(), s.getVm());
		}
		return ret;
	}

	/** what is wrong with a VM name, empty if nothing */
	private static List<Map<String, String>> vmProblems(String vm) {
		return vm.isEmpty() || vm.matches("[A-Za-z0-9_-]{1,50}") ? List.of()
				: List.of(Map.of("key", "vm", "message", "The VM name is letters, digits, - and _, at most 50 of them."));
	}

	/** the VM names there are: created ones, those with Java settings and those a server has */
	private Set<String> vmNames(ServerManagerMBean m) {
		Set<String> ret = new LinkedHashSet<>(store().listVmNames());
		m.javaSettings().getVms().forEach(v -> ret.add(v.getName()));
		for (Setup s : store().list()) {
			if (!s.getVm().isEmpty()) {
				ret.add(s.getVm());
			}
		}
		return ret;
	}

	private List<Map<String, String>> notCreated(ServerManagerMBean m, String vm) {
		return vm.isEmpty() || !vmProblems(vm).isEmpty() || vmNames(m).contains(vm) ? List.of()
				: List.of(Map.of("key", "vm", "message", "Create this VM name on the Java page first."));
	}

	private static List<String> serversOf(SetupStore store, String vm) {
		List<String> ret = new ArrayList<>();
		for (Setup s : store.list()) {
			if (s.getVm().equals(vm)) {
				ret.add(s.getName());
			}
		}
		return ret;
	}

	private static Map<String, Object> java(ServerManagerMBean.JavaInfo info, SetupStore store) {
		Map<String, Object> ret = new LinkedHashMap<>();
		ret.put("managerJava", info.getManagerJava());
		ret.put("javaFolders", info.getJavaFolders());
		ret.put("java", info.getJava());
		ret.put("options", info.getOptions());
		List<Map<String, Object>> vms = new ArrayList<>();
		for (ServerManagerMBean.VmInfo v : info.getVms()) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("name", v.getName());
			m.put("java", v.getJava());
			m.put("options", v.getOptions());
			m.put("command", v.getCommand());
			m.put("running", v.isRunning());
			m.put("servers", serversOf(store, v.getName()));
			vms.add(m);
		}
		// created names the process has nothing about: no Java or options of their own, and no server yet
		Set<String> names = new LinkedHashSet<>(store.listVmNames());
		info.getVms().forEach(v -> names.remove(v.getName()));
		for (String name : names) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("name", name);
			m.put("java", "");
			m.put("options", "");
			m.put("command", List.of());
			m.put("running", false);
			m.put("servers", serversOf(store, name));
			vms.add(m);
		}
		ret.put("vms", vms);
		List<Map<String, Object>> found = new ArrayList<>();
		for (ServerManagerMBean.FoundJava j : info.getFound()) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("program", j.getProgram());
			m.put("version", j.getVersion());
			m.put("newEnough", j.isNewEnough());
			found.add(m);
		}
		ret.put("found", found);
		return ret;
	}

	/** the ports a set-up listens on as its settings say, the group's included: the server's own and each extra one */
	private List<Map<String, Object>> portsOf(HttpServletRequest req, Setup s) throws ManagerException {
		// a refresh asks for every server's ports: the type's description is asked for once and kept
		ServerModel model = KeptModels.of(req.getSession(), manager(req), s.getKind());
		if (model != null) {
			model.withFiles(files());
		}
		return model == null ? new ArrayList<>() : model.ports(model.layered(groupValues(s.getGroup()), s.getValues()));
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
		ServerModel e = model(m, s.getKind());
		if (e == null) {
			send(res, 409, Map.of("message", "The process that runs the servers has no " + s.getKind()));
			return;
		}
		if (!known(m, id) || what.equals("start") || what.equals("restart")) {
			// installed before the process had it, or about to start: it is sent now, as it is now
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

	// ---------------------------------------------------------------- admin requests

	// The admin knows nothing about what a request is for: it matches the label to the servers that consume it and
	// passes the details on as they are.

	/** the installed servers that are running, by id */
	private Map<String, Setup> running(ServerManagerMBean m) {
		Map<String, Setup> ret = new LinkedHashMap<>();
		List<String> up = new ArrayList<>();
		for (SetupInfo i : m.setups()) {
			if ("RUNNING".equals(i.getState())) {
				up.add(i.getId());
			}
		}
		for (Setup s : store().list()) {
			if (up.contains(s.getId())) {
				ret.put(s.getId(), s);
			}
		}
		return ret;
	}

	/** what one server produces; nothing when it can't say, so that one server does not hide the others' */
	private static List<AdminRequest> produced(ServerManagerMBean m, String id) {
		try {
			return m.producedAdminRequests(id);
		} catch (RuntimeException e) {
			if (isConnection(e)) {
				throw e;
			}
			LOG.log(System.Logger.Level.WARNING, "A server can't list its admin requests", e);
			return List.of();
		}
	}

	private static List<String> consumed(ServerManagerMBean m, String id) {
		try {
			return m.consumedAdminRequestLabels(id);
		} catch (RuntimeException e) {
			if (isConnection(e)) {
				throw e;
			}
			LOG.log(System.Logger.Level.WARNING, "A server can't say what it consumes", e);
			return List.of();
		}
	}

	private void requests(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		ServerManagerMBean m = manager(req);
		Map<String, Setup> running = running(m);
		Map<String, List<String>> labels = new LinkedHashMap<>();
		running.keySet().forEach(id -> labels.put(id, consumed(m, id)));
		// servers that do one job between them hand over the same request: it is listed once, with all their names
		Map<List<String>, Map<String, Object>> found = new LinkedHashMap<>();
		Set<Map<String, Object>> putAway = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Setup s : running.values()) {
			for (AdminRequest r : produced(m, s.getId())) {
				List<String> same = List.of(r.getLabel(), r.getSummary(), r.getDetails());
				Map<String, Object> listed = found.get(same);
				if (listed != null) {
					listed.put("fromName", listed.get("fromName") + ", " + s.getName());
					if (store().isHidden(s.getId(), r.getId())) {
						putAway.add(listed);
					}
					continue;
				}
				List<Map<String, String>> consumers = new ArrayList<>();
				labels.forEach((id, consumes) -> {
					if (consumes.contains(r.getLabel())) {
						consumers.add(Map.of("id", id, "name", running.get(id).getName()));
					}
				});
				Map<String, Object> out = new LinkedHashMap<>();
				out.put("from", s.getId());
				out.put("fromName", s.getName());
				out.put("id", r.getId());
				out.put("label", r.getLabel());
				out.put("summary", r.getSummary());
				out.put("details", r.getDetails());
				out.put("consumers", consumers);
				SetupStore.Added added = store().added(s.getId(), r.getId());
				if (added != null && added.gave(r.getDetails())) {
					out.put("added", Map.of("to", added.getTo(), "at", added.getAt()));
				}
				found.put(same, out);
				if (store().isHidden(s.getId(), r.getId())) {
					putAway.add(out);
				}
			}
		}
		List<Map<String, Object>> shown = new ArrayList<>();
		List<Map<String, Object>> hidden = new ArrayList<>();
		found.values().forEach(out -> (putAway.contains(out) ? hidden : shown).add(out));
		send(res, 200, Map.of("requests", shown, "hidden", hidden));
	}

	/** hide or show a request, for every server that hands over the same one */
	private void hide(ServerManagerMBean m, String from, String id, boolean hide) {
		store().setHidden(from, id, hide);
		sameRequests(m, from, id).forEach((server, request) -> store().setHidden(server, request, hide));
	}

	/** @return the id each running server gives to the request that is {@code from}'s {@code id}, by server */
	private Map<String, String> sameRequests(ServerManagerMBean m, String from, String id) {
		Map<String, String> ret = new LinkedHashMap<>();
		Map<String, Setup> running = running(m);
		if (!running.containsKey(from)) {
			return ret;
		}
		for (AdminRequest r : produced(m, from)) {
			if (!r.getId().equals(id)) {
				continue;
			}
			for (String other : running.keySet()) {
				for (AdminRequest o : produced(m, other)) {
					if (o.getLabel().equals(r.getLabel()) && o.getSummary().equals(r.getSummary())
							&& o.getDetails().equals(r.getDetails())) {
						ret.put(other, o.getId());
					}
				}
			}
		}
		return ret;
	}

	/** give one request to one consumer: the producer is asked for it again, so the page passes no details */
	private void addRequest(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		Map<String, Object> body = body(req);
		String from = text(body.get("from"));
		String id = text(body.get("id"));
		String chosen = text(body.get("consumer"));
		ServerManagerMBean m = manager(req);
		Map<String, Setup> running = running(m);
		AdminRequest request = null;
		if (running.containsKey(from)) {
			for (AdminRequest r : produced(m, from)) {
				if (r.getId().equals(id)) {
					request = r;
				}
			}
		}
		if (request == null) {
			send(res, 409, Map.of("message", "That is no longer needed"));
			return;
		}
		if (chosen.isEmpty()) {
			List<String> able = new ArrayList<>();
			for (String consumer : running.keySet()) {
				if (consumed(m, consumer).contains(request.getLabel())) {
					able.add(consumer);
				}
			}
			if (able.size() != 1) {
				send(res, 409, Map.of("message", able.isEmpty() ? "No running server can do this" : "Choose which server"));
				return;
			}
			chosen = able.get(0);
		}
		if (!running.containsKey(chosen)) {
			send(res, 409, Map.of("message", "That server is not running"));
			return;
		}
		try {
			m.consumeAdminRequest(chosen, request.getLabel(), request.getDetails());
		} catch (IllegalArgumentException | IllegalStateException e) {
			send(res, 409, Map.of("message", running.get(chosen).getName() + ": " + e.getMessage()));
			return;
		}
		String to = running.get(chosen).getName();
		String given = request.getDetails();
		sameRequests(m, from, id).forEach((server, one) -> store().setAdded(server, one, to, given));
		send(res, 200, Map.of("consumer", to));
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
		m.put("vm", s.getVm());
		Group g = store().getGroup(s.getGroup());
		m.put("group", g == null ? null : Map.of("id", g.getId(), "name", g.getName()));
		m.put("values", s.getValues());
		Map<String, SetupInfo> states = states(req);
		m.put("state", states.containsKey(id) ? state(states.get(id)) : null);
		// without the process the settings can't be described, but the page can still say so
		ServerModel e = null;
		String unavailable = null;
		try {
			e = model(manager(req), s.getKind());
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
		if (e != null) {
			e.layered(groupValues(s.getGroup()), Map.of()).forEach(inherited::put);
		}
		m.put("inherited", inherited);
		// where each of them comes from: the group, or the global settings when the group has no value for it
		Map<String, String> from = new LinkedHashMap<>();
		if (e != null) {
			Map<String, String> bare = e.bareKeys();
			Map<String, String> own = ownGroupValues(s);
			for (String key : inherited.keySet()) {
				String v = own.get(bare.get(key));
				from.put(key, v != null && !v.trim().isEmpty() ? "group" : "global");
			}
		}
		m.put("inheritedFrom", from);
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
		java.util.Set<String> notShared = new java.util.HashSet<>();
		ServerManagerMBean manager = null;
		for (Setup s : store().list()) {
			if (!s.getGroup().equals(id)) {
				continue;
			}
			members.add(new LinkedHashMap<>(Map.of("id", s.getId(), "name", s.getName(), "kind", s.getKind())));
			if (manager == null) {
				manager = manager(req);
			}
			ServerModel e = model(manager, s.getKind());
			if (e == null) {
				continue;
			}
			for (Map<String, Object> d : e.settings()) {
				if (Boolean.FALSE.equals(d.get("sharable"))) {
					// one value for each server: a group has no part in it
					notShared.add((String) d.get("name"));
					continue;
				}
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
		// a setting the global settings give a value: that is what the group's servers have unless the group says otherwise
		Map<String, String> global = store().getGlobal();
		for (Map<String, Object> m : shared.values()) {
			String v = global.get((String) m.get("key"));
			if (v != null && !v.trim().isEmpty()) {
				m.put("default", v.trim());
			}
		}
		Map<String, String> held = new LinkedHashMap<>(g.getValues());
		// a value the group holds for a setting no member can share is dropped, so the page never shows it
		held.keySet().removeIf(k -> !shared.containsKey(k) && notShared.contains(k));
		out.put("values", held);
		out.put("members", members);
		out.put("settings", new ArrayList<>(shared.values()));
		send(res, 200, out);
	}

	/** the settings a set-up gets from its group alone, by bare key */
	private Map<String, String> ownGroupValues(Setup s) {
		Group g = s.getGroup().isEmpty() ? null : store().getGroup(s.getGroup());
		return g == null ? Map.of() : g.getValues();
	}

	/**
	 * The global settings: the settings every server has (what a plain ParleyServer describes), less the ones that hold one value
	 * for each server, and what is held for them. A setting that must have a value for a server has none to give here.
	 */
	private void global(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		ServerModel common = commonModel(manager(req));
		List<Map<String, Object>> settings = new ArrayList<>();
		java.util.Set<String> offered = new java.util.HashSet<>();
		for (Map<String, Object> d : common.settings()) {
			if (Boolean.FALSE.equals(d.get("sharable"))) {
				continue;
			}
			Map<String, Object> m = new LinkedHashMap<>(d);
			m.put("key", d.get("name"));
			if (Boolean.TRUE.equals(d.get("required"))) {
				// each server must be given its own (the data store); the default shown for one is not a value to share
				m.put("required", false);
				m.put("default", "");
			}
			m.put("appliesTo", new ArrayList<>(List.of("every server")));
			offered.add((String) d.get("name"));
			settings.add(m);
		}
		Map<String, String> held = new LinkedHashMap<>(store().getGlobal());
		held.keySet().removeIf(k -> !offered.contains(k));
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("values", held);
		out.put("settings", settings);
		out.put("servers", store().list().size());
		send(res, 200, out);
	}

	/**
	 * The file systems the file browser shows: one, the files folder of the data store, and a path chosen in it is the path a
	 * setting holds (decisions T248, T250).
	 */
	private void browse(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		ServerManagerMBean process = manager(req);
		// what the file browser shows until the next of these calls: the data store's files, or the Java folders
		boolean findJava = "java".equals(req.getParameter("for"));
		List<String> javaFolders = findJava ? process.javaSettings().getJavaFolders() : null;
		AdminFiles.findJava(req.getSession(true), javaFolders);
		List<Map<String, Object>> roots = new ArrayList<>();
		Object attribute = getServletContext().getAttribute(AdminFiles.ATTRIBUTE);
		if (attribute instanceof AdminFiles) {
			AdminFiles files = (AdminFiles) attribute;
			for (us.bringardner.parley.files.viewer.web.FileRoot r : findJava ? files.javaRoots(javaFolders) : files.browseRoots()) {
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("name", r.getName());
				m.put("readOnly", r.isReadOnly());
				if (findJava) {
					// what a path chosen in it starts with
					m.put("path", r.getRoot().getAbsolutePath());
				}
				roots.add(m);
			}
		}
		send(res, 200, Map.of("roots", roots));
	}

	/** Copies a file of a folder of this machine, named by the deployer, into the data store; for a signed-in administrator */
	private void importFile(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		manager(req);
		Map<String, Object> body = body(req);
		DataStoreFiles where = files();
		if (where == null) {
			throw new ManagerException(409, "The data store is not set, so a file can't be imported.");
		}
		try {
			String path = ImportFolders.importFile(deploySettings(), where, text(body.get("folder")), text(body.get("path")),
					Boolean.TRUE.equals(body.get("replace")));
			send(res, 200, Map.of("path", path));
		} catch (ImportFolders.AlreadyThere e) {
			send(res, 409, Map.of("message", e.getMessage(), "exists", true));
		} catch (IOException e) {
			send(res, 409, Map.of("message", e.getMessage()));
		}
	}

	/**
	 * A key store password typed in the page is never kept as typed: the manager keeps it in a file in the data store and the setting
	 * holds the reference to it (decisions T238, T239, T249). On a data store that is a folder on this machine's disk the file is
	 * readable by its owner only; on any other data store it is only as private as the data store. A value that already is a reference is left as it is. This runs only when the
	 * values are being saved, after they have been checked; the check button uses what is typed without keeping anything.
	 */
	private void keepSecrets(ServerManagerMBean m, String name, Map<String, String> values) throws ManagerException {
		for (Map.Entry<String, String> e : values.entrySet()) {
			String key = e.getKey();
			String v = e.getValue() == null ? "" : e.getValue().trim();
			boolean password = key.equals("keyStorePassword") || key.endsWith(".keyStorePassword");
			if (password && !v.isEmpty() && v.charAt(0) != '@') {
				DataStoreFiles where = files();
				if (where == null) {
					throw new ManagerException(409, "The data store is not set, so a password can't be kept.");
				}
				try {
					// the file as the reference names it: the manager says where it put it inside the files folder
					e.setValue("@file:" + where.forServer(m.storeSecret(name, v)));
				} catch (IllegalStateException | IllegalArgumentException ex) {
					throw new ManagerException(409, ex.getMessage());
				}
			}
		}
	}

	/**
	 * Open a key store for the page: the file, password and type as they are on the screen (a blank field is already filled
	 * in by the page from the group or the global settings). Nothing is saved; the answer never holds the password.
	 */
	private void checkKeyStore(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		Map<String, Object> body = body(req);
		Map<String, Object> out = new LinkedHashMap<>();
		String keyStore = text(body.get("keyStore"));
		DataStoreFiles where = files();
		if (where != null && !keyStore.trim().isEmpty()) {
			String why = DataStoreFiles.problem(keyStore);
			if (why != null) {
				out.put("found", false);
				out.put("opened", false);
				out.put("problem", why);
				out.put("certificates", new ArrayList<>());
				send(res, 200, out);
				return;
			}
			keyStore = where.forServer(keyStore);
		}
		ServerManagerMBean.KeyStoreCheck r = manager(req).checkKeyStore(keyStore, text(body.get("password")), text(body.get("type")));
		out.put("found", r.isFound());
		out.put("opened", r.isOpened());
		out.put("problem", r.getProblem());
		List<Map<String, Object>> certs = new ArrayList<>();
		for (ServerManagerMBean.CertificateInfo c : r.getCertificates()) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("alias", c.getAlias());
			m.put("subject", c.getSubject());
			m.put("issuer", c.getIssuer());
			m.put("notAfter", c.getNotAfter());
			m.put("daysLeft", c.getDaysLeft());
			m.put("privateKey", c.isPrivateKey());
			certs.add(m);
		}
		out.put("certificates", certs);
		send(res, 200, out);
	}

	/** Keep the global settings after every installed server has checked what it would get and been sent it */
	private void saveGlobal(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		Map<String, Object> body = body(req);
		Map<String, String> shared = new LinkedHashMap<>();
		values(body).forEach((k, v) -> {
			if (!v.trim().isEmpty()) {
				shared.put(k, v.trim());
			}
		});
		ServerManagerMBean m = manager(req);
		ServerModel common = commonModel(m);
		// a value for a setting that is one value for each server is dropped, without a notice
		shared.keySet().removeIf(common.notSharable()::contains);
		List<Map<String, String>> problems = new ArrayList<>();
		java.util.Set<String> offered = new java.util.HashSet<>(common.bareKeys().values());
		for (String key : shared.keySet()) {
			if (!offered.contains(key)) {
				problems.add(Map.of("key", key, "message", "is not a setting every server has"));
			}
		}
		for (ProblemInfo p : common.fileProblems(shared, true)) {
			problems.add(Map.of("key", p.getKey(), "message", p.getMessage()));
		}
		List<String> reported = new ArrayList<>();
		for (Setup s : store().list()) {
			ServerModel e = model(m, s.getKind());
			if (e == null) {
				continue;
			}
			Map<String, String> bare = e.bareKeys();
			Map<String, String> group = ownGroupValues(s);
			for (ProblemInfo p : e.validate(e.layered(withGlobal(group, shared), s.getValues()))) {
				// only a problem with a value that comes from the global settings: the group's and the server's own win over them
				String key = bare.get(p.getKey());
				if (key != null && shared.containsKey(key) && !group.containsKey(key) && !s.getValues().containsKey(p.getKey())
						&& !reported.contains(key + "|" + p.getMessage())) {
					reported.add(key + "|" + p.getMessage());
					problems.add(Map.of("key", key, "message", p.getMessage() + " (for " + s.getName() + ")"));
				}
			}
		}
		if (!problems.isEmpty()) {
			send(res, 422, Map.of("problems", problems));
			return;
		}
		keepSecrets(m, "global", shared);
		// each server gets what it now has, before the settings are kept
		for (Setup s : store().list()) {
			ServerModel e = model(m, s.getKind());
			if (e != null) {
				List<Map<String, String>> refused = push(m, e, s, withGlobal(ownGroupValues(s), shared));
				if (!refused.isEmpty()) {
					send(res, 422, Map.of("problems", refused));
					return;
				}
			}
		}
		store().setGlobal(shared);
		send(res, 200, Map.of("ok", true));
	}

	// ---------------------------------------------------------------- logs

	/** Logs hold what every domain's users did, so they are for an administrator of the primary domain */
	private LogControlMBean logs(HttpServletRequest req) throws ManagerException {
		if (!manager(req).isPrimaryDomainAdministrator()) {
			throw new ManagerException(403, "Only an administrator of the primary domain can see the logs");
		}
		return access().logs(req.getSession(true));
	}

	/**
	 * {@code GET logs/status}: {@code {"tool","problem","files","last","servers":[{"server","label","ids","level"}],
	 * "missing"}}. A server is what the log calls it; installed servers of one type share that name, so they are
	 * one entry. "missing" counts the running Java processes of servers that are not sending their lines.
	 */
	private void logStatus(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		JsonNode status = JSON.readTree(logs(req).status());
		Map<String, Map<String, Object>> servers = new LinkedHashMap<>();
		for (Setup s : store().list()) {
			String name = status.path("names").path(s.getKind()).asText("");
			if (!name.isEmpty()) {
				Map<String, Object> entry = servers.computeIfAbsent(name, n -> {
					Map<String, Object> m = new LinkedHashMap<>();
					m.put("server", n);
					m.put("label", "");
					m.put("ids", new ArrayList<String>());
					m.put("level", status.path("levels").path(n).asText(""));
					return m;
				});
				String label = (String) entry.get("label");
				entry.put("label", label.isEmpty() ? s.getName() : label + ", " + s.getName());
				@SuppressWarnings("unchecked")
				List<String> ids = (List<String>) entry.get("ids");
				ids.add(s.getId());
			}
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("tool", status.get("tool"));
		out.put("problem", status.get("problem"));
		out.put("files", status.get("files"));
		out.put("last", status.get("last"));
		out.put("servers", servers.values());
		// every separate Java process that runs should be sending its lines
		long running = manager(req).javaSettings().getVms().stream().filter(ServerManagerMBean.VmInfo::isRunning).count();
		out.put("missing", Math.max(0, running - status.path("processes").asLong()));
		send(res, 200, out);
	}

	/** {@code GET logs/file?path=}: one of the files of {@code GET logs/files}, to save */
	private void logDownload(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		LogControlMBean logs = logs(req);
		String path = or(req.getParameter("path"));
		long size = -1;
		for (JsonNode file : JSON.readTree(logs.files())) {
			if (file.path("path").asText().equals(path)) {
				size = file.path("size").asLong();
			}
		}
		if (size < 0) {
			send(res, 404, Map.of("message", "There is no such log file"));
			return;
		}
		String name = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
		res.setContentType("text/plain; charset=UTF-8");
		res.setHeader("Content-Disposition", "attachment; filename=\"" + name.replaceAll("[^A-Za-z0-9._-]", "_") + "\"");
		res.setHeader("Cache-Control", "no-store");
		res.setHeader("X-Content-Type-Options", "nosniff");
		res.setContentLengthLong(size);
		// as much as the file held when it was listed: lines written meanwhile are left for next time
		for (long at = 0; at < size;) {
			byte[] part = logs.read(path, at, (int) Math.min(size - at, LogControlMBean.MAX_READ));
			if (part.length == 0) {
				// the file was renamed or cut while it was read: fail rather than give part of it as the whole
				throw new IOException("The log file changed while it was read");
			}
			res.getOutputStream().write(part);
			at += part.length;
		}
	}

	/** {@code GET logs?after=&level=&servers=&text=}: {@code {"last","lines":[...]}} */
	private void logLines(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		long after = 0;
		try {
			after = Long.parseLong(String.valueOf(req.getParameter("after")));
		} catch (NumberFormatException e) {
			// none given: from the start
		}
		send(res, 200, JSON.readTree(logs(req).lines(after, or(req.getParameter("level")), or(req.getParameter("servers")),
				or(req.getParameter("text")))));
	}

	private static String or(String s) {
		return s == null ? "" : s;
	}

	/** {@code POST logs/level}, body {@code {"server","level"}}: an empty level goes back to the tool's configuration */
	private void logLevel(HttpServletRequest req, HttpServletResponse res) throws IOException, ManagerException {
		Map<String, Object> body = body(req);
		try {
			logs(req).setLevel(String.valueOf(body.get("server")), String.valueOf(body.getOrDefault("level", "")));
		} catch (IllegalArgumentException | IllegalStateException e) {
			send(res, 409, Map.of("message", e.getMessage()));
			return;
		}
		send(res, 200, Map.of());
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

	private List<Map<String, String>> setupProblems(ServerModel e, String name, String exceptId, String groupId, Map<String, String> values) {
		if (!groupId.isEmpty() && store().getGroup(groupId) == null) {
			return List.of(Map.of("key", "group", "message", "is not a group"));
		}
		List<Map<String, String>> ret = new ArrayList<>(problems(e, name, values, groupValues(groupId)));
		if (!name.trim().isEmpty()) {
			ret.addAll(nameTaken(name, exceptId, false));
		}
		return ret;
	}

	/**
	 * Decision (Dec 18 2026, T262): the name of a group, and of an installed server, is not one that another has. Upper and lower case and
	 * spaces at the ends do not make a name different.
	 *
	 * @param exceptId the id of the group or server that is being renamed, so that it does not meet its own name; empty for a new one
	 * @return the problem, none when the name is free
	 */
	private List<Map<String, String>> nameTaken(String name, String exceptId, boolean group) {
		String wanted = name.trim();
		boolean taken = false;
		if (group) {
			for (Group g : store().listGroups()) {
				taken |= !g.getId().equals(exceptId) && g.getName().trim().equalsIgnoreCase(wanted);
			}
		} else {
			for (Setup s : store().list()) {
				taken |= !s.getId().equals(exceptId) && s.getName().trim().equalsIgnoreCase(wanted);
			}
		}
		return taken
				? List.of(Map.of("key", "name", "message", "is used already by another " + (group ? "group" : "server")))
				: List.of();
	}

	/**
	 * A group does not hold a value for a setting that is one value for each server (a port): it is dropped, without a notice,
	 * unless some member's server has a setting of that name that a group can share.
	 */
	private void dropNotSharable(ServerManagerMBean m, Group group, Map<String, String> shared) {
		java.util.Set<String> sharable = new java.util.HashSet<>();
		java.util.Set<String> notShared = new java.util.HashSet<>();
		for (Setup s : store().list()) {
			if (!s.getGroup().equals(group.getId())) {
				continue;
			}
			ServerModel e = model(m, s.getKind());
			if (e == null) {
				continue;
			}
			notShared.addAll(e.notSharable());
			for (Map.Entry<String, String> k : e.bareKeys().entrySet()) {
				if (!e.notSharable().contains(k.getValue())) {
					sharable.add(k.getValue());
				}
			}
		}
		shared.keySet().removeIf(k -> notShared.contains(k) && !sharable.contains(k));
	}

	/** what is wrong with a group's name and shared settings: each member's server checks what it would get */
	private List<Map<String, String>> groupProblems(ServerManagerMBean m, Group group, String name, Map<String, String> shared) {
		List<Map<String, String>> ret = new ArrayList<>();
		if (name.trim().isEmpty()) {
			ret.add(Map.of("key", "name", "message", "needs a name"));
		} else {
			ret.addAll(nameTaken(name, group.getId(), true));
		}
		java.util.Set<String> offered = new java.util.HashSet<>();
		List<String> reported = new ArrayList<>();
		for (Setup s : store().list()) {
			if (!s.getGroup().equals(group.getId())) {
				continue;
			}
			ServerModel e = model(m, s.getKind());
			if (e == null) {
				continue;
			}
			Map<String, String> bare = e.bareKeys();
			offered.addAll(bare.values());
			Map<String, String> effective = e.layered(withGlobal(shared, store().getGlobal()), s.getValues());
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

	/** what a server in that group (or in none) gets before its own values: the global settings, with the group's on top */
	private Map<String, String> groupValues(String groupId) {
		Group g = groupId.isEmpty() ? null : store().getGroup(groupId);
		return withGlobal(g == null ? Map.of() : g.getValues(), store().getGlobal());
	}

	/** the global settings with a group's on top: a group's value wins over the global one */
	private static Map<String, String> withGlobal(Map<String, String> group, Map<String, String> global) {
		if (global.isEmpty()) {
			return group;
		}
		Map<String, String> ret = new LinkedHashMap<>(global);
		group.forEach((k, v) -> {
			if (v != null && !v.trim().isEmpty()) {
				ret.put(k, v);
			}
		});
		return ret;
	}

	/** the values that differ from what the server would have anyway: the group's value, else the server's default */
	private Map<String, String> kept(ServerModel e, Map<String, String> values, Map<String, String> shared) {
		Map<String, String> bare = e.bareKeys();
		Map<String, String> baseline = new LinkedHashMap<>();
		for (Map<String, Object> d : e.settings()) {
			String key = (String) d.get("key");
			String fromGroup = Boolean.FALSE.equals(d.get("sharable")) ? null : shared.get(bare.get(key));
			if (fromGroup == null || fromGroup.trim().isEmpty()) {
				// the default of a setting that must have a value (the data store) only fills the field in: the server
				// does nothing with it when the value is not given, so what the person left there is kept
				if (Boolean.TRUE.equals(d.get("required"))) {
					continue;
				}
				baseline.put(key, (String) d.get("default"));
			} else {
				baseline.put(key, fromGroup.trim());
			}
		}
		Map<String, String> ret = new LinkedHashMap<>();
		values.forEach((k, v) -> {
			if (!v.trim().isEmpty() && !v.trim().equals(baseline.get(k))) {
				ret.put(k, v.trim());
			}
		});
		return ret;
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

	/** the type as the process describes it, told where the files the settings name are */
	private ServerModel model(ServerManagerMBean m, String id) {
		ServerModel e = ServerModel.of(m, id);
		return e == null ? null : e.withFiles(files());
	}

	private ServerModel commonModel(ServerManagerMBean m) {
		return ServerModel.common(m).withFiles(files());
	}

	/** where the files the settings name are, or null while the data store is not set */
	private DataStoreFiles files() {
		DeploySettings settings = deploySettings();
		return settings == null || !settings.isComplete() ? null : new DataStoreFiles(settings.getDataStore());
	}

	private DeploySettings deploySettings() {
		Object attribute = getServletContext().getAttribute(DeploySettings.ATTRIBUTE);
		return attribute instanceof DeploySettings ? (DeploySettings) attribute : null;
	}

	private HiddenPasswords passwords() {
		return HiddenPasswords.of(deploySettings());
	}

	/** The data store, opened the first time it is used */
	private synchronized SetupStore store() {
		Object attribute = getServletContext().getAttribute(SetupStore.ATTRIBUTE);
		if (attribute instanceof SetupStore) {
			return (SetupStore) attribute;
		}
		DeploySettings settings = deploySettings();
		if (settings == null || !settings.isComplete()) {
			throw new NoDataStore(settings == null ? "This application has no settings" : settings.missingMessage());
		}
		try {
			SetupStore opened = new SetupStore(settings.open());
			getServletContext().setAttribute(SetupStore.ATTRIBUTE, opened);
			return opened;
		} catch (IOException e) {
			throw new NoDataStore("The data store " + settings.getDataStore() + " can't be used: " + e.getMessage());
		}
	}

	private static String[] path(HttpServletRequest req) {
		String path = req.getPathInfo() == null ? "" : req.getPathInfo();
		return path.replaceAll("^/+|/+$", "").isEmpty() ? new String[0] : path.replaceAll("^/+|/+$", "").split("/");
	}

	/** A file of the page a running server supplies for itself */
	private void pageFile(HttpServletRequest req, HttpServletResponse res, String id, String name)
			throws IOException, ManagerException {
		boolean script = WebInterface.SCRIPT.equals(name);
		byte[] file = null;
		if ((script || WebInterface.STYLES.equals(name)) && store().get(id) != null) {
			try {
				file = manager(req).webResource(id, name);
			} catch (IllegalArgumentException e) {
				// the process does not have it yet
			}
		}
		if (file == null) {
			res.sendError(404);
			return;
		}
		res.setContentType(script ? "text/javascript" : "text/css");
		res.setCharacterEncoding("UTF-8");
		res.setHeader("Cache-Control", "no-store");
		res.setHeader("X-Content-Type-Options", "nosniff");
		res.getOutputStream().write(file);
	}

	/** A request from a server's page, passed on to the server */
	private void pageRequest(HttpServletRequest req, HttpServletResponse res, String id) throws IOException, ManagerException {
		// a page of another site can't send this type without asking first, so it can't act as the person signed in
		String type = req.getContentType();
		if (type == null || !type.toLowerCase(Locale.ROOT).startsWith("application/json")) {
			send(res, 415, Map.of("message", "Send the request as JSON"));
			return;
		}
		if (store().get(id) == null) {
			res.sendError(404);
			return;
		}
		Map<String, Object> body = body(req);
		Object inner = body.get("body");
		try {
			String answer = manager(req).webCall(id, text(body.get("method")), text(body.get("path")),
					inner == null ? null : JSON.writeValueAsString(inner));
			res.setContentType("application/json");
			res.setCharacterEncoding("UTF-8");
			res.setHeader("Cache-Control", "no-store");
			res.getWriter().write(answer == null ? "" : passwords().hide(answer));
		} catch (IllegalArgumentException e) {
			send(res, 400, Map.of("message", String.valueOf(e.getMessage())));
		} catch (IllegalStateException e) {
			send(res, 409, Map.of("message", String.valueOf(e.getMessage())));
		}
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> body(HttpServletRequest req) throws IOException {
		String text = new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		return JSON.readValue(passwords().restore(text), Map.class);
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

	private void send(HttpServletResponse res, int status, Object body) throws IOException {
		res.setStatus(status);
		res.setContentType("application/json");
		res.setCharacterEncoding("UTF-8");
		res.setHeader("Cache-Control", "no-store");
		// no password of the deployment's addresses goes to the browser
		res.getOutputStream().write(passwords().hide(JSON.writeValueAsString(body)).getBytes(StandardCharsets.UTF_8));
	}
}
