package us.bringardner.parley.server.admin;

import java.io.File;
import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;

import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.WebResourceRoot;
import org.apache.catalina.webresources.StandardRoot;
import org.apache.catalina.core.StandardContext;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.scan.StandardJarScanner;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceFactory;

/**
 * Runs the web application in an embedded Tomcat: from Eclipse with Run As &gt; Java Application, and for the web tests.
 * The pages (src/main/webapp) are served from the project, so a change to them shows on the next reload; the classes come
 * from the launch's class path. System properties: {@code port} (8080) and {@code contextPath} (/parley-server-admin).
 */
public final class DevServer {

	private final Tomcat tomcat = new Tomcat();
	private final Context context;

	public DevServer(int port, String contextPath, FileSource webapp, FileSource baseDir) {
		tomcat.setBaseDir(baseDir.getAbsolutePath());
		tomcat.setPort(port);
		tomcat.getConnector(); // make the HTTP connector
		context = tomcat.addWebapp(contextPath, webapp.getAbsolutePath());
		// one copy of every class, all from the launch's class path (as one war would have them)
		context.setParentClassLoader(DevServer.class.getClassLoader());
		((StandardContext) context).setDelegate(true);
		StandardJarScanner scanner = (StandardJarScanner) context.getJarScanner();
		scanner.setScanClassPath(false);
		scanner.setScanManifest(false);
		// In a war, Tomcat serves the META-INF/resources of the jars in WEB-INF/lib. Here the jars are on the class path,
		// so the one that has the look (parley-brand) is added by hand.
		WebResourceRoot resources = new StandardRoot(context);
		resources.createWebResourceSet(WebResourceRoot.ResourceSetType.PRE, "/", webapp.getAbsolutePath(), null, "/");
		for (String file : new String[] { "parley-look/look.css", "parley-users/index.html" }) {
			addPages(resources, file);
		}
		context.setResources(resources);
	}

	/** The META-INF/resources of the jar, or folder of classes, that has the file */
	private static void addPages(WebResourceRoot resources, String file) {
		URL found = DevServer.class.getClassLoader().getResource("META-INF/resources/" + file);
		if (found == null) {
			return;
		}
		try {
			if ("jar".equals(found.getProtocol())) {
				URL jar = ((JarURLConnection) found.openConnection()).getJarFileURL();
				resources.createWebResourceSet(WebResourceRoot.ResourceSetType.RESOURCE_JAR, "/", jar, "/META-INF/resources");
			} else {
				File folder = new File(found.toURI()).getParentFile().getParentFile();
				resources.createWebResourceSet(WebResourceRoot.ResourceSetType.RESOURCE_JAR, "/", folder.getAbsolutePath(), null, "/");
			}
		} catch (IOException | URISyntaxException e) {
			throw new IllegalStateException("Can't read the pages of " + file + " on the class path", e);
		}
	}

	public void start() throws LifecycleException {
		tomcat.start();
	}

	public void stop() throws LifecycleException {
		tomcat.stop();
		tomcat.destroy();
	}

	public int getPort() {
		return tomcat.getConnector().getLocalPort();
	}

	public Context getContext() {
		return context;
	}

	/** The project's src/main/webapp (the working directory is the project in Eclipse and Maven). */
	public static FileSource webappDirectory() throws IOException {
		FileSource f = FileSourceFactory.fileProxyFactory.createFileSource("src/main/webapp");
		if (!f.isDirectory()) {
			throw new IllegalStateException("Run DevServer with the parley-server-admin project as the working directory (can't find " + f.getAbsolutePath() + ")");
		}
		return f;
	}

	public static void main(String[] args) throws Exception {
		int port = Integer.getInteger("port", 8080);
		String path = System.getProperty("contextPath", "/parley-server-admin");
		FileSource base = FileSourceFactory.fileProxyFactory.getTempDirectory().getChild("parley-server-admin-tomcat");
		DevServer server = new DevServer(port, path, webappDirectory(), base);
		server.start();
		System.out.println("Parley Server Admin: http://localhost:" + server.getPort() + path + "/");
		server.tomcat.getServer().await();
	}
}
