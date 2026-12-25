package us.bringardner.parley.server.admin;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import javax.management.JMX;
import javax.management.MBeanServerConnection;
import javax.management.MalformedObjectNameException;
import javax.management.ObjectName;
import javax.management.remote.JMXConnector;
import javax.management.remote.JMXConnectorFactory;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionBindingEvent;
import jakarta.servlet.http.HttpSessionBindingListener;
import us.bringardner.parley.net.server.ServerManagerMBean;
import us.bringardner.parley.net.server.ServerManagerMain;
import us.bringardner.parley.server.admin.logs.LogControlMBean;

/**
 * The process that runs the servers, over its JMX connector on this machine's loopback address. A sign in is kept in the
 * person's session as an open connection (never the password) and closed when the session ends or the person signs out.
 */
public class JmxManagerAccess implements ManagerAccess {

	private static final String LINK = JmxManagerAccess.class.getName() + ".link";
	private final int port;

	/** @param port the port of the process's JMX connector (9020 unless it was told another) */
	public JmxManagerAccess(int port) {
		this.port = port;
	}

	/** @return the port of the process's JMX connector */
	public int getPort() {
		return port;
	}

	/** A connection, closed when the session lets it go */
	private static final class Link implements HttpSessionBindingListener {
		final JMXConnector connector;
		final ServerManagerMBean manager;

		Link(JMXConnector connector, ServerManagerMBean manager) {
			this.connector = connector;
			this.manager = manager;
		}

		void close() {
			try {
				connector.close();
			} catch (IOException e) {
				// it is closed, or the process has gone: nothing to do
			}
		}

		@Override
		public void valueUnbound(HttpSessionBindingEvent event) {
			close();
		}
	}

	@Override
	public ServerManagerMBean manager(HttpSession session) throws ManagerException {
		Object link = session.getAttribute(LINK);
		if (link instanceof Link) {
			return ((Link) link).manager;
		}
		throw new ManagerException(401, "Sign in with a Parley account that has the admin permission");
	}

	@Override
	public LogControlMBean logs(HttpSession session) throws ManagerException {
		Object link = session.getAttribute(LINK);
		if (!(link instanceof Link)) {
			manager(session); // says why
		}
		try {
			MBeanServerConnection server = ((Link) link).connector.getMBeanServerConnection();
			ObjectName name = new ObjectName(LogControlMBean.OBJECT_NAME);
			if (!server.isRegistered(name)) {
				throw new ManagerException(409, NO_LOG_CONTROL);
			}
			return JMX.newMBeanProxy(server, name, LogControlMBean.class);
		} catch (IOException | MalformedObjectNameException e) {
			throw new ManagerException(503, "The process that runs the servers can't be reached: " + e.getMessage());
		}
	}

	@Override
	public void signIn(HttpSession session, String user, String password) throws ManagerException {
		connect(session, new String[] { user == null ? "" : user, password == null ? "" : password },
				"That user and password are not accepted, or the user does not have the admin permission");
	}

	private void connect(HttpSession session, String[] credentials, String refusal) throws ManagerException {
		signOut(session);
		Map<String, Object> env = new HashMap<>();
		env.put(JMXConnector.CREDENTIALS, credentials);
		JMXConnector connector = null;
		try {
			connector = JMXConnectorFactory.connect(ServerManagerMain.url(port), env);
			ServerManagerMBean manager = JMX.newMXBeanProxy(connector.getMBeanServerConnection(),
					new ObjectName(ServerManagerMBean.OBJECT_NAME), ServerManagerMBean.class);
			manager.serverTypes(); // fails here, not later, if the process is not what it should be
			session.setAttribute(LINK, new Link(connector, manager));
		} catch (SecurityException e) {
			close(connector);
			if (e.getMessage() != null && e.getMessage().startsWith(ServerManagerMain.NOT_SET_UP)) {
				// the process is up but lacks a setting: say which, so whoever deploys it can fix it
				throw new ManagerException(503, e.getMessage());
			}
			throw new ManagerException(401, refusal);
		} catch (Exception e) {
			close(connector);
			throw new ManagerException(503, "The process that runs the servers can't be reached on port " + port + ": " + e.getMessage());
		}
	}

	@Override
	public void signOut(HttpSession session) {
		Object link = session.getAttribute(LINK);
		session.removeAttribute(LINK);
		if (link instanceof Link) {
			((Link) link).close();
		}
	}

	private static void close(JMXConnector c) {
		if (c != null) {
			try {
				c.close();
			} catch (IOException e) {
				// it never opened
			}
		}
	}
}
