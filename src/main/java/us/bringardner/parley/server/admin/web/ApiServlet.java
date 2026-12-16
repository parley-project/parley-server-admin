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
import us.bringardner.parley.server.admin.ServerEntry;
import us.bringardner.parley.server.admin.ServerList;

/** The JSON the page uses, under {@code /api/}. {@code GET /api/servers}: {@code {"servers":[{"id","label","description"}]}}. */
public class ApiServlet extends HttpServlet {

	private static final long serialVersionUID = 1L;
	private static final ObjectMapper JSON = new ObjectMapper();

	@Override
	protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
		String path = req.getPathInfo() == null ? "" : req.getPathInfo();
		if (!path.equals("/servers")) {
			res.sendError(404);
			return;
		}
		Object attribute = getServletContext().getAttribute(ServerList.ATTRIBUTE);
		List<Map<String, String>> servers = new ArrayList<>();
		if (attribute instanceof ServerList) {
			for (ServerEntry e : ((ServerList) attribute).list()) {
				Map<String, String> m = new LinkedHashMap<>();
				m.put("id", e.getId());
				m.put("label", e.getLabel());
				m.put("description", e.getDescription());
				servers.add(m);
			}
		}
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("servers", servers);
		res.setContentType("application/json");
		res.setCharacterEncoding("UTF-8");
		res.setHeader("Cache-Control", "no-store");
		JSON.writeValue(res.getOutputStream(), body);
	}
}
