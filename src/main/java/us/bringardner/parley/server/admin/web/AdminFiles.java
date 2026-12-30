package us.bringardner.parley.server.admin.web;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import us.bringardner.parley.files.viewer.web.FileRoot;
import us.bringardner.parley.files.viewer.web.FilesAccess;
import us.bringardner.parley.files.viewer.web.FilesHost;
import us.bringardner.parley.files.viewer.web.FilesViewerWeb;
import us.bringardner.parley.net.server.ServerManager;
import us.bringardner.parley.server.admin.DataStoreFiles;
import us.bringardner.parley.server.admin.DeploySettings;
import us.bringardner.parley.server.admin.ImportFolders;
import us.bringardner.parley.server.admin.ManagerAccess;
import us.bringardner.parley.server.admin.ManagerException;

/**
 * Plugs the Parley Files viewer into this application so the page can open a file browser to choose or upload a file (a
 * key store, say). Decisions T241, T248, T250: it shows one place, the {@value ServerManager#FILES_FOLDER} folder of the
 * administration's data store, where files may be uploaded and changed, and a path chosen in it is the path a setting
 * holds. A file somewhere else is moved or uploaded there first. It has no Connect, so it reaches nothing else. Only a
 * person who has signed in to this application is let in. It also shows, read only, the folders of this machine the
 * deployer named for importing ({@link ImportFolders}).
 * <p>
 * To find a Java for a server VM it shows instead the folders Java may be chosen from, read only, as the account this
 * application runs under ({@link #findJava}).
 *
 * @since 2.0.1
 */
public final class AdminFiles implements FilesHost {

	/** The name the files folder is shown under */
	public static final String FILES_NAME = "Files";

	/** The servlet context attribute that holds the {@link AdminFiles} */
	public static final String ATTRIBUTE = AdminFiles.class.getName();

	private static final String FIND_JAVA = AdminFiles.class.getName() + ".findJava";
	private static final String CSRF = AdminFiles.class.getName() + ".csrf";
	private static final SecureRandom RANDOM = new SecureRandom();

	private final ServletContext context;

	private AdminFiles(ServletContext context) {
		this.context = context;
	}

	/** Plugs the viewer into the web application; call it when the application starts */
	public static void install(ServletContext context) {
		AdminFiles files = new AdminFiles(context);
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
		String token = csrfToken(session);
		Object java = session.getAttribute(FIND_JAVA);
		List<FileRoot> roots = java instanceof String[] ? javaRoots(List.of((String[]) java)) : browseRoots();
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

	/** The session's CSRF token, made when first asked for: the same one for this application's API and the file browser */
	static String csrfToken(HttpSession session) {
		synchronized (session) {
			Object held = session.getAttribute(CSRF);
			if (held == null) {
				byte[] bytes = new byte[24];
				RANDOM.nextBytes(bytes);
				held = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
				session.setAttribute(CSRF, held);
			}
			return held.toString();
		}
	}

	/** @param folders the folders Java may be chosen from, or null to show the data store's files */
	static void findJava(HttpSession session, List<String> folders) {
		session.setAttribute(FIND_JAVA, folders == null ? null : folders.toArray(new String[0]));
	}

	/** @return the folders Java may be chosen from that are on this machine, read only */
	public List<FileRoot> javaRoots(List<String> folders) {
		List<FileRoot> ret = new ArrayList<>();
		us.bringardner.parley.files.fileproxy.FileProxyFactory factory = new us.bringardner.parley.files.fileproxy.FileProxyFactory();
		for (String folder : folders) {
			try {
				us.bringardner.parley.files.FileSource f = factory.createFileSource(folder);
				if (f.isDirectory()) {
					ret.add(new FileRoot(folder, f, true));
				}
			} catch (IOException e) {
				context.log("The file browser can't show " + folder + ": " + e.getMessage());
			}
		}
		return ret;
	}

	/** @return the data store's files and, read only, the folders of this machine a file may be imported from */
	public List<FileRoot> browseRoots() {
		List<FileRoot> ret = roots();
		Object attribute = context.getAttribute(DeploySettings.ATTRIBUTE);
		if (!ret.isEmpty() && attribute instanceof DeploySettings) {
			// the same read only view of this machine's folders as the one a Java is found in
			ret.addAll(javaRoots(ImportFolders.of((DeploySettings) attribute)));
		}
		return ret;
	}

	/** @return what the browser shows: the files folder of the data store (made when it is not there); nothing while the data store is not set */
	public List<FileRoot> roots() {
		List<FileRoot> ret = new ArrayList<>();
		Object attribute = context.getAttribute(DeploySettings.ATTRIBUTE);
		if (attribute instanceof DeploySettings && ((DeploySettings) attribute).isComplete()) {
			try {
				ret.add(new FileRoot(FILES_NAME, new DataStoreFiles(((DeploySettings) attribute).getDataStore()).folder(), false));
			} catch (IOException e) {
				context.log("The file browser can't show the files folder of the data store: " + e.getMessage());
			}
		}
		return ret;
	}
}
