package us.bringardner.parley.server.admin.web;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.servlet.http.HttpSession;

import us.bringardner.parley.net.server.ServerManagerMBean;
import us.bringardner.parley.server.admin.ServerModel;

/**
 * The server types as the process described them, kept for a signed in person, so that what only depends on the type (the
 * ports a set-up listens on) doesn't ask the process again. What is kept is dropped when the session has another
 * connection to the process: a process that started again, perhaps with other servers, is signed in to again. The forms
 * don't use this: they ask each time, so their defaults are current.
 */
class KeptModels {

	private static final String ATTRIBUTE = "us.bringardner.parley.server.admin.web.KeptModels";

	private final ServerManagerMBean manager;
	private final Map<String, Optional<ServerModel>> byType = new ConcurrentHashMap<>();

	private KeptModels(ServerManagerMBean manager) {
		this.manager = manager;
	}

	/** @return the type as the process describes it, null if it has no such type */
	static ServerModel of(HttpSession session, ServerManagerMBean manager, String type) {
		KeptModels models;
		synchronized (session) {
			Object held = session.getAttribute(ATTRIBUTE);
			if (held instanceof KeptModels && ((KeptModels) held).manager == manager) {
				models = (KeptModels) held;
			} else {
				models = new KeptModels(manager);
				session.setAttribute(ATTRIBUTE, models);
			}
		}
		return models.byType.computeIfAbsent(type, t -> Optional.ofNullable(ServerModel.of(manager, t))).orElse(null);
	}
}
