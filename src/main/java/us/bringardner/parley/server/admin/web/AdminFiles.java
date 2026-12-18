package us.bringardner.parley.server.admin.web;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.viewer.web.FileRoot;
import us.bringardner.parley.files.viewer.web.FilesAccess;
import us.bringardner.parley.files.viewer.web.FilesHost;
import us.bringardner.parley.files.viewer.web.FilesViewerWeb;
import us.bringardner.parley.server.admin.DeploySettings;
import us.bringardner.parley.server.admin.ManagerAccess;
import us.bringardner.parley.server.admin.ManagerException;

/**
 * Plugs the Parley Files viewer into this application so the page can open a file browser to choose or upload a file (a
 * key store, say). Decision T241: it shows the administration's data store, where files may be uploaded and changed, and
 * the read-only folders the deployer names with {@value #BROWSE_ROOTS} (none unless named). It has no Connect, so it
 * reaches nothing else. Only a person who has signed in to this application is let in.
 *
 * @since 2.0.1
 */
public final class AdminFiles implements FilesHost {

	/** The context parameter (or system property) that names folders the file browser shows read-only, separated by commas */
	public static final String BROWSE_ROOTS = "parley.admin.browseRoots";

	/** The name the data store is shown under */
	public static final String DATA_STORE_NAME = "Data store";

	/** The servlet context attribute that holds the {@link AdminFiles} */
	public static final String ATTRIBUTE = AdminFiles.class.getName();

	private static final String CSRF = AdminFiles.class.getName() + ".csrf";
	private static final SecureRandom RANDOM = new SecureRandom();

	private final ServletContext context;
	private final List<String> browse;

	private AdminFiles(ServletContext context, List<String> browse) {
		this.context = context;
		this.browse = browse;
	}

	/** Plugs the viewer into the web application; call it when the application starts */
	public static void install(ServletContext context) {
		String named = context.getInitParameter(BROWSE_ROOTS);
		if (named == null || named.trim().isEmpty()) {
			named = System.getProperty(BROWSE_ROOTS, "");
		}
		List<String> folders = new ArrayList<>();
		for (String f : named.split(",")) {
			if (!f.trim().isEmpty()) {
				folders.add(f.trim());
			}
		}
		AdminFiles files = new AdminFiles(context, folders);
		FilesViewerWeb.install(context, files);
		context.setAttribute(ATTRIBUTE, files);
	}

	@Override
	public FilesAccess access(HttpServletRequest request) {
		HttpSession session = request.getSession(false);
		if (session == null) {
			return null;
		}
		Object attribute = context.getAttribute(ManagerAccess.ATTRIBUTE);
		if (!(attribute instanceof ManagerAccess)) {
			return null;
		}
		try {
			((ManagerAccess) attribute).manager(session);
		} catch (ManagerException e) {
			return null;
		}
		String token;
		synchronized (session) {
			Object held = session.getAttribute(CSRF);
			if (held == null) {
				byte[] bytes = new byte[24];
				RANDOM.nextBytes(bytes);
				held = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
				session.setAttribute(CSRF, held);
			}
			token = held.toString();
		}
		List<FileRoot> roots = roots();
		return new FilesAccess() {
			@Override
			public String getUser() {
				return "administrator";
			}

			@Override
			public String getCsrfToken() {
				return token;
			}

			@Override
			public List<FileRoot> getRoots() {
				return roots;
			}
		};
	}

	/** @return what the browser shows: the data store, then each folder named for browsing (read-only); a folder that is not there is left out */
	public List<FileRoot> roots() {
		List<FileRoot> ret = new ArrayList<>();
		Object attribute = context.getAttribute(DeploySettings.ATTRIBUTE);
		if (attribute instanceof DeploySettings && ((DeploySettings) attribute).isComplete()) {
			try {
				ret.add(new FileRoot(DATA_STORE_NAME, ((DeploySettings) attribute).open(), false));
			} catch (IOException e) {
				context.log("The file browser can't show the data store: " + e.getMessage());
			}
		}
		for (String folder : browse) {
			try {
				FileSource source = FileSource.of(folder);
				if (source.isDirectory()) {
					String name = source.getName();
					ret.add(new FileRoot(name == null || name.isEmpty() ? folder : name, source, true));
				}
			} catch (IOException e) {
				context.log("The file browser can't show " + folder + ": " + e.getMessage());
			}
		}
		return ret;
	}
}
